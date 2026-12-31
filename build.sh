#!/bin/bash
# Builds sofa.apk with only the Android SDK and a JDK. No Gradle, nothing downloaded.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT=$(ls -d "$SDK"/build-tools/* | grep -v -- '-rc' | sort -V | tail -1)
JAR=$(ls -d "$SDK"/platforms/android-[0-9]* | sort -V | tail -1)/android.jar
rm -rf build && mkdir -p build/classes build/gen
"$BT/aapt2" compile --dir app/res -o build/res.zip
"$BT/aapt2" link -I "$JAR" --manifest app/AndroidManifest.xml -A app/assets --java build/gen -o build/raw.apk build/res.zip
javac -nowarn -Xlint:-options --release 11 -cp "$JAR" -d build/classes app/src/tv/sofa/home/*.java build/gen/tv/sofa/home/R.java
"$BT/d8" --release --min-api 23 --lib "$JAR" --output build $(find build/classes -name '*.class')
(cd build && zip -qj raw.apk classes.dex)
"$BT/zipalign" -f 4 build/raw.apk build/aligned.apk
# Keep this file: Android only accepts updates signed with the same key.
[ -f sofa.keystore ] || keytool -genkeypair -keystore sofa.keystore -storepass sofa-local -alias sofa -keyalg RSA \
  -keysize 2048 -validity 10000 -dname "CN=Sofa" 2>/dev/null
"$BT/apksigner" sign --ks sofa.keystore --ks-pass pass:sofa-local --out sofa.apk build/aligned.apk
rm -f sofa.apk.idsig
echo "Built sofa.apk ($(du -h sofa.apk | cut -f1 | tr -d ' '))"
