#!/usr/bin/env python3
"""Build the small read-only TV query DEX. Does not connect to any device."""
import os
from pathlib import Path
import subprocess
import zipfile

root = Path(__file__).resolve().parents[1]
local = root / "android/local.properties"
sdk = next((line.split("=", 1)[1] for line in local.read_text().splitlines() if line.startswith("sdk.dir=")), None) if local.exists() else None
sdk = sdk or os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
if not sdk:
    raise SystemExit("Configure this mobile project's Android SDK first")
sdk = Path(sdk)
java = Path(os.environ["JAVA_HOME"]) / "bin"
output = root / "android/app/build/packageQuery"
classes = output / "classes"
classes.mkdir(parents=True, exist_ok=True)
platform = sdk / "platforms/android-37.0/android.jar"
subprocess.run([str(java / "javac"), "-encoding", "UTF-8", "-source", "8", "-target", "8", "-classpath", str(platform), "-d", str(classes), str(root / "android/package-query/PackageQuery.java")], check=True)
subprocess.run([str(sdk / "build-tools/36.0.0/d8"), "--min-api", "14", "--lib", str(platform), "--output", str(output), str(classes / "home/quiet/mobile/query/PackageQuery.class")], check=True)
assets = output / "assets"
assets.mkdir(exist_ok=True)
with zipfile.ZipFile(assets / "package-query.jar", "w", compression=zipfile.ZIP_STORED) as jar:
    info = zipfile.ZipInfo("classes.dex", date_time=(2026, 1, 1, 0, 0, 0))
    info.external_attr = 0o644 << 16
    jar.writestr(info, (output / "classes.dex").read_bytes())
