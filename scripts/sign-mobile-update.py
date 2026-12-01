#!/usr/bin/env python3
"""Generate the signed public phone update manifest from a final release APK."""

import argparse
import base64
import hashlib
import json
from pathlib import Path
import re
import subprocess
from urllib.parse import urlsplit


def command(*args, **kwargs):
    return subprocess.run([str(value) for value in args], check=True, capture_output=True, **kwargs).stdout


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--revision", type=int, required=True)
    parser.add_argument("--notes", default="")
    parser.add_argument("--key", type=Path, required=True)
    parser.add_argument("--pass-file", type=Path, required=True)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()

    trust_path = Path(__file__).resolve().parents[1] / "android/app/release-config/mobile_update_trust.json"
    trust = json.loads(trust_path.read_text())
    pass_source = f"file:{args.pass_file}"
    actual_key = command("openssl", "pkey", "-in", args.key, "-passin", pass_source, "-pubout", "-outform", "DER")
    if actual_key != base64.b64decode(trust["publicKeySpkiBase64"]):
        raise SystemExit("更新签名公钥与手机发布配置不匹配")

    badging = command(args.build_tools / "aapt", "dump", "badging", args.apk, text=True)
    identity = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.M)
    minimum_sdk = re.search(r"^sdkVersion:'(\d+)'", badging, re.M)
    native = re.search(r"^native-code: (.*)$", badging, re.M)
    if not identity or not minimum_sdk or not native:
        raise SystemExit("无法读取 APK 身份或架构")
    package, build, version = identity.group(1, 2, 3)
    abis = re.findall(r"'([^']+)'", native.group(1))
    if (package != "home.quiet.mobile" or abis != ["arm64-v8a"] or int(minimum_sdk.group(1)) < 26
            or args.tag != f"mobile-v{version}-{build}" or "application-debuggable" in badging):
        raise SystemExit("APK 包名、架构、发布标签或调试状态不符合手机发布配置")
    if args.revision < trust["minimumRevision"] or not re.fullmatch(r"[A-Za-z0-9._-]+\.apk", args.apk.name):
        raise SystemExit("清单修订号或 APK 文件名无效")

    sigs = command(args.build_tools / "apksigner", "verify", "--print-certs", args.apk, text=True)
    signers = sorted(set(re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})$", sigs, re.M)))
    if not signers:
        raise SystemExit("无法读取手机 APK 签名")
    with args.apk.open("rb") as file:
        sha256 = hashlib.sha256()
        for chunk in iter(lambda: file.read(1024 * 1024), b""):
            sha256.update(chunk)

    prefix, = trust["downloadPrefixes"]
    if urlsplit(prefix).hostname != "github.com":
        raise SystemExit("发布地址必须属于配置中的 GitHub Releases")
    artifact = {
        "packageName": package, "versionName": version, "versionCode": int(build),
        "minSdk": int(minimum_sdk.group(1)), "abis": abis, "signerSha256": signers,
        "bytes": args.apk.stat().st_size, "sha256": sha256.hexdigest(), "url": f"{prefix}{args.tag}/{args.apk.name}",
        "channel": trust["channel"], "notes": args.notes,
    }
    payload = json.dumps({"schemaVersion": 1, "revision": args.revision, "releases": [artifact]},
                         ensure_ascii=False, separators=(",", ":")).encode()
    signature = command("openssl", "dgst", "-sha256", "-sign", args.key, "-passin", pass_source, input=payload)
    envelope = {
        "keyId": trust["keyId"], "payload": base64.b64encode(payload).decode(),
        "signature": base64.b64encode(signature).decode(),
    }
    with args.output.open("x", encoding="utf-8") as file:
        json.dump(envelope, file, indent=2)
        file.write("\n")


if __name__ == "__main__":
    main()
