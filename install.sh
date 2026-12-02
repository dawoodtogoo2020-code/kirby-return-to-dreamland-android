#!/usr/bin/env bash
# Kirby's Return to Dream Land — Android ARM64 BYOR Installer & Builder
# Users provide their own legally dumped US Wii disc image (SUKE01, rev 0).
# No copyrighted game code or assets are distributed in this repository.
set -euo pipefail

usage() {
  cat <<'EOF'
Usage:
  ./install.sh <path/to/Kirby.rvz|.iso|.wbfs> [--install] [--out Kirby-Return-to-Dream-Land.apk]
  ./install.sh --jit-only [--install] [--out Kirby-Return-to-Dream-Land-BYOR.apk]

Options:
  --jit-only        Build a clean BYOR APK without statically recompiling main.dol
                    (runs via ARM64 JIT out of the box; still supports side-loading
                    Modules/libkirby_suke01.so later).
  --install         Install the built APK directly to a connected Android device via adb.
  --out <file.apk>  Output APK path (default: ./Kirby-Return-to-Dream-Land.apk).
  -h, --help        Show this help message.

Requirements:
  - macOS or Linux with git, python3, cmake, ninja, JDK 17+
  - Android SDK (ANDROID_HOME) & Android NDK r28c (ANDROID_NDK_HOME)
  - For full native recompilation: decomp-toolkit (dtk) on PATH
  - Optional: adb on PATH (for --install)
EOF
}

ROOT=$(cd "$(dirname "$0")" && pwd)
DISC=""
JIT_ONLY=0
DO_INSTALL=0
OUT_APK="$ROOT/Kirby-Return-to-Dream-Land.apk"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --jit-only) JIT_ONLY=1; shift ;;
    --install) DO_INSTALL=1; shift ;;
    --out) OUT_APK="$2"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    -*) echo "Unknown option: $1" >&2; usage; exit 2 ;;
    *) DISC="$1"; shift ;;
  esac
done

if [[ $JIT_ONLY -eq 0 && -z "$DISC" ]]; then
  usage
  exit 2
fi

for cmd in git python3 cmake ninja; do
  command -v "$cmd" >/dev/null || { echo "Missing required tool: $cmd" >&2; exit 1; }
done

SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
[[ -d "$SDK" ]] || { echo "Android SDK not found. Set ANDROID_HOME." >&2; exit 1; }
export ANDROID_HOME="$SDK"

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  if [[ -d "$SDK/ndk/28.2.13676358" ]]; then
    export ANDROID_NDK_HOME="$SDK/ndk/28.2.13676358"
  else
    export ANDROID_NDK_HOME=$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -n 1 || true)
  fi
fi
[[ -d "${ANDROID_NDK_HOME:-}" ]] || { echo "Android NDK not found. Install NDK r28c and set ANDROID_NDK_HOME." >&2; exit 1; }

if [[ -z "${JAVA_HOME:-}" && -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]]; then
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi

rm -f "$OUT_APK"

if [[ $JIT_ONLY -eq 1 ]]; then
  echo "==> Building clean BYOR Android ARM64 APK (JIT mode)..."
  "$ROOT/android-runtime/build.sh" --no-module "$OUT_APK"
else
  [[ -f "$DISC" ]] || { echo "Disc image not found: $DISC" >&2; exit 1; }
  command -v dtk >/dev/null || {
    echo "Missing decomp-toolkit (dtk). Install from https://github.com/encounter/decomp-toolkit/releases" >&2
    exit 1
  }

  WORK=$(mktemp -d "${TMPDIR:-/tmp}/kirby-byor.XXXXXXXX")
  trap 'rm -rf "$WORK"' EXIT

  # Build dolrecomp translator locally if not already present in tools/
  if [[ ! -x "$ROOT/tools/dolrecomp" ]]; then
    echo "==> Building ExpansionPak/DolRecomp translator (pinned commit 02e27aca)..."
    git init --quiet "$WORK/dolrecomp"
    git -C "$WORK/dolrecomp" remote add origin https://github.com/ExpansionPak/DolRecomp.git
    git -C "$WORK/dolrecomp" fetch --depth=1 origin 02e27aca1c408cfcb2a4079a3a5b5ab3ae39d340
    git -C "$WORK/dolrecomp" checkout --quiet --detach FETCH_HEAD
    cmake -S "$WORK/dolrecomp" -B "$WORK/dolrecomp-build" -G Ninja -DCMAKE_BUILD_TYPE=Release
    cmake --build "$WORK/dolrecomp-build" --target dolrecomp
    cp "$WORK/dolrecomp-build/dolrecomp" "$ROOT/tools/dolrecomp"
    chmod +x "$ROOT/tools/dolrecomp"
  fi

  echo "==> Extracting sys/boot.bin and sys/main.dol from your SUKE01 disc..."
  mkdir -p "$WORK/DATA/sys"
  dtk vfs cp "$DISC:sys/boot.bin" "$WORK/DATA/sys/boot.bin"
  dtk vfs cp "$DISC:sys/main.dol" "$WORK/DATA/sys/main.dol"

  EXPECTED_SHA="f05f4c99e42ec4bcb32780a724088ced17dfc51c540f4c3a0e03411d7fe3a289"
  ACTUAL_SHA=$(python3 -c 'import hashlib,sys; print(hashlib.sha256(open(sys.argv[1],"rb").read()).hexdigest())' "$WORK/DATA/sys/main.dol")
  if [[ "$ACTUAL_SHA" != "$EXPECTED_SHA" ]]; then
    echo "ERROR: main.dol SHA-256 mismatch!" >&2
    echo "  Expected (US SUKE01 rev 0): $EXPECTED_SHA" >&2
    echo "  Actual:                    $ACTUAL_SHA" >&2
    exit 1
  fi
  echo "    Verified US SUKE01 rev 0 main.dol ✓"

  echo "==> Translating PowerPC executable to C..."
  python3 "$ROOT/translate.py" "$WORK/DATA" "$WORK/generated"

  echo "==> Compiling Android ARM64 native module (gSUKE01_recomp.so)..."
  mkdir -p "$WORK/arm64-v8a"
  python3 "$ROOT/build_android_module.py" "$WORK/DATA" "$WORK/generated/SUKE01_generated" \
    "$WORK/arm64-v8a/gSUKE01_recomp.so" --ndk "$ANDROID_NDK_HOME"

  echo "==> Building signed Android ARM64 APK..."
  "$ROOT/android-runtime/build.sh" "$WORK/arm64-v8a/gSUKE01_recomp.so" "$OUT_APK"
fi

echo "==> Build complete: $OUT_APK"

if [[ $DO_INSTALL -eq 1 ]]; then
  command -v adb >/dev/null || { echo "adb not found on PATH; install APK manually: $OUT_APK" >&2; exit 1; }
  echo "==> Installing to connected Android device via adb..."
  adb install -r "$OUT_APK"
  echo "==> Installed! Open 'Kirby Wii Native' on your device and select your SUKE01 disc image."
fi
