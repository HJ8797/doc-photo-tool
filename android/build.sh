#!/usr/bin/env bash
# 纯命令行构建「文档照片扫描处理工具（安卓版）」APK，不依赖 Gradle/Maven
set -e

PROJ="/f/WorkBuddy/DocPhotoScanAndroid"
ENV="/f/WorkBuddy/android-env"
JDK="$ENV/jdk-17.0.21.1+2"
SDK="$ENV/sdk"
BT="$SDK/build-tools/34.0.0"
AJAR="$SDK/platforms/android-34/android.jar"
APK_NAME="DocPhotoScanAndroid.apk"

export JAVA_HOME="$JDK"
export PATH="$JDK/bin:$PATH"

OUT="$PROJ/build"
GEN="$OUT/gen"
CLS="$OUT/classes"
DEX="$OUT/dex"
rm -rf "$OUT"
mkdir -p "$GEN" "$CLS" "$DEX"

echo "[1/7] 编译资源 aapt2 compile"
"$BT/aapt2.exe" compile --dir "$PROJ/src/main/res" -o "$OUT/res.zip"

echo "[2/7] 链接资源与清单 aapt2 link"
"$BT/aapt2.exe" link \
  -o "$OUT/base.apk" \
  -I "$AJAR" \
  --manifest "$PROJ/src/main/AndroidManifest.xml" \
  -R "$OUT/res.zip" \
  --java "$GEN" \
  --auto-add-overlay \
  --min-sdk-version 29 \
  --target-sdk-version 34 \
  --version-code 1 --version-name 1.0.0

echo "[3/7] 编译 Java javac"
{ find "$PROJ/src/main/java" "$GEN" -name "*.java"; } | sed 's|^/f/|F:/|' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 \
  -cp "$AJAR" -d "$CLS" @"$OUT/sources.txt"

echo "[4/7] 生成 dex d8"
find "$CLS" -name "*.class" | sed 's|^/f/|F:/|' > "$OUT/classlist.txt"
"$BT/d8.bat" --lib "$AJAR" --min-api 29 --output "$DEX" @"$OUT/classlist.txt"

echo "[5/7] 合并 dex 进 APK"
cd "$OUT"
cp base.apk unsigned.apk
cp "$DEX/classes.dex" "$OUT/classes.dex"
"$BT/aapt.exe" add unsigned.apk classes.dex

echo "[6/7] 对齐 zipalign"
"$BT/zipalign.exe" -f -p 4 unsigned.apk aligned.apk

echo "[7/7] 签名 apksigner"
if [ ! -f "$PROJ/debug.keystore" ]; then
  keytool -genkeypair -keystore "$PROJ/debug.keystore" \
    -storepass android -keypass android -alias docscan \
    -dname "CN=DocScan, OU=Dev, O=HJ, L=Wenzhou, ST=Zhejiang, C=CN" \
    -validity 10000 -keyalg RSA -keysize 2048 >/dev/null 2>&1
fi
"$BT/apksigner.bat" sign --ks "$PROJ/debug.keystore" \
  --ks-key-alias docscan --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "$PROJ/$APK_NAME" aligned.apk

echo "=== 验证 ==="
"$BT/apksigner.bat" verify --print-certs "$PROJ/$APK_NAME" | head -6
ls -lh "$PROJ/$APK_NAME"
echo "构建完成: $PROJ/$APK_NAME"
