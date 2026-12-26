#!/usr/bin/env bash
# Builds both APKs into out/. Needs: android-sdk-platform-23 aapt dalvik-exchange zipalign apksigner python3 + a JDK
set -euo pipefail
cd "$(dirname "$0")"
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
KS="${KEYSTORE:-build/tvcast.keystore}"
PASS="${KEYSTORE_PASS:-android}"
rm -rf build/tv build/phone out
mkdir -p build out
if [ ! -f "$KS" ]; then
  echo "No signing key found: making a temporary one (updates will need an uninstall first)"
  keytool -genkeypair -keystore "$KS" -storepass "$PASS" -keypass "$PASS" -alias tvcast \
    -keyalg RSA -keysize 2048 -validity 10000 -dname CN=TVCast
fi
for app in tv phone; do
  b=build/$app
  mkdir -p $b/gen $b/classes
  # -0 arsc: newer Android refuses a compressed resource table
  aapt package -f -m -0 arsc -M $app/AndroidManifest.xml -S $app/res -I $JAR -J $b/gen -F $b/unsigned.apk
  javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $JAR -d $b/classes \
    $(find common/java $app/java $b/gen -name '*.java')
  dalvik-exchange --dex --output=$b/classes.dex $b/classes
  (cd $b && aapt add unsigned.apk classes.dex >/dev/null)
  if [ $app = phone ]; then python3 patch_manifest.py $b/unsigned.apk; fi
  zipalign -f 4 $b/unsigned.apk $b/aligned.apk
  apksigner sign --ks "$KS" --ks-pass "pass:$PASS" --out out/modern-cast-$app.apk $b/aligned.apk
  apksigner verify out/modern-cast-$app.apk
done
rm -f out/*.idsig
ls -l out
