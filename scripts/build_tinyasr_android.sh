#!/usr/bin/env bash
set -euo pipefail

# Builds Telegram TinyASR (github.com/dkaraush/tinyasr) for Android arm64-v8a
# and copies the static library + C header into native/tinyasr_android/.

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
WORK_DIR="${WORK_DIR:-$ROOT_DIR/.tinyasr-build}"
OUT_LIB_DIR="$ROOT_DIR/native/tinyasr_android/prebuilt/arm64-v8a"
TARGET_ABI="arm64-v8a"
RUST_TARGET="aarch64-linux-android"

if ! command -v cargo >/dev/null 2>&1; then
  echo "Error: Rust (cargo) is not installed. Install via https://rustup.rs" >&2
  exit 1
fi

if ! command -v cargo-ndk >/dev/null 2>&1; then
  echo "Installing cargo-ndk..."
  cargo install cargo-ndk
fi

rustup target add "$RUST_TARGET"

if [ ! -d "$WORK_DIR/tinyasr" ]; then
  mkdir -p "$WORK_DIR"
  git clone --depth 1 https://github.com/dkaraush/tinyasr.git "$WORK_DIR/tinyasr"
fi

pushd "$WORK_DIR/tinyasr" >/dev/null
cargo ndk -t "$TARGET_ABI" build --release --features c-api
popd >/dev/null

mkdir -p "$OUT_LIB_DIR"
cp "$WORK_DIR/tinyasr/target/$RUST_TARGET/release/libtinyasr.a" "$OUT_LIB_DIR/libtinyasr.a"
cp "$WORK_DIR/tinyasr/include/tinyasr.h" "$ROOT_DIR/native/tinyasr_android/tinyasr.h"

echo "Done! Copied libtinyasr.a and tinyasr.h into native/tinyasr_android/."
echo "Now build the APK with:"
echo "  ./gradlew :app:assembleDebug -PenableTinyAsrNative=true"
