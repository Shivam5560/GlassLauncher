#!/bin/zsh
# Builds GlassTone.apk, which lets Glass move the whole screen's white point (True Tone). No root. Install with:
#   adb install -r --bypass-low-target-sdk-block tools/tone/build/GlassTone.apk
set -e
cd "${0:A:h}"; T=~/Library/Android/sdk/build-tools/35.0.0; J=~/Library/Android/sdk/platforms/android-35/android.jar
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
rm -rf build; mkdir -p build/classes
$JAVA_HOME/bin/javac -source 11 -target 11 -Xlint:-options -cp $J -d build/classes ToneProvider.java
$T/d8 --min-api 31 --lib $J --output build build/classes/com/shivam/glasstone/*.class
$T/aapt2 link -o build/raw.apk -I $J --manifest AndroidManifest.xml
(cd build && zip -q raw.apk classes.dex)
$T/zipalign -f 4 build/raw.apk build/aligned.apk
$T/apksigner sign --ks ../../app/debug.keystore --ks-pass pass:android --key-pass pass:android --out build/GlassTone.apk build/aligned.apk
ls -la build/GlassTone.apk
