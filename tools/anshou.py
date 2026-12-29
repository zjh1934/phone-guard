#!/usr/bin/env python3
"""安守控制端。给在电脑/云端跑的 AI（或人）用：看状态、下规则、发口令，
以及在机主同意的会话里看屏幕和操作。

依赖：pip install cryptography
用法：python3 anshou.py pair "<手机上复制的配对码>" 之后直接用子命令，详见 docs/CONTROLLER.md

协议与中继参考 rootremon/RekanBridge（MIT）。所有内容端到端加密，中继只见密文。
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, padding, rsa
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

CODE_RE = re.compile(r"AS2\.([0-9a-f]{8,64})\.([A-Za-z0-9_-]+)\.([A-Za-z0-9_-]+)")


def b64(b: bytes) -> str:
    return base64.b64encode(b).decode()


def b64u(b: bytes) -> str:
    return base64.urlsafe_b64encode(b).decode().rstrip("=")


def unb64u(s: str) -> bytes:
    return base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))


def hkdf32(token: bytes, salt: str, info: str) -> bytes:
    prk = hmac.new(salt.encode(), token, hashlib.sha256).digest()
    return hmac.new(prk, info.encode() + b"\x01", hashlib.sha256).digest()


class Problem(Exception):
    pass


class Phone:
    def __init__(self, home: Path):
        self.home = home
        self.path = home / "pair.json"
        if not self.path.exists():
            raise Problem("还没配对。让机主在安守里点「复制配对码」，然后：anshou.py pair \"配对码\"")
        self.cfg = json.loads(self.path.read_text())
        token = base64.b64decode(self.cfg["token"])
        self.device = self.cfg["device"]
        self.relay = self.cfg["relay"].rstrip("/")
        self.key = hkdf32(token, self.device, "anshou-v2-enc")
        self.verifier = hkdf32(token, self.device, "anshou-v2-verifier")

    def save(self) -> None:
        self.path.write_text(json.dumps(self.cfg, indent=1))
        os.chmod(self.path, 0o600)

    def http(self, method: str, path: str, body: dict | None = None) -> dict:
        ts = int(time.time())
        req = urllib.request.Request(
            self.relay + path,
            data=None if body is None else json.dumps(body).encode(),
            method=method,
            headers={
                "Content-Type": "application/json",
                "User-Agent": "anshou-cli",
                "X-RB-Ts": str(ts),
                "X-RB-Auth": hmac.new(self.verifier, f"{self.device}.{ts}".encode(), hashlib.sha256).hexdigest(),
            },
        )
        try:
            with urllib.request.urlopen(req, timeout=40) as res:
                return json.loads(res.read() or b"{}")
        except urllib.error.HTTPError as e:
            text = e.read().decode(errors="replace")[:200]
            if "not_paired" in text:
                raise Problem("手机还没在中继上登记：让机主打开安守的守护，并复制过一次配对码") from None
            raise Problem(f"中继返回 {e.code}: {text}") from None
        except urllib.error.URLError as e:
            raise Problem(f"连不上中继：{e.reason}") from None

    def last_seen(self) -> str:
        try:
            seen = self.http("GET", f"/v1/status?device_id={self.device}").get("last_seen")
        except Problem:
            return "不知道"
        if not seen:
            return "从没来过"
        seen = float(seen)
        if seen > 1e11:
            seen /= 1000
        return f"{int(time.time() - seen)} 秒前"

    def send(self, kind: str, args: dict | None = None, wait: float = 90) -> dict:
        """发一条指令并等回执；熄屏时手机几分钟才看一次，超时前会每 45 秒重发同一条（手机端去重）。"""
        cmd_id = "c" + secrets.token_hex(10)
        body = {"id": cmd_id, "ts": int(time.time()), "type": kind, "args": args or {}}
        iv = os.urandom(12)
        ct = AESGCM(self.key).encrypt(iv, json.dumps(body, ensure_ascii=False).encode(), None)
        wire = {"device_id": self.device, "cmd_id": cmd_id, "iv": b64(iv), "ct": b64(ct)}
        deadline = time.time() + wait
        posted = 0.0
        while True:
            if time.time() - posted > 45:
                self.http("POST", "/v1/cmd", wire)
                posted = time.time()
            got = self.http("GET", f"/v1/result?device_id={self.device}&cmd_id={cmd_id}").get("result")
            if got:
                try:
                    plain = AESGCM(self.key).decrypt(base64.b64decode(got["iv"]), base64.b64decode(got["ct"]), None)
                except Exception:
                    raise Problem("回执解不开：配对码可能换过了，重新配对") from None
                res = json.loads(plain)
                if not res.get("ok"):
                    err = res.get("error", {})
                    raise Problem(f"手机拒绝了（{err.get('code')}）：{err.get('msg')}")
                return res.get("data", {})
            if time.time() > deadline:
                raise Problem(f"{int(wait)} 秒没应答：手机可能熄屏、断网或守护被关了；上次上线 {self.last_seen()}")
            time.sleep(0.3)


# ---------- 签发口令 ----------

def signing_key(home: Path, explicit: str | None):
    path = Path(explicit) if explicit else home / "sign.pem"
    if not path.exists():
        if explicit:
            raise Problem(f"找不到私钥 {path}")
        key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        path.write_bytes(
            key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption())
        )
        os.chmod(path, 0o600)
    return serialization.load_pem_private_key(path.read_bytes(), password=None)


def public_b64(key) -> str:
    return b64(key.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo))


def make_pass(key, minutes: int, title: str, scope: str, hours: float, reason: str) -> str:
    payload = {
        "id": "p" + secrets.token_hex(8),
        "s": scope,
        "m": minutes,
        "exp": int(time.time() + hours * 3600),
        "t": title,
        "r": reason,
    }
    head = "AS1." + b64u(json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode())
    if isinstance(key, rsa.RSAPrivateKey):
        sig = key.sign(head.encode(), padding.PKCS1v15(), hashes.SHA256())
    elif isinstance(key, ec.EllipticCurvePrivateKey):
        sig = key.sign(head.encode(), ec.ECDSA(hashes.SHA256()))
    else:
        raise Problem("只支持 RSA 或 EC 私钥")
    return head + "." + b64u(sig)


# ---------- 命令行 ----------

def resolve(phone: Phone, names: list[str], wait: float) -> list[str]:
    """应用名换成包名（也接受直接写包名）"""
    apps = phone.send("apps", wait=wait)["apps"]
    out = []
    for name in names:
        hit = [a for a in apps if name in (a["id"], a["label"])] or [a for a in apps if name.lower() in a["label"].lower()]
        if not hit:
            raise Problem(f"手机上没有「{name}」")
        out.append(hit[0]["id"])
    return out


def show(data) -> None:
    print(json.dumps(data, ensure_ascii=False, indent=2))


def save_jpg(b64text: str, path: Path) -> str:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(base64.b64decode(b64text))
    return str(path)


def parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(prog="anshou.py", description="安守控制端")
    p.add_argument("--home", default=os.environ.get("ANSHOU_HOME", "~/.anshou"), help="配对信息和钥匙放哪")
    p.add_argument("--wait", type=float, default=90, help="最多等手机多少秒")
    p.add_argument("--key", help="签发口令用的私钥（默认 <home>/sign.pem，没有就生成）")
    sub = p.add_subparsers(dest="cmd", required=True)

    pa = sub.add_parser("pair", help="配对")
    pa.add_argument("code")
    pa.add_argument("--relay", help="不用配对码里的中继地址，改用这个")
    sub.add_parser("status", help="手机现在什么情况")
    r = sub.add_parser("report", help="拉记录：事件、今日使用、抽查截图")
    r.add_argument("--since", type=int, help="从第几条事件之后（默认接着上次）")
    sub.add_parser("apps", help="装了哪些应用、哪些受管")
    m = sub.add_parser("manage", help="改受管名单（应用名或包名）")
    m.add_argument("--add", nargs="+", default=[])
    m.add_argument("--remove", nargs="+", default=[])
    m.add_argument("--set", nargs="+", dest="replace")
    ru = sub.add_parser("rules", help="下发时段和每日时长（替换她定的那部分）")
    ru.add_argument("--schedule", action="append", help="名字=开始-结束[@星期]，如 睡觉=23:00-07:00 或 上午=09:00-11:30@12345")
    ru.add_argument("--clear-schedules", action="store_true")
    ru.add_argument("--limit", type=int, help="受管应用每天合计分钟数，0 取消")
    ru.add_argument("--clear-focus", action="store_true")
    sub.add_parser("focus", help="马上开专注").add_argument("minutes", type=int)
    u = sub.add_parser("unblock", help="直接放行（回应申请）")
    u.add_argument("minutes", type=int)
    u.add_argument("--app")
    ps = sub.add_parser("pass", help="签发放行口令")
    ps.add_argument("--minutes", type=int, default=30)
    ps.add_argument("--title", default="放行口令")
    ps.add_argument("--reason", default="")
    ps.add_argument("--app", help="只放行这个应用（应用名或包名）")
    ps.add_argument("--hours", type=float, default=48, help="多少小时内有效")
    ps.add_argument("--send", action="store_true", help="直接放进手机口令匣")
    sub.add_parser("say", help="给他发一句话").add_argument("text")
    s = sub.add_parser("session", help="请求或结束遥控会话")
    s.add_argument("action", choices=["request", "stop"])
    sc = sub.add_parser("screen", help="截屏（需要会话）")
    sc.add_argument("-o", "--out")
    sc.add_argument("--width", type=int, default=540)
    sub.add_parser("tree", help="屏幕上的文字和可点的东西（需要会话）")
    for name in ("tap", "long-press"):
        t = sub.add_parser(name, help="点（需要会话）。坐标按最近一次截图的尺寸给")
        t.add_argument("xy", nargs="*", type=int)
        t.add_argument("--text")
    sw = sub.add_parser("swipe", help="滑（需要会话），坐标按截图尺寸")
    sw.add_argument("x1", type=int)
    sw.add_argument("y1", type=int)
    sw.add_argument("x2", type=int)
    sw.add_argument("y2", type=int)
    sw.add_argument("--ms", type=int, default=350)
    sub.add_parser("type", help="往输入框填字（需要会话）").add_argument("text")
    sub.add_parser("key", help="back / home / recents / notifications").add_argument("name")
    sub.add_parser("open", help="打开应用（需要会话）").add_argument("app")
    sub.add_parser("name", help="改手机上对你的称呼").add_argument("value")
    md = sub.add_parser("media", help="换拦截页视频：https 链接 + idle 或 line_xxx")
    md.add_argument("url")
    md.add_argument("name")
    md.add_argument("--sha256", default="")
    sub.add_parser("update", help="让手机检查并安装新版本")
    return p


def schedules(items: list[str]) -> list[dict]:
    out = []
    for i, item in enumerate(items):
        m = re.fullmatch(r"(.+?)=(\d{1,2}:\d{2})-(\d{1,2}:\d{2})(?:@([1-7]+))?", item)
        if not m:
            raise Problem(f"时段写法不对：{item}")
        name, start, end, days = m.groups()
        out.append({"id": f"her-{i}-{name}", "name": name, "start": start, "end": end,
                    "days": [int(d) for d in days] if days else [1, 2, 3, 4, 5, 6, 7]})
    return out


def run(a: argparse.Namespace) -> None:
    home = Path(a.home).expanduser()
    home.mkdir(parents=True, exist_ok=True)

    if a.cmd == "pair":
        m = CODE_RE.search(a.code)
        if not m:
            raise Problem("没找到配对码（以 AS2. 开头）")
        device, token, relay = m.groups()
        cfg = {"device": device, "token": b64(unb64u(token)), "relay": a.relay or unb64u(relay).decode()}
        path = home / "pair.json"
        path.write_text(json.dumps(cfg, indent=1))
        os.chmod(path, 0o600)
        phone = Phone(home)
        print("配对信息已保存，正在找手机…")
        status = phone.send("status", wait=a.wait)
        print(f"连上了：安守 {status.get('version')}，屏幕{'亮着' if status.get('screen_on') else '熄着'}")
        try:
            phone.send("trust", {"key": public_b64(signing_key(home, a.key))}, wait=a.wait)
            print("手机认下了你的口令钥匙")
        except Problem as e:
            print(f"钥匙没换上：{e}")
        return

    if a.cmd == "pass":
        key = signing_key(home, a.key)
        scope = "all"
        if a.app:
            scope = a.app if "." in a.app else resolve(Phone(home), [a.app], a.wait)[0]
        token = make_pass(key, a.minutes, a.title, scope, a.hours, a.reason)
        if a.send:
            show(Phone(home).send("pass", {"code": token}, wait=a.wait))
        print(token)
        return

    phone = Phone(home)
    if a.cmd in ("status", "apps", "tree", "update"):
        show(phone.send(a.cmd, wait=a.wait))
    elif a.cmd == "report":
        since = a.since if a.since is not None else phone.cfg.get("since", 0)
        data = phone.send("report", {"since": since}, wait=a.wait)
        phone.cfg["since"] = data.get("next_since", since)
        phone.save()
        data["shots"] = [save_jpg(s["jpg"], home / "shots" / f"{s['at']}.jpg") for s in data.get("shots", [])]
        show(data)
    elif a.cmd == "manage":
        args = {}
        if a.replace is not None:
            args["set"] = resolve(phone, a.replace, a.wait)
        if a.add:
            args["add"] = resolve(phone, a.add, a.wait)
        if a.remove:
            args["remove"] = resolve(phone, a.remove, a.wait)
        show(phone.send("manage", args, wait=a.wait))
    elif a.cmd == "rules":
        args = {}
        if a.schedule or a.clear_schedules:
            args["schedules"] = schedules(a.schedule or [])
        if a.limit is not None:
            args["limit"] = a.limit
        if a.clear_focus:
            args["clear_focus"] = True
        show(phone.send("rules", args, wait=a.wait))
    elif a.cmd == "focus":
        show(phone.send("focus", {"minutes": a.minutes}, wait=a.wait))
    elif a.cmd == "unblock":
        args = {"minutes": a.minutes}
        if a.app:
            args["app"] = resolve(phone, [a.app], a.wait)[0]
        show(phone.send("unblock", args, wait=a.wait))
    elif a.cmd == "say":
        show(phone.send("say", {"text": a.text}, wait=a.wait))
    elif a.cmd == "session":
        show(phone.send("session", {"action": a.action}, wait=a.wait))
    elif a.cmd == "screen":
        data = phone.send("screen", {"width": a.width}, wait=a.wait)
        out = Path(a.out) if a.out else home / "screen.jpg"
        data["jpg"] = save_jpg(data["jpg"], out)
        phone.cfg["scale"] = data.get("scale", 1)
        phone.save()
        show(data)
    elif a.cmd in ("tap", "long-press"):
        kind = "tap" if a.cmd == "tap" else "long_press"
        if a.text:
            show(phone.send(kind, {"text": a.text}, wait=a.wait))
        elif len(a.xy) == 2:
            k = phone.cfg.get("scale", 1)
            show(phone.send(kind, {"x": round(a.xy[0] * k), "y": round(a.xy[1] * k)}, wait=a.wait))
        else:
            raise Problem("给坐标 X Y，或者 --text 文字")
    elif a.cmd == "swipe":
        k = phone.cfg.get("scale", 1)
        args = {"x1": round(a.x1 * k), "y1": round(a.y1 * k), "x2": round(a.x2 * k), "y2": round(a.y2 * k), "ms": a.ms}
        show(phone.send("swipe", args, wait=a.wait))
    elif a.cmd == "type":
        show(phone.send("type", {"text": a.text}, wait=a.wait))
    elif a.cmd == "key":
        show(phone.send("key", {"name": a.name}, wait=a.wait))
    elif a.cmd == "open":
        show(phone.send("open", {"app": a.app}, wait=a.wait))
    elif a.cmd == "name":
        show(phone.send("name", {"name": a.value}, wait=a.wait))
    elif a.cmd == "media":
        show(phone.send("media", {"url": a.url, "name": a.name, "sha256": a.sha256}, wait=max(a.wait, 180)))


def main() -> int:
    try:
        run(parser().parse_args())
        return 0
    except Problem as e:
        print(f"✗ {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
