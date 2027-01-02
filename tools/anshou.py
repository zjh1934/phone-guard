#!/usr/bin/env python3
"""安守控制端。给在电脑/云端跑的 AI（或人）用：看状态、下规则、发卡券，
以及在机主授权下看当前屏幕、在后台屏里操作应用。

依赖：pip install cryptography
用法：python3 anshou.py pair "<手机上复制的配对码>"，之后用子命令，详见 docs/CONTROLLER.md

坐标只有一套：画面宽 540、高按屏幕比例。截图、tree、tap、swipe 都按它来。
协议与中继参考 rootremon/RekanBridge（MIT）。内容端到端加密，中继只见密文。
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import hmac
import http.client
import json
import os
import re
import secrets
import shutil
import socket
import subprocess
import ssl
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, padding, rsa
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

CODE_RE = re.compile(r"AS2\.([0-9a-f]{8,64})\.([A-Za-z0-9_-]+)\.([A-Za-z0-9_-]+)")
SHORT_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
NETWORK_ERRORS = (urllib.error.URLError, http.client.HTTPException, ConnectionError, TimeoutError,
                  socket.timeout, ssl.SSLError, OSError)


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
            raise Problem("还没配对。让机主在安守的 AI 页点「复制配对码」，然后：anshou.py pair \"配对码\"")
        self.cfg = json.loads(self.path.read_text())
        token = base64.b64decode(self.cfg["token"])
        self.device = self.cfg["device"]
        self.relay = self.cfg["relay"].rstrip("/")
        self.key = hkdf32(token, self.device, "anshou-v2-enc")
        self.verifier = hkdf32(token, self.device, "anshou-v2-verifier")

    def save(self) -> None:
        self.path.write_text(json.dumps(self.cfg, indent=1))
        os.chmod(self.path, 0o600)

    # ---------- 传输 ----------

    def _once(self, method: str, path: str, body: dict | None) -> dict:
        # 有 curl 就走 curl：某些代理环境会截断 urllib 的响应（大回执尤甚），curl 不受影响
        if shutil.which("curl"):
            return self._once_curl(method, path, body)
        ts = int(time.time())
        req = urllib.request.Request(
            self.relay + path,
            data=None if body is None else json.dumps(body).encode(),
            method=method,
            headers={
                "Content-Type": "application/json",
                "User-Agent": "anshou-cli",
                "Accept-Encoding": "identity",
                "Connection": "close",
                "X-RB-Ts": str(ts),
                "X-RB-Auth": hmac.new(self.verifier, f"{self.device}.{ts}".encode(), hashlib.sha256).hexdigest(),
            },
        )
        with urllib.request.urlopen(req, timeout=40) as res:
            return json.loads(res.read() or b"{}")

    def _once_curl(self, method: str, path: str, body: dict | None) -> dict:
        ts = int(time.time())
        auth = hmac.new(self.verifier, f"{self.device}.{ts}".encode(), hashlib.sha256).hexdigest()
        cmd = ["curl", "-sS", "--max-time", "40", "-X", method,
               "-H", "Content-Type: application/json", "-H", "User-Agent: anshou-cli",
               "-H", f"X-RB-Ts: {ts}", "-H", f"X-RB-Auth: {auth}",
               "-w", "\n%{http_code}"]
        if body is not None:
            cmd += ["--data-binary", json.dumps(body)]
        cmd.append(self.relay + path)
        out = subprocess.run(cmd, capture_output=True, timeout=50)
        if out.returncode != 0:
            raise ConnectionError(out.stderr.decode(errors="replace")[:200] or "curl 失败")
        text, _, code = out.stdout.decode(errors="replace").rpartition("\n")
        if int(code or 0) >= 400:
            raise urllib.error.HTTPError(path, int(code), text[:200], None, None)
        return json.loads(text or "{}")

    def http(self, method: str, path: str, body: dict | None = None, tries: int = 6) -> dict:
        """网络断、下载到一半断、中继 5xx 都重试；4xx 直接报错。"""
        last = ""
        for attempt in range(tries):
            try:
                return self._once(method, path, body)
            except urllib.error.HTTPError as e:
                text = e.read().decode(errors="replace")[:200]
                if "not_paired" in text:
                    raise Problem("手机还没在中继上登记：让机主打开安守的守护，并复制过一次配对码") from None
                if e.code < 500:
                    raise Problem(f"中继返回 {e.code}: {text}") from None
                last = f"中继返回 {e.code}"
            except NETWORK_ERRORS as e:
                last = str(getattr(e, "reason", e)) or type(e).__name__
            except json.JSONDecodeError:
                last = "回来的内容不完整"
            time.sleep(min(1 + attempt, 4))
        raise Problem(f"网络一直不通：{last}")

    def last_seen(self) -> str:
        try:
            seen = self.http("GET", f"/v1/status?device_id={self.device}", tries=2).get("last_seen")
        except Problem:
            return "不知道"
        if not seen:
            return "从没来过"
        seen = float(seen)
        if seen > 1e11:
            seen /= 1000
        return f"{int(time.time() - seen)} 秒前"

    def _open(self, wire: dict) -> bytes | None:
        got = self.http("GET", f"/v1/result?device_id={self.device}&cmd_id={wire['cmd_id']}").get("result")
        return None if not got else self._decrypt(got)

    def _decrypt(self, got: dict) -> bytes:
        try:
            return AESGCM(self.key).decrypt(base64.b64decode(got["iv"]), base64.b64decode(got["ct"]), None)
        except Exception:
            raise Problem("回执解不开：配对码可能换过了，重新配对") from None

    def _chunks(self, cmd_id: str, index: dict) -> bytes | None:
        """大回执分块取。某块过期了返回 None（重发指令让手机再送一次）。"""
        parts = []
        for i in range(index["chunks"]):
            piece = None
            for _ in range(3):
                got = self.http("GET", f"/v1/result?device_id={self.device}&cmd_id={cmd_id}.{i}").get("result")
                if got:
                    piece = self._decrypt(got)
                    break
            if piece is None:
                return None
            parts.append(piece)
        data = b"".join(parts)
        return data if hashlib.sha256(data).hexdigest() == index["sha256"] else None

    def wire(self, kind: str, args: dict | None, cmd_id: str | None = None) -> dict:
        cmd_id = cmd_id or "c" + secrets.token_hex(10)
        body = {"id": cmd_id, "ts": int(time.time()), "type": kind, "args": args or {}}
        iv = os.urandom(12)
        ct = AESGCM(self.key).encrypt(iv, json.dumps(body, ensure_ascii=False).encode(), None)
        return {"device_id": self.device, "cmd_id": cmd_id, "iv": b64(iv), "ct": b64(ct)}

    def send(self, kind: str, args: dict | None = None, wait: float = 180) -> dict:
        wire = self.wire(kind, args)
        (self.home / "last.json").write_text(json.dumps(wire))
        return self.deliver(wire, wait)

    def deliver(self, wire: dict, wait: float) -> dict:
        """发出去并等回执。超时前每 40 秒重发同一条（手机按 id 去重，不会执行两次）。"""
        deadline = time.time() + wait
        posted = 0.0
        while True:
            if time.time() - posted > 40:
                self.http("POST", "/v1/cmd", wire)
                posted = time.time()
            plain = self._open(wire)
            if plain is not None:
                res = json.loads(plain)
                if "chunks" in res:
                    data = self._chunks(wire["cmd_id"], res)
                    if data is None:
                        posted = 0.0  # 某块没取到：重发，手机会把缓存的回执再送一遍
                        time.sleep(1)
                        if time.time() > deadline:
                            raise Problem("回执太大、一直没取全；网络好点再试：anshou.py retry")
                        continue
                    res = json.loads(data)
                if not res.get("ok"):
                    err = res.get("error", {})
                    raise Problem(f"手机拒绝了（{err.get('code')}）：{err.get('msg')}")
                return res.get("data", {})
            if time.time() > deadline:
                raise Problem(
                    f"{int(wait)} 秒没应答：手机可能断网或守护被关了；上次上线 {self.last_seen()}。"
                    "指令可能晚点才执行，用 anshou.py retry 取同一条的结果"
                )
            time.sleep(0.2)


# ---------- 签发长口令（中继不通时用聊天发） ----------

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
    payload = {"id": "p" + secrets.token_hex(8), "s": scope, "m": minutes,
               "exp": int(time.time() + hours * 3600), "t": title, "r": reason}
    head = "AS1." + b64u(json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode())
    if isinstance(key, rsa.RSAPrivateKey):
        sig = key.sign(head.encode(), padding.PKCS1v15(), hashes.SHA256())
    elif isinstance(key, ec.EllipticCurvePrivateKey):
        sig = key.sign(head.encode(), ec.ECDSA(hashes.SHA256()))
    else:
        raise Problem("只支持 RSA 或 EC 私钥")
    return head + "." + b64u(sig)


def short_code() -> tuple[str, str]:
    code = "".join(secrets.choice(SHORT_ALPHABET) for _ in range(8))
    return code, hashlib.sha256(f"anshou-code:{code}".encode()).hexdigest()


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
    p.add_argument("--wait", type=float, default=180, help="最多等手机多少秒")
    p.add_argument("--key", help="签长口令用的私钥（默认 <home>/sign.pem，没有就生成）")
    sub = p.add_subparsers(dest="cmd", required=True)

    pa = sub.add_parser("pair", help="配对")
    pa.add_argument("code")
    pa.add_argument("--relay", help="不用配对码里的中继地址，改用这个")
    sub.add_parser("status", help="手机现在什么情况")
    r = sub.add_parser("report", help="拉记录：事件、今日使用、申请、券")
    r.add_argument("--since", type=int)
    lg = sub.add_parser("logs", help="完整日志，存成 Markdown")
    lg.add_argument("--since", type=int, default=0)
    lg.add_argument("-o", "--out")
    sub.add_parser("apps", help="装了哪些应用、哪些受管")
    m = sub.add_parser("manage", help="改受管名单（应用名或包名）")
    m.add_argument("--add", nargs="+", default=[])
    m.add_argument("--remove", nargs="+", default=[])
    m.add_argument("--set", nargs="+", dest="replace")
    ru = sub.add_parser("rules", help="下发时段和每日时长（替换你定的那部分）")
    ru.add_argument("--schedule", action="append", help="名字=开始-结束[@星期]，如 睡觉=23:00-07:00 或 上午=09:00-11:30@12345")
    ru.add_argument("--clear-schedules", action="store_true")
    ru.add_argument("--limit", type=int, help="受管应用每天合计分钟数，0 取消")
    ru.add_argument("--clear-focus", action="store_true")
    sub.add_parser("focus", help="马上开专注").add_argument("minutes", type=int)
    u = sub.add_parser("unblock", help="直接放行（回应申请）")
    u.add_argument("minutes", type=int)
    u.add_argument("--app")
    c = sub.add_parser("coupon", help="发卡券。默认给 8 位兑换码（他输了才到手），--direct 直接进卡包")
    c.add_argument("--minutes", type=int, default=30)
    c.add_argument("--title", default="放行券")
    c.add_argument("--reason", default="")
    c.add_argument("--app")
    c.add_argument("--hours", type=float, default=48)
    c.add_argument("--direct", action="store_true")
    ps = sub.add_parser("pass", help="签一段长口令（中继不通时直接发给他粘贴）")
    ps.add_argument("--minutes", type=int, default=30)
    ps.add_argument("--title", default="放行券")
    ps.add_argument("--reason", default="")
    ps.add_argument("--app")
    ps.add_argument("--hours", type=float, default=48)
    ps.add_argument("--send", action="store_true", help="同时直接放进手机")
    sub.add_parser("say", help="给他发一句话").add_argument("text")
    sub.add_parser("clipboard", help="把文字写进手机剪贴板（微信粘贴输入用）").add_argument("text")
    sub.add_parser("authorize", help="请他授权（看屏幕、后台操作）")
    pk = sub.add_parser("peek", help="看他当前屏幕（只看不动，需授权）")
    pk.add_argument("-o", "--out")
    o = sub.add_parser("open", help="在后台屏打开应用（默认用分身）")
    o.add_argument("app")
    o.add_argument("--main", action="store_true", help="用主应用而不是分身")
    sc = sub.add_parser("screen", help="后台屏截图")
    sc.add_argument("-o", "--out")
    sub.add_parser("tree", help="后台屏上的文字和可点的东西")
    for name in ("tap", "long-press"):
        t = sub.add_parser(name, help="点后台屏（坐标按 540 宽的画面）")
        t.add_argument("xy", nargs="*", type=int)
        t.add_argument("--text")
    sw = sub.add_parser("swipe", help="滑后台屏")
    for n in ("x1", "y1", "x2", "y2"):
        sw.add_argument(n, type=int)
    sw.add_argument("--ms", type=int, default=350)
    sub.add_parser("type", help="往后台屏当前输入框填字").add_argument("text")
    sub.add_parser("back", help="后台屏返回")
    sub.add_parser("enter", help="后台屏回车（发送类，需他确认）")
    sub.add_parser("paste", help="后台屏粘贴剪贴板（微信输入用）")
    sub.add_parser("restart", help="远端重启安守（Shizuku 接回自愈）")
    sub.add_parser("close", help="关掉后台屏")
    md = sub.add_parser("media", help="换素材：文件或 https 链接 + presence / presence_xxx / idle / line_xxx")
    md.add_argument("source")
    md.add_argument("name")
    md.add_argument("--ext", help="链接时指定：mp4 / webp / gif / png / jpg")
    sub.add_parser("media-list", help="列手机上的素材")
    sub.add_parser("media-delete", help="删一套素材（presence / presence_xxx / idle / line_xxx）").add_argument("name")
    pr = sub.add_parser("presence", help="悬浮窗配置：不带参数看全量，--set 改（立即生效）")
    pr.add_argument("--set", nargs="+", dest="sets", metavar="键=值",
                    help="如 widthDp=96 idleHideSec=0 mode=auto material=working resident=true")
    sub.add_parser("update", help="让手机检查并安装新版本")
    sub.add_parser("retry", help="取上一条指令的结果（没收到回执时用）")
    return p


def schedules(items: list[str]) -> list[dict]:
    out = []
    for i, item in enumerate(items):
        m = re.fullmatch(r"(.+?)=(\d{1,2}:\d{2})-(\d{1,2}:\d{2})(?:@([1-7]+))?", item)
        if not m:
            raise Problem(f"时段写法不对：{item}")
        name, start, end, days = m.groups()
        out.append({"id": f"ai-{i}-{name}", "name": name, "start": start, "end": end,
                    "days": [int(d) for d in days] if days else [1, 2, 3, 4, 5, 6, 7]})
    return out


def scope_of(phone: Phone, app: str | None, wait: float) -> str:
    if not app:
        return ""
    return app if "." in app else resolve(phone, [app], wait)[0]


def send_media(phone: Phone, source: str, name: str, ext: str | None, wait: float) -> dict:
    if source.startswith("https://"):
        ext = ext or source.split("?")[0].rsplit(".", 1)[-1].lower()
        return phone.send("media", {"url": source, "name": name, "ext": ext}, wait=max(wait, 240))
    data = Path(source).read_bytes()
    ext = ext or Path(source).suffix.lstrip(".").lower()
    size = 150 * 1024
    parts = max(1, (len(data) + size - 1) // size)
    result = {}
    for i in range(parts):
        args = {"name": name, "ext": ext, "part": i, "parts": parts, "data": b64(data[i * size:(i + 1) * size])}
        if i == parts - 1:
            args["sha256"] = hashlib.sha256(data).hexdigest()
        result = phone.send("media", args, wait=wait)
        print(f"  已传 {i + 1}/{parts}", file=sys.stderr)
    return result


def parse_value(value: str):
    if value.lower() in ("true", "false"):
        return value.lower() == "true"
    try:
        return int(value)
    except ValueError:
        pass
    try:
        return float(value)
    except ValueError:
        return value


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
        print(f"连上了：安守 {status.get('version')}，{'已授权' if status.get('authorized') else '还没授权'}")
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
            scope = scope_of(Phone(home), a.app, a.wait)
        token = make_pass(key, a.minutes, a.title, scope, a.hours, a.reason)
        if a.send:
            show(Phone(home).send("pass", {"code": token}, wait=a.wait))
        print(token)
        return

    phone = Phone(home)
    if a.cmd in ("status", "apps", "tree", "update", "authorize", "back", "enter", "close", "paste", "restart"):
        show(phone.send(a.cmd, wait=a.wait))
    elif a.cmd == "retry":
        last = home / "last.json"
        if not last.exists():
            raise Problem("还没发过指令")
        show(phone.deliver(json.loads(last.read_text()), a.wait))
    elif a.cmd == "report":
        since = a.since if a.since is not None else phone.cfg.get("since", 0)
        data = phone.send("report", {"since": since}, wait=a.wait)
        phone.cfg["since"] = data.get("next_since", since)
        phone.save()
        show(data)
    elif a.cmd == "logs":
        data = phone.send("logs", {"since": a.since}, wait=a.wait)
        lines = ["# 安守日志", ""]
        for e in data.get("events", []):
            at = time.strftime("%m-%d %H:%M:%S", time.localtime(e["t"] / 1000))
            lines.append(f"- {at} [{e['k']}] {e['m']}")
        out = Path(a.out) if a.out else home / f"log-{int(time.time())}.md"
        out.write_text("\n".join(lines) + "\n")
        print(f"{len(data.get('events', []))} 条，存到 {out}；下次用 --since {data.get('next_since')}")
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
            args["app"] = scope_of(phone, a.app, a.wait)
        show(phone.send("unblock", args, wait=a.wait))
    elif a.cmd == "coupon":
        args = {"minutes": a.minutes, "title": a.title, "reason": a.reason, "hours": a.hours,
                "app": scope_of(phone, a.app, a.wait)}
        code = ""
        if not a.direct:
            code, args["code_hash"] = short_code()
        show(phone.send("coupon", args, wait=a.wait))
        if code:
            print(f"兑换码：{code[:4]}-{code[4:]}（发给他，在「卡券」页输入）")
    elif a.cmd == "clipboard":
        show(phone.send("clipboard", {"text": a.text}, wait=a.wait))
    elif a.cmd == "say":
        show(phone.send("say", {"text": a.text}, wait=a.wait))
    elif a.cmd in ("peek", "screen"):
        data = phone.send(a.cmd, wait=a.wait)
        out = Path(a.out) if a.out else home / f"{a.cmd}.jpg"
        data["jpg"] = save_jpg(data["jpg"], out)
        show(data)
    elif a.cmd == "open":
        show(phone.send("open", {"app": a.app, "main": a.main}, wait=a.wait))
    elif a.cmd in ("tap", "long-press"):
        kind = "tap" if a.cmd == "tap" else "long_press"
        if a.text:
            show(phone.send(kind, {"text": a.text}, wait=a.wait))
        elif len(a.xy) == 2:
            show(phone.send(kind, {"x": a.xy[0], "y": a.xy[1]}, wait=a.wait))
        else:
            raise Problem("给坐标 X Y，或者 --text 文字")
    elif a.cmd == "swipe":
        show(phone.send("swipe", {"x1": a.x1, "y1": a.y1, "x2": a.x2, "y2": a.y2, "ms": a.ms}, wait=a.wait))
    elif a.cmd == "type":
        show(phone.send("type", {"text": a.text}, wait=a.wait))
    elif a.cmd == "media":
        show(send_media(phone, a.source, a.name, a.ext, a.wait))
    elif a.cmd == "media-list":
        show(phone.send("media", {"op": "list"}, wait=a.wait))
    elif a.cmd == "media-delete":
        show(phone.send("media", {"op": "delete", "name": a.name}, wait=a.wait))
    elif a.cmd == "presence":
        args = {}
        for item in a.sets or []:
            if "=" not in item:
                raise Problem(f"写法不对：{item}（要 键=值）")
            key, value = item.split("=", 1)
            args[key] = parse_value(value)
        show(phone.send("presence_cfg", args, wait=a.wait))


def main() -> int:
    try:
        run(parser().parse_args())
        return 0
    except Problem as e:
        print(f"✗ {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
