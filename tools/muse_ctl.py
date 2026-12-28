#!/usr/bin/env python3
"""安守 R21 · Muse 控制面 CLI（守护方侧）。

借鉴 rootremon/RekanBridge `cli/rb3.py`（MIT）的配对 / 密文信封 / 同 cmd_id 重试口径，
按安守的 Worker 路由落地，命令面与 RekanBridge Executor 对齐：

    ./tools/muse_ctl.py pair "AM1.<device_id>.<token>" --relay https://...
    ./tools/muse_ctl.py status
    ./tools/muse_ctl.py act tap '{"x":540,"y":1200}'
    ./tools/muse_ctl.py act batch @examples/muse-batch.json
    ./tools/muse_ctl.py program examples/muse-program.json
    ./tools/muse_ctl.py raw command.json

只依赖 Python 3 + cryptography（AES-GCM）；配对文件 .muse_pairing.json 权限 600，
令牌与明文命令都不写日志、不进仓库。中继只看 {iv, ct}，命令/结果端到端加密。
"""
import argparse
import base64
import hashlib
import hmac
import json
import os
import sys
import time
import urllib.request
import urllib.error

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

INFO_ENC = b"anshou-muse-v1-enc"
INFO_VERIFIER = b"anshou-muse-v1-relay-verifier"
SCHEMA = "anshou.muse.v1"
PAIRING_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".muse_pairing.json")


def hkdf(ikm: bytes, salt: bytes, info: bytes, length: int = 32) -> bytes:
    prk = hmac.new(salt or b"\x00" * 32, ikm, hashlib.sha256).digest()
    out, t, counter = b"", b"", 1
    while len(out) < length:
        t = hmac.new(prk, t + info + bytes([counter]), hashlib.sha256).digest()
        out += t
        counter += 1
    return out[:length]


def b64u(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def b64u_d(text: str) -> bytes:
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def load_pairing():
    try:
        with open(PAIRING_FILE, encoding="utf-8") as f:
            d = json.load(f)
        return d["device_id"], b64u_d(d["token"]), d["relay"]
    except (OSError, KeyError, ValueError):
        sys.exit("未配对：先跑 pair \"AM1.<device_id>.<token>\" --relay <Worker 地址>")


def headers(device_id: str, verifier: bytes) -> dict:
    ts = str(int(time.time()))
    auth = hmac.new(verifier, f"{device_id}.{ts}".encode(), hashlib.sha256).hexdigest()
    return {
        "X-Anshou-Muse-Auth": auth,
        "X-Anshou-Muse-Ts": ts,
        "X-Anshou-Schema": SCHEMA,
        "Content-Type": "application/json; charset=utf-8",
    }


def call(method: str, url: str, hdrs: dict, body=None):
    data = None if body is None else json.dumps(body, ensure_ascii=False, separators=(",", ":")).encode()
    req = urllib.request.Request(url, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            return resp.status, resp.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()
    except Exception as e:  # 网络异常明确报出，不静默当成功
        return 0, f"{type(e).__name__}: {e}"


# R25：线上真实中继实测，Cloudflare KV 队列 put→list 传播约 32s（官方上限 60s），
# 再叠加手机 4s 轮询、执行与结果回传，旧默认 20/30/40s 会误报"未见结果"。
DEFAULT_WAIT = 120


def cmd_id() -> str:
    return "c" + str(int(time.time() * 1000)) + "-" + base64.b16encode(os.urandom(3)).decode().lower()


def do_pair(code: str, relay: str):
    parts = code.strip().split(".")
    if len(parts) != 3 or parts[0] != "AM1" or len(parts[1]) != 16:
        sys.exit("配对码格式应为 AM1.<16位device_id>.<token>")
    device_id, token = parts[1], b64u_d(parts[2])
    verifier = hkdf(token, device_id.encode(), INFO_VERIFIER)
    with open(PAIRING_FILE, "w", encoding="utf-8") as f:
        os.chmod(PAIRING_FILE, 0o600)
        json.dump({"device_id": device_id, "token": parts[2], "relay": relay.rstrip("/")}, f)
    print(f"已配对 device_id={device_id}（令牌不回显）")
    code_status, text = call("POST", relay.rstrip("/") + "/muse/register", headers(device_id, verifier),
                             {"device_id": device_id, "verifier_b64": base64.b64encode(verifier).decode()})
    print(f"注册响应 {code_status}: {text}")


def send_and_wait(command: dict, wait: int):
    device_id, token, relay = load_pairing()
    enc = hkdf(token, device_id.encode(), INFO_ENC)
    verifier = hkdf(token, device_id.encode(), INFO_VERIFIER)
    hdrs = headers(device_id, verifier)
    cid = command.get("id") or cmd_id()
    command["id"] = cid
    command.setdefault("ts", int(time.time()))
    plain = json.dumps(command, ensure_ascii=False, separators=(",", ":")).encode()
    iv = os.urandom(12)
    ct = AESGCM(enc).encrypt(iv, plain, None)
    code, text = call("POST", relay + "/muse/cmd", hdrs, {
        "device_id": device_id, "cmd_id": cid,
        "iv": base64.b64encode(iv).decode(), "ct": base64.b64encode(ct).decode(),
    })
    if code // 100 != 2:
        sys.exit(f"命令下发失败 {code}: {text}")
    print(f"已下发 cmd_id={cid}（中继只见密文）")
    deadline = time.time() + wait
    while time.time() < deadline:
        rcode, rtext = call("GET", f"{relay}/muse/result?device_id={device_id}&cmd_id={cid}", hdrs)
        if rcode // 100 == 2:
            result = json.loads(rtext).get("result")
            if result:
                dec = AESGCM(enc).decrypt(base64.b64decode(result["iv"]), base64.b64decode(result["ct"]), None)
                print(json.dumps(json.loads(dec), ensure_ascii=False, indent=2))
                return 0
        time.sleep(1.5)
    print(f"等待 {wait}s 未见结果（会话可能未开启 / 命令已过期 / 中继 KV 传播较慢）；同 cmd_id 可安全重试", file=sys.stderr)
    return 2


def main():
    ap = argparse.ArgumentParser(description="安守 Muse 控制面 CLI")
    sub = ap.add_subparsers(dest="action", required=True)
    p = sub.add_parser("pair", help="用手机上显示的配对码配对并注册")
    p.add_argument("code")
    p.add_argument("--relay", required=True)
    p = sub.add_parser("status", help="读手机会话状态（只读）")
    p.add_argument("--wait", type=int, default=DEFAULT_WAIT)
    p = sub.add_parser("program", help="下发带守卫的编排程序（JSON 文件含 steps 数组）")
    p.add_argument("file")
    p.add_argument("--wait", type=int, default=DEFAULT_WAIT)
    p = sub.add_parser("act", help="直接下发一条操作命令（tap/swipe/set_text/batch/ocr/...）")
    p.add_argument("type")
    p.add_argument("args", nargs="?", default="{}", help="JSON 对象，或 @文件路径")
    p.add_argument("--wait", type=int, default=DEFAULT_WAIT)
    p = sub.add_parser("raw", help="下发原始命令 JSON（仅验收用）")
    p.add_argument("file")
    p.add_argument("--wait", type=int, default=DEFAULT_WAIT)
    args = ap.parse_args()
    if args.action == "pair":
        return do_pair(args.code, args.relay)
    if args.action == "status":
        return send_and_wait({"type": "status"}, args.wait)
    if args.action == "act":
        raw = args.args
        if raw.startswith("@"):
            with open(raw[1:], encoding="utf-8") as f:
                payload = json.load(f)
        else:
            payload = json.loads(raw)
        if not isinstance(payload, dict):
            sys.exit("act 的 args 必须是 JSON 对象")
        command = {"type": args.type, "args": payload}
        return send_and_wait(command, args.wait)
    with open(args.file, encoding="utf-8") as f:
        command = json.load(f)
    command.setdefault("type", "program" if args.action == "program" else "status")
    if command["type"] == "program" and "steps" not in command:
        sys.exit("程序缺 steps 数组")
    return send_and_wait(command, args.wait)


if __name__ == "__main__":
    sys.exit(main() or 0)
