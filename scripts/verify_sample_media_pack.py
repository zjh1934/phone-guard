#!/usr/bin/env python3
"""离线复核示例媒体包与 HotUpdate.verifyStage() 相同口径：签名、有效期、版本、逐文件 sha256/size、Zip Slip。

只用于沙盒/CI 验收证据；端侧实际验签仍由 APK 内置 RSA 公钥在 HotUpdate.kt 内完成。
"""
import argparse
import base64
import hashlib
import json
import sys
import time
import zipfile
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding


def canonical(value):
    if value is None:
        return "null"
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, float):
        raise ValueError("浮点数不接受")
    if isinstance(value, int):
        return str(value)
    if isinstance(value, str):
        return '"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"'
    if isinstance(value, list):
        return "[" + ",".join(canonical(v) for v in value) + "]"
    if isinstance(value, dict):
        return "{" + ",".join(canonical(k) + ":" + canonical(v) for k, v in sorted(value.items())) + "}"
    raise ValueError("unsupported type")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--zip", required=True)
    ap.add_argument("--pub", required=True, help="APK 内置验签公钥 PEM")
    args = ap.parse_args()

    blob = Path(args.zip).read_bytes()
    digest = hashlib.sha256(blob).hexdigest()
    with zipfile.ZipFile(args.zip) as z:
        names = z.namelist()
        assert "manifest.json" in names, "包内缺少 manifest.json"
        for n in names:
            assert not n.startswith(("/", "\\")) and ".." not in n, "非法路径：" + n
        m = json.loads(z.read("manifest.json").decode("utf-8"))
        payloads = {n: z.read(n) for n in names if n != "manifest.json"}

    signed = {k: m[k] for k in ("schema", "type", "version", "issuedAt", "ttlHours",
                                "package_sha256", "files", "payload", "key_id")}
    pub = serialization.load_pem_public_key(Path(args.pub).read_bytes())
    try:
        pub.verify(base64.b64decode(m["signature"]), canonical(signed).encode("utf-8"),
                   padding.PKCS1v15(), hashes.SHA256())
        print("OK  RSA/SHA256 验签（与 APK 内置公钥同根）")
    except Exception as e:
        print("FAIL 验签:", e)
        sys.exit(1)

    assert m["schema"] == "anshou.media.v1" and m["type"] == "media", "包类型不符"
    assert m["version"] > 0, "版本号无效"
    now = int(time.time() * 1000)
    assert m["issuedAt"] > 0 and now <= m["issuedAt"] + m["ttlHours"] * 3600000, "元数据过期"
    print("OK  schema/type/version/issuedAt+ttlHours")

    for e in sorted(m["files"], key=lambda x: x["name"]):
        data = payloads.get(e["name"])
        assert data is not None, "清单文件缺失：" + e["name"]
        assert hashlib.sha256(data).hexdigest() == e["sha256"].lower(), "sha256 不符：" + e["name"]
        assert not e["size"] or len(data) == e["size"], "size 不符：" + e["name"]
    print("OK  files[] 逐项 sha256+size（%d 项）" % len(m["files"]))
    assert m["package_sha256"] == "", "包内 manifest 的 package_sha256 应为空串（本地导入口径）"
    print("OK  Zip Slip/绝对路径/穿越检查")
    print("zip sha256:", digest)
    sidecar = Path(str(args.zip) + ".sha256")
    if sidecar.is_file():
        assert sidecar.read_text().split()[0] == digest, "sidecar 摘要与包体不符"
        print("OK  .sha256 sidecar 与包体一致")


if __name__ == "__main__":
    main()
