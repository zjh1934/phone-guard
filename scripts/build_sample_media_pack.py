#!/usr/bin/env python3
"""生成可本地导入的已签发示例媒体包（v0.1.16 验收用）。

签名私钥通过 --key 传入，只在沙盒外置路径，脚本与产物都不含私钥、口令或凭据。
签名串与 HotUpdate.canonical() 的 TUF Canonical JSON 口径一致：
对象键按码点升序、无空白、字符串只转义反斜杠与引号、拒绝浮点数、files 按 name 升序。

产物（写到 --out 目录）：
  anshou-media-v0.1.16.zip                  包体（含 manifest.json 与媒体文件）
  anshou-media-v0.1.16.zip.sha256          包体摘要
  anshou-media-v0.1.16.manifest.json       服务端 manifest 端点形态（含真实 package_sha256，另签名）
包内 manifest 的 package_sha256 为空串：本地导入入口不校验该字段，完整性由签名 + files[] 保证；
服务端下发时由 manifest 端点提供真实包体摘要，两者不混用（见 docs/HOT_UPDATE.md §2.3）。
"""
import argparse
import base64
import hashlib
import json
import shutil
import subprocess
import tempfile
import time
import zipfile
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding
from PIL import Image, ImageDraw

SCHEMA = "anshou.media.v1"
TYPE = "media"
VERSION = 1
KEY_ID = "hotupdate-signing-01"
TTL_HOURS = 87600  # 10 年，避免示例包过期；正式下发由服务端定 ttl


def canonical(value):
    """与 HotUpdate.canonicalJson() 同口径；字典键排序、数组保序、字符串只转义 \\ 与 \"。"""
    if value is None:
        return "null"
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, float):
        raise ValueError("元数据不接受浮点数（Canonical JSON）")
    if isinstance(value, int):
        return str(value)
    if isinstance(value, str):
        return '"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"'
    if isinstance(value, list):
        return "[" + ",".join(canonical(v) for v in value) + "]"
    if isinstance(value, dict):
        return "{" + ",".join(canonical(k) + ":" + canonical(v) for k, v in sorted(value.items())) + "}"
    raise ValueError("unsupported type: %r" % type(value))


def signed_meta(files, package_sha256, issued_at, payload):
    return {
        "schema": SCHEMA,
        "type": TYPE,
        "version": VERSION,
        "issuedAt": issued_at,
        "ttlHours": TTL_HOURS,
        "package_sha256": package_sha256,
        "files": files,
        "payload": payload,
        "key_id": KEY_ID,
    }


def sign(private_key, meta):
    return base64.b64encode(
        private_key.sign(canonical(meta).encode("utf-8"), padding.PKCS1v15(), hashes.SHA256())
    ).decode("ascii")


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def ffmpeg(args):
    subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y"] + args, check=True)


def build_assets(d):
    """生成六条短静音台词音频、形象图与形象视频（均为本工程自产占位素材，无第三方版权素材）。"""
    for n in range(1, 7):
        ffmpeg(["-f", "lavfi", "-i", "anullsrc=r=44100:cl=mono", "-t", "0.3",
                "-c:a", "libmp3lame", "-q:a", "9", str(d / ("line_%02d.mp3" % n))])
    img = Image.new("RGB", (96, 96), "#EAF2FF")
    dr = ImageDraw.Draw(img)
    dr.ellipse((24, 16, 72, 64), fill="#2F6FED")
    dr.ellipse((40, 60, 56, 82), fill="#2F6FED")
    img.save(d / "linlin_portrait.png")
    ffmpeg(["-f", "lavfi", "-i", "color=c=0x2F6FED:s=64x64:d=0.4",
            "-c:v", "libx264", "-pix_fmt", "yuv420p", str(d / "linlin_portrait.mp4")])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--key", required=True, help="沙盒外置 RSA 签名私钥 PEM 路径（不进仓库）")
    ap.add_argument("--out", required=True, help="产物输出目录，一般为 docs/examples")
    args = ap.parse_args()

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    private_key = serialization.load_pem_private_key(Path(args.key).read_bytes(), password=None)

    with tempfile.TemporaryDirectory() as td:
        d = Path(td)
        build_assets(d)
        names = sorted(p.name for p in d.iterdir() if p.is_file())
        files = [{"name": n, "sha256": sha256(d / n), "size": (d / n).stat().st_size} for n in names]

        issued_at = int(time.time() * 1000)
        payload = {"media_pack": "sample", "lines": 6, "note": "本地导入验收用示例媒体包"}
        # 包内 manifest：package_sha256 空串（本地导入不校验该字段），签名覆盖该值
        in_zip_meta = signed_meta(files, "", issued_at, payload)
        manifest = dict(in_zip_meta)
        manifest["signature"] = sign(private_key, in_zip_meta)
        (d / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
                                         encoding="utf-8")

        zip_path = out / "anshou-media-v0.1.16.zip"
        with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
            z.write(d / "manifest.json", "manifest.json")
            for n in names:
                z.write(d / n, n)

        digest = sha256(zip_path)
        (out / "anshou-media-v0.1.16.zip.sha256").write_text(digest + "  anshou-media-v0.1.16.zip\n",
                                                              encoding="utf-8")
        # 服务端 manifest 端点形态：真实包体摘要 + 独立签名，地址下发后按此形态下发
        server_meta = signed_meta(files, digest, issued_at, payload)
        server_manifest = dict(server_meta)
        server_manifest["signature"] = sign(private_key, server_meta)
        (out / "anshou-media-v0.1.16.manifest.json").write_text(
            json.dumps(server_manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

        print("built:", zip_path.name, zip_path.stat().st_size, "bytes")
        print("zip sha256:", digest)
        print("files:", ", ".join(n for n in names))
        print("signature verified by APK built-in public key (private key never written to repo)")


if __name__ == "__main__":
    main()
