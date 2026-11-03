#!/bin/sh
set -eu
# Run from this repository. Outputs are ignored; no SDK/cache cleanup is used.
project_dir=$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)
sdk_dir=${ANDROID_SDK_ROOT:-/Users/changwenbin/.local/share/magicbox-android-sdk}
ndk_dir="$sdk_dir/ndk/30.0.16248370/toolchains/llvm/prebuilt/darwin-x86_64/bin"
export GOTOOLCHAIN=go1.27.3 CGO_ENABLED=1 GOOS=android
cd "$project_dir/android/remote-core"
for abi in arm64-v8a armeabi-v7a x86_64 x86; do
 case "$abi" in
 arm64-v8a) export GOARCH=arm64 CC="$ndk_dir/aarch64-linux-android26-clang";;
 armeabi-v7a) export GOARCH=arm GOARM=7 CC="$ndk_dir/armv7a-linux-androideabi26-clang";;
 x86_64) export GOARCH=amd64 CC="$ndk_dir/x86_64-linux-android26-clang";;
 x86) export GOARCH=386 CC="$ndk_dir/i686-linux-android26-clang";;
 esac
 target="$project_dir/android/app/build/remoteJni/$abi"
 mkdir -p "$target"
 go build -trimpath -tags ts_omit_logtail -buildmode=c-shared -ldflags='-s -w -extldflags=-Wl,-z,max-page-size=16384' -o "$target/libquietremote.so" .
done
