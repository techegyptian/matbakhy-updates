#!/bin/bash
set -e
cd /tmp/kitchen
SDK=/tmp/sdk; BT=$SDK/android-14; JAR=$SDK/android-34/android.jar; JDK=/tmp/jdk
rm -rf build && mkdir -p build/gen build/classes build/dex
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -o build/base.apk -I $JAR --manifest AndroidManifest.xml -R build/res.zip \
  -A assets --java build/gen --min-sdk-version 21 --target-sdk-version 34 \
  --version-code 2 --version-name 1.1 --auto-add-overlay
$JDK/bin/javac --release 8 -classpath $JAR -d build/classes \
  $(find build/gen -name '*.java') $(find src -name '*.java') 2>/dev/null || true
$BT/d8 --lib $JAR --min-api 21 --release --output build/dex $(find build/classes -name '*.class')
python3 - <<'PY'
import zipfile, shutil
shutil.copy('build/base.apk','build/withdex.apk')
with zipfile.ZipFile('build/withdex.apk','a',zipfile.ZIP_DEFLATED) as z:
    z.write('build/dex/classes.dex','classes.dex')
PY
$BT/zipalign -f -p 4 build/withdex.apk build/aligned.apk
if [ ! -f matbakhy.jks ]; then
  PASS=$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 20)
  echo "$PASS" > .kspass
  $JDK/bin/keytool -genkeypair -keystore matbakhy.jks -alias matbakhy -keyalg RSA -keysize 2048 \
    -validity 10950 -storepass "$PASS" -keypass "$PASS" \
    -dname "CN=Matbakhy, O=techegyptian, C=EG" >/dev/null 2>&1
fi
PASS=$(cat .kspass)
$BT/apksigner sign --ks matbakhy.jks --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --out build/matbakhy-v1.1.apk build/aligned.apk
$BT/apksigner verify --print-certs build/matbakhy-v1.1.apk
echo "---"
$BT/aapt dump badging build/matbakhy-v1.1.apk | head -6
ls -la build/matbakhy-v1.1.apk
