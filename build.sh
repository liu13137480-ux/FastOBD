#!/usr/bin/env bash
# 纯手工 Android 构建：aapt2 -> javac -> d8 -> zipalign -> apksigner
# 不使用 Gradle，方便在没有 Android Studio 的机器上快速验证。
set -e

SRC_DIR="$(cd "$(dirname "$0")" && pwd)"
BUILD=/c/obdbuild
# 版本号唯一真源：改这里就行。
# 注意：aapt2 默认只在清单「没有」版本号时才注入，所以下面必须带 --replace-version，
# 否则 AndroidManifest.xml 里的旧值会一直生效（曾导致 0.9.20/0.9.21 装出来显示 0.9.19）。
APP_VER=0.9.38
APP_CODE=68
SDK=/c/asdk
BT=$SDK/build-tools/36.1.0
ANDROID_JAR=$SDK/platforms/android-34/android.jar
AAPT2=$BT/aapt2.exe
D8=$BT/d8.bat
ZIPALIGN=$BT/zipalign.exe
APKSIGNER=$BT/apksigner.bat

mkdir -p "$BUILD/src" "$BUILD/res" "$BUILD/assets" "$BUILD/compiled" "$BUILD/out" "$BUILD/classes" "$BUILD/dex"
# 每次从干净的副本编译：删掉的 .java 如果还留在 $BUILD/src 里，javac 会接着编它，
# 删掉的方法（比如小组件那套）就会一直冒「找不到符号」
rm -rf "$BUILD/src" "$BUILD/classes" "$BUILD/compiled"
mkdir -p "$BUILD/src" "$BUILD/classes" "$BUILD/compiled"
# 每次从干净的副本编译：删掉的 .java 如果还留在 $BUILD/src 里，javac 会接着编它，
# 删掉的方法（比如小组件那套）就会一直冒「找不到符号」
rm -rf "$BUILD/src" "$BUILD/classes" "$BUILD/compiled"
mkdir -p "$BUILD/src" "$BUILD/classes" "$BUILD/compiled"

cp -r "$SRC_DIR/src/." "$BUILD/src/"
cp -r "$SRC_DIR/res/." "$BUILD/res/"
if [ -d "$SRC_DIR/assets" ]; then cp -r "$SRC_DIR/assets/." "$BUILD/assets/"; fi
cp "$SRC_DIR/AndroidManifest.xml" "$BUILD/"

echo "==> aapt2 compile"
"$AAPT2" compile --dir "$BUILD/res" -o "$BUILD/compiled"

echo "==> aapt2 link"
mkdir -p "$BUILD/gen"
"$AAPT2" link \
  -o "$BUILD/out/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$BUILD/AndroidManifest.xml" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --version-code $APP_CODE \
  --version-name $APP_VER \
  --replace-version \
  --java "$BUILD/gen" \
  --auto-add-overlay \
  -A "$BUILD/assets" \
  "$BUILD"/compiled/*.flat

echo "==> javac"
cd "$BUILD"
find src gen -name '*.java' > sources.txt
javac --release 8 -encoding UTF-8 -nowarn -cp "$ANDROID_JAR" -d classes "@sources.txt"

echo "==> d8"
find classes -name '*.class' > classes.txt
"$D8" --min-api 23 --lib "$ANDROID_JAR" --output dex "@classes.txt"

echo "==> package"
python - "$BUILD" <<'PY'
import sys, zipfile, os, shutil
b = sys.argv[1]
base = os.path.join(b, 'out', 'base.apk')
tmp = os.path.join(b, 'out', 'merged.apk')
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(tmp, 'w', zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        # 已经压缩过的资源与清单保持存储模式
        store = item.filename in ('resources.arsc', 'AndroidManifest.xml') or item.filename.endswith('.dex')
        zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
        zi.compress_type = zipfile.ZIP_STORED if store else zipfile.ZIP_DEFLATED
        zout.writestr(zi, data)
    zout.write(os.path.join(b, 'dex', 'classes.dex'), 'classes.dex', zipfile.ZIP_DEFLATED)
shutil.move(tmp, base)
print('merged apk entries ok')
PY

echo "==> zipalign"
"$ZIPALIGN" -f -p 4 "$BUILD/out/base.apk" "$BUILD/out/aligned.apk"

if [ ! -f "$SRC_DIR/debug.jks" ]; then
  echo "==> keystore"
  keytool -genkeypair -keystore "$SRC_DIR/debug.jks" -storepass android -keypass android \
    -alias obd -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=OBD Link, O=OBD Link Dev, C=CN" >/dev/null 2>&1
fi

echo "==> apksigner"
"$APKSIGNER" sign --ks "$SRC_DIR/debug.jks" --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias obd --out "$BUILD/out/FastOBD-$APP_VER.apk" "$BUILD/out/aligned.apk"

"$APKSIGNER" verify --print-certs "$BUILD/out/FastOBD-$APP_VER.apk" | head -4
ls -lh "$BUILD/out/FastOBD-$APP_VER.apk"
echo "BUILD OK"
