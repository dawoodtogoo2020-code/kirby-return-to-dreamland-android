#!/bin/bash
# Build an ARM64 Android APK for Kirby's Return to Dream Land (SUKE01 rev 0).
# Pass a compiled gSUKE01_recomp.so for the full Hybrid Native+JIT build,
# or pass --no-module to build a clean BYOR APK (falls back to ARM64 JIT unless
# the user side-loads Modules/libkirby_suke01.so).
set -euo pipefail

if [[ $# -ne 2 ]]; then
  echo "Usage: $0 <gSUKE01_recomp.so | --no-module> <new-output.apk>" >&2
  exit 2
fi
here=$(cd "$(dirname "$0")" && pwd)
module="$1"
output=$(cd "$(dirname "$2")" && pwd)/$(basename "$2")
if [[ "$module" != "--no-module" ]]; then
  module=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
  [[ -f "$module" ]] || { echo "Module not found: $module" >&2; exit 1; }
fi
[[ ! -e "$output" ]] || { echo "Output APK path already exists: $output" >&2; exit 1; }

sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
if [[ -z "${JAVA_HOME:-}" && -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]]; then
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi
work=$(mktemp -d "${TMPDIR:-/tmp}/kirby-app.XXXXXXXX")
trap 'rm -rf "$work"' EXIT
core="$work/core"
git init --quiet "$core"
git -C "$core" remote add origin https://github.com/ExpansionPak/RecompCore.git
git -C "$core" fetch --depth=1 origin cf8ceb81b47d6172164cd0572f57aa7624719f33
git -C "$core" checkout --quiet --detach FETCH_HEAD
(
  cd "$core"
  git config -f .gitmodules --get-regexp '\.path$' | awk '{print $2}' |
    grep -Ev '^Externals/(FFmpeg-bin|Qt|SDL/SDL|wil)$' |
    xargs git submodule update --init --depth 1 --jobs 6 --
  git submodule update --init --recursive --depth 1 --jobs 4 -- Externals/cubeb/cubeb Externals/libadrenotools DolRecomp
  git apply "$here/runtime.patch"
  git apply "$here/hybrid.patch"
  git apply "$here/native-engine.patch"
  git apply "$here/framing.patch"
  git apply "$here/presentation.patch"
  git apply "$here/shader-priority.patch"
  git apply "$here/audio-smoothness.patch"
  git apply "$here/jit-register-aging.patch"
)
python3 "$here/../android-launcher/apply.py" "$core"
android="$core/Source/Android"
if [[ "$module" != "--no-module" ]]; then
  mkdir -p "$android/app/src/main/jniLibs/arm64-v8a"
  cp "$module" "$android/app/src/main/jniLibs/arm64-v8a/libkirby_suke01.so"
fi
printf 'sdk.dir=%s\ncmake.dir=%s\n' "$sdk" "$(cd "$(dirname "$(command -v cmake)")/.." && pwd)" > "$android/local.properties"
(cd "$android" && ./gradlew :app:assembleDebug --max-workers 4)
apk="$android/app/build/outputs/apk/debug/app-debug.apk"
unzip -tq "$apk"
if [[ "$module" != "--no-module" ]]; then
  unzip -Z1 "$apk" | grep -Fx 'lib/arm64-v8a/libkirby_suke01.so' > /dev/null
fi
cp "$apk" "$output"
echo "Built APK: $output"
