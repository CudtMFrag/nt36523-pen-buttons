#!/usr/bin/env bash
# 打包 KernelSU/Magisk 模块 zip（module.prop 位于 zip 根目录）
# 用法：bash build_module.sh [--build]
#   --build  重新编译 ntpatch 与 PenKeys（需要 NDK 与 Android SDK）
set -e

ROOT="$(cd "$(dirname "$0")" && pwd)"
VER="v1.0.0"
ZIP="$ROOT/nt36523-pen-buttons-$VER.zip"

if [ "$1" = "--build" ]; then
  echo "== 编译 ntpatch =="
  if [ -n "$ANDROID_NDK_HOME" ]; then
    case "$(uname -s)" in
      Linux*) HOST=linux-x86_64 ;;
      Darwin*) HOST=darwin-x86_64 ;;
      *) HOST=windows-x86_64 ;;
    esac
    CC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST/bin/aarch64-linux-android26-clang"
  else
    CC="C:/Users/Ryle_/scoop/apps/android-clt/current/ndk/27.0.12077973/toolchains/llvm/prebuilt/windows-x86_64/bin/aarch64-linux-android26-clang"
  fi
  "$CC" -O2 -s -o "$ROOT/bin/ntpatch" "$ROOT/bin/ntpatch.c"

  echo "== 构建 PenKeys =="
  bash "$ROOT/penkeys-app/build.sh"
fi

echo "== 准备 app/PenKeys.apk =="
mkdir -p "$ROOT/app"
cp -f "$ROOT/penkeys-app/penkeys.apk" "$ROOT/app/PenKeys.apk"

echo "== 打包 =="
python - "$ROOT" "$ZIP" <<'PY'
import os, sys, zipfile

root, out = sys.argv[1], sys.argv[2]
files = [
    "module.prop",
    "customize.sh",
    "post-fs-data.sh",
    "uninstall.sh",
    "bin/ntpatch",
    "app/PenKeys.apk",
    "README.md",
    "LICENSE",
]
EXEC = {"customize.sh", "post-fs-data.sh", "uninstall.sh", "bin/ntpatch"}

with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    for rel in files:
        p = os.path.join(root, rel)
        if not os.path.exists(p):
            raise SystemExit("missing file: " + rel)
        info = zipfile.ZipInfo(rel, date_time=(2026, 12, 13, 12, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        mode = 0o100755 if rel in EXEC else 0o100644
        info.external_attr = mode << 16
        with open(p, "rb") as f:
            z.writestr(info, f.read())
print("written:", out)
PY

ls -lh "$ZIP"
