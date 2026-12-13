#!/usr/bin/env bash
# PenKeys 构建脚本：无 Gradle，纯命令行（aapt2 → javac → d8 → zipalign → apksigner）
set -e

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-C:/Users/Ryle_/scoop/apps/android-clt/current}"
PLAT="$SDK/platforms/android-35/android.jar"
BT="$SDK/build-tools/35.0.0"
OUT="$ROOT/build"

AAPT2="$BT/aapt2"; [ -f "$AAPT2.exe" ] && AAPT2="$AAPT2.exe"
ZIPALIGN="$BT/zipalign"; [ -f "$ZIPALIGN.exe" ] && ZIPALIGN="$ZIPALIGN.exe"

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/gen" "$OUT/dex"

echo "== 1/6 aapt2（编译资源 + 生成 R.java）=="
"$AAPT2" compile --dir "$ROOT/res" -o "$OUT/res.zip"
"$AAPT2" link -I "$PLAT" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 35 \
  --version-code 1 --version-name 1.0 \
  --java "$OUT/gen" \
  -o "$OUT/base.apk" "$OUT/res.zip"

echo "== 2/6 javac =="
javac --release 11 -encoding UTF-8 -classpath "$PLAT" -d "$OUT/classes" \
  $(find "$ROOT/src" "$OUT/gen" -name '*.java')

echo "== 3/6 d8 =="
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 26 \
  --lib "$PLAT" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "== 4/6 合并 dex =="
python - "$OUT" <<'PY'
import sys, zipfile, os
out = sys.argv[1]
zin = zipfile.ZipFile(os.path.join(out, 'base.apk'))
zout = zipfile.ZipFile(os.path.join(out, 'unsigned.apk'), 'w', zipfile.ZIP_DEFLATED)
for item in zin.infolist():
    zout.writestr(item, zin.read(item.filename))
zout.write(os.path.join(out, 'dex', 'classes.dex'), 'classes.dex')
zout.close(); zin.close()
print('merged -> unsigned.apk')
PY

echo "== 5/6 zipalign =="
"$ZIPALIGN" -p -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "== 6/6 签名 =="
KS="$ROOT/debug.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=PenKeys Debug,O=PenKeys,C=CN" >/dev/null 2>&1
fi
java -jar "$BT/lib/apksigner.jar" sign \
  --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias androiddebugkey \
  --out "$ROOT/penkeys.apk" "$OUT/aligned.apk"

echo "== 完成 =="
ls -l "$ROOT/penkeys.apk"
