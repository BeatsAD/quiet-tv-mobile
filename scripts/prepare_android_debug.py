#!/usr/bin/env python3
"""Create this repository's independent local debug identity; never print secrets."""
import os
from pathlib import Path
import secrets
import shutil
import subprocess

root = Path(__file__).resolve().parents[1]
private = root / "private"
private.mkdir(exist_ok=True)
settings = private / "android-debug-signing.properties"
keystore = private / "mobile-debug.p12"
if settings.exists() != keystore.exists():
    raise SystemExit("调试签名材料不完整，请核对 private/ 中现有文件；不会覆盖或替换。")
if not settings.exists():
    keytool = shutil.which("keytool")
    if not keytool:
        java_home = os.environ.get("JAVA_HOME")
        keytool = str(Path(java_home) / "bin/keytool") if java_home else None
    if not keytool:
        raise SystemExit("请先设置 JAVA_HOME 为可用 JDK。")
    password = secrets.token_urlsafe(32)
    environment = dict(os.environ, QUIET_MOBILE_DEBUG_STORE_PASSWORD=password)
    subprocess.run([
        keytool, "-genkeypair", "-keystore", str(keystore), "-storetype", "PKCS12",
        "-alias", "quiet-mobile-debug", "-keyalg", "RSA", "-keysize", "2048", "-validity", "3650",
        "-dname", "CN=QuietTV Mobile Debug,O=QuietTV Mobile Development,C=CN",
        "-storepass:env", "QUIET_MOBILE_DEBUG_STORE_PASSWORD",
    ], env=environment, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
    settings.write_text("storePassword=" + password + "\nkeyAlias=quiet-mobile-debug\n", encoding="utf-8")
    settings.chmod(0o600)
    keystore.chmod(0o600)
    print("已创建本仓库独立调试签名，材料仅保留在忽略的 private/。")
else:
    print("沿用已有手机调试签名。")
