#!/usr/bin/env bash
# XYQEN Missile Sim APK build — direct toolchain, no Gradle.
# Toolchain vendored in ../xyqen-android/tools (symlinked as tools/).
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="$PWD/tools/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$PWD/tools/android-sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
APP=app/src/main
OUT=build
rm -rf "$OUT/classes" "$OUT/dex" "$OUT/gen"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"
echo "== compile resources =="
"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
echo "== link =="
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest "$APP/AndroidManifest.xml" -A "$APP/assets" \
  --java "$OUT/gen" "$OUT/res.zip"
echo "== javac =="
find "$APP/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 11 -target 11 -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"
echo "== d8 =="
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')
echo "== package =="
cp "$OUT/unsigned.apk" "$OUT/packaged.apk"
(cd "$OUT/dex" && zip -q ../packaged.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/packaged.apk" "$OUT/aligned.apk"
echo "== sign =="
KS="$PWD/xyqen-missilesim-release.keystore"
PASS_FILE="$PWD/keystore-password.txt"
if [ ! -f "$KS" ]; then
  python3 -c "import secrets,string; print(''.join(secrets.choice(string.ascii_letters+string.digits) for _ in range(32)))" > "$PASS_FILE"
  chmod 600 "$PASS_FILE"
  keytool -genkeypair -keystore "$KS" -alias xyqen-missilesim -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass "$(cat "$PASS_FILE")" -keypass "$(cat "$PASS_FILE")" \
    -dname "CN=XYQEN Missile Sim, O=XYQEN, C=US" >/dev/null 2>&1
  echo "generated release keystore (password in keystore-password.txt, 0600)"
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$(cat "$PASS_FILE")" \
  --key-pass "pass:$(cat "$PASS_FILE")" \
  --out "$OUT/xyqen-missilesim.apk" "$OUT/aligned.apk"
echo "== verify =="
"$BT/apksigner" verify --verbose "$OUT/xyqen-missilesim.apk" | sed -n "1,5p"
"$BT/aapt2" dump badging "$OUT/xyqen-missilesim.apk" | sed -n "1,8p"
ls -la "$OUT/xyqen-missilesim.apk"
mkdir -p "$HOME/workspace/your_files"
cp "$OUT/xyqen-missilesim.apk" "$HOME/workspace/your_files/xyqen-missilesim.apk"
echo "APK -> ~/workspace/your_files/xyqen-missilesim.apk"
