#!/bin/bash
# Builds and signs the مطبخي APK. Usage:  VC=4 VN=1.3 ./build.sh
#
# REQUIRED: the original signing key. Every release MUST use the same key as
# v1.0, or the new APK will not install over an older one. The keystore is NOT
# in this repo. Put it at $KS (default /tmp/mbpriv/matbakhy.jks, alias matbakhy)
# with its password in $KSPASS (default /tmp/mbpriv/.kspass).
# If the key is missing this script stops. Do NOT generate a new key.
set -e
cd "$(dirname "$0")"

SDK=${SDK:-/tmp/sdk}
BT=$SDK/build-tools/34.0.0
JAR=$SDK/platforms/android-34/android.jar
JDK=${JDK:-/tmp/jdk}
KS=${KS:-/tmp/mbpriv/matbakhy.jks}
KSPASS=${KSPASS:-/tmp/mbpriv/.kspass}
VC=${VC:?set VC (versionCode, must be higher than the published one)}
VN=${VN:?set VN (versionName, e.g. 1.4)}

[ -f "$KS" ] || { echo "ERROR: signing keystore not found at $KS. Get the original key; never create a new one."; exit 1; }
[ -f "$KSPASS" ] || { echo "ERROR: keystore password file not found at $KSPASS"; exit 1; }

rm -rf build && mkdir -p build/gen build/classes build/dex
$BT/aapt2 compile --dir res -o build/res.zip
# the manifest carries the version, so stamp it from VC/VN before linking
sed -e "s/android:versionCode=\"[0-9]*\"/android:versionCode=\"${VC}\"/" \
    -e "s/android:versionName=\"[^\"]*\"/android:versionName=\"${VN}\"/" \
    AndroidManifest.xml > build/AndroidManifest.xml
grep -q "android:versionCode=\"${VC}\"" build/AndroidManifest.xml || { echo "ERROR: could not stamp versionCode ${VC}"; exit 1; }
$BT/aapt2 link -o build/base.apk -I $JAR --manifest build/AndroidManifest.xml -R build/res.zip \
  -A assets --java build/gen --min-sdk-version 21 --target-sdk-version 34 \
  --version-code ${VC} --version-name ${VN} --auto-add-overlay
$JDK/bin/javac -encoding UTF-8 --release 8 -classpath $JAR -d build/classes \
  $(find build/gen -name '*.java') $(find src -name '*.java')
$BT/d8 --lib $JAR --min-api 21 --release --output build/dex $(find build/classes -name '*.class')
python3 - <<'PY'
import zipfile, shutil
shutil.copy('build/base.apk','build/withdex.apk')
with zipfile.ZipFile('build/withdex.apk','a',zipfile.ZIP_DEFLATED) as z:
    z.write('build/dex/classes.dex','classes.dex')
PY
$BT/zipalign -f -p 4 build/withdex.apk build/aligned.apk
PASS=$(cat "$KSPASS")
$BT/apksigner sign --ks "$KS" --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --out build/matbakhy-${VN}.apk build/aligned.apk
$BT/apksigner verify --print-certs build/matbakhy-${VN}.apk
echo "---"
BADGING=$($BT/aapt dump badging build/matbakhy-${VN}.apk | head -1)
echo "$BADGING" | grep -q "versionCode='${VC}'" || { echo "ERROR: APK versionCode is not ${VC}: $BADGING"; exit 1; }
echo "$BADGING" | grep -q "versionName='${VN}'" || { echo "ERROR: APK versionName is not ${VN}: $BADGING"; exit 1; }
echo "$BADGING"
ls -la build/matbakhy-${VN}.apk
