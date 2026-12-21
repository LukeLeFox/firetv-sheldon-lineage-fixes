#!/bin/sh
# Builds tv-ir-control.apk without Gradle.
# Needs: JDK 17+, android.jar (API >= 23), aapt, zipalign, apksigner, r8.jar (for d8).
# Env: ANDROID_JAR, R8_JAR, KEYSTORE (+ KS_PASS, KEY_ALIAS) — defaults below.
set -e
cd "$(dirname "$0")"
ANDROID_JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
R8_JAR=${R8_JAR:-r8.jar}
KEYSTORE=${KEYSTORE:-debug.keystore}
KS_PASS=${KS_PASS:-android}
B=build
rm -rf $B && mkdir -p $B/gen $B/classes $B/dex dist
aapt package -f -m -J $B/gen -M app/AndroidManifest.xml -S app/res -I "$ANDROID_JAR"
javac --release 8 -nowarn -Xlint:-options -cp "$ANDROID_JAR" -d $B/classes \
    $(find app/src $B/gen -name '*.java')
java -cp "$R8_JAR" com.android.tools.r8.D8 --release --min-api 23 --lib "$ANDROID_JAR" \
    --output $B/dex $(find $B/classes -name '*.class')
aapt package -f -M app/AndroidManifest.xml -S app/res -A app/assets -I "$ANDROID_JAR" -F $B/unsigned.apk
(cd $B/dex && aapt add ../unsigned.apk classes.dex >/dev/null)
zipalign -f 4 $B/unsigned.apk $B/aligned.apk
apksigner sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" ${KEY_ALIAS:+--ks-key-alias $KEY_ALIAS} \
    --out dist/tv-ir-control.apk $B/aligned.apk
apksigner verify dist/tv-ir-control.apk && ls -l dist/tv-ir-control.apk
