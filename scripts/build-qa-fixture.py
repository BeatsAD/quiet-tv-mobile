#!/usr/bin/env python3
"""Build two small, independently identified emulator-only APK inputs. No device action."""
import argparse
import os
from pathlib import Path
import subprocess
import zipfile
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--output", type=Path, default=root / "output/emulator-qa-fixture")
output = parser.parse_args().output.resolve()
sdk = Path(os.environ["ANDROID_SDK_ROOT"])
java = Path(os.environ["JAVA_HOME"]) / "bin"
build_tools = sdk / "build-tools/36.0.0"
platform = sdk / "platforms/android-37.0/android.jar"
source = root / "android/qa-fixture"
output.mkdir(parents=True, exist_ok=True)

def run(*args, env=None):
    subprocess.run([str(arg) for arg in args], check=True, env=env)

classes = output / "classes"
classes.mkdir(exist_ok=True)
run(java / "javac", "-source", "17", "-target", "17", "-classpath", platform,
    "-d", classes, source / "MainActivity.java")
run(build_tools / "d8", "--min-api", "26", "--lib", platform, "--output", output,
    classes / "home/quiet/mobile/qafixture/MainActivity.class")
settings = dict(line.split("=", 1) for line in
                (root / "private/android-debug-signing.properties").read_text().splitlines() if "=" in line)
environment = dict(os.environ, QUIET_QA_SIGNING_PASSWORD=settings["storePassword"])
for version in (1, 2):
    manifest = ET.parse(source / "AndroidManifest.xml")
    manifest.getroot().set("{http://schemas.android.com/apk/res/android}versionCode", str(version))
    manifest.getroot().set("{http://schemas.android.com/apk/res/android}versionName", f"1.0.{version - 1}")
    manifest_path = output / f"manifest-{version}.xml"
    manifest.write(manifest_path, encoding="utf-8", xml_declaration=True)
    unsigned = output / f"unsigned-{version}.apk"
    signed = output / f"manager-v{version}.apk"
    if signed.exists():
        raise SystemExit(f"保留已有测试包，请核对后使用新的输出目录：{signed}")
    run(build_tools / "aapt2", "link", "-I", platform, "--manifest", manifest_path, "-o", unsigned)
    with zipfile.ZipFile(unsigned, "a") as archive:
        archive.write(output / "classes.dex", "classes.dex")
    aligned = output / f"aligned-{version}.apk"
    run(build_tools / "zipalign", "-p", "4", unsigned, aligned)
    run(build_tools / "apksigner", "sign", "--ks", root / "private/mobile-debug.p12",
        "--ks-key-alias", settings["keyAlias"], "--ks-pass", "env:QUIET_QA_SIGNING_PASSWORD",
        "--out", signed, aligned, env=environment)
    run(build_tools / "apksigner", "verify", signed, env=environment)
    print(signed)
