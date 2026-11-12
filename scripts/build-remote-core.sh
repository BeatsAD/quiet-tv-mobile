#!/bin/sh
set -eu
# Run from this repository. Outputs are ignored; no SDK/cache cleanup is used.
project_dir=$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)
sdk_dir=${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Set ANDROID_SDK_ROOT or ANDROID_HOME}}
ndk_dir="$sdk_dir/ndk/30.0.16248370/toolchains/llvm/prebuilt/darwin-x86_64/bin"
export GOTOOLCHAIN=go1.27.3 CGO_ENABLED=1 GOOS=android GOARCH=arm64
export CC="$ndk_dir/aarch64-linux-android26-clang"
cd "$project_dir/android/remote-core"
target="$project_dir/android/app/build/remoteJni/arm64-v8a"
mkdir -p "$target"
go build -trimpath -tags ts_omit_logtail -buildmode=c-shared -ldflags='-s -w -extldflags=-Wl,-z,max-page-size=16384' -o "$target/libquietremote.so" .
