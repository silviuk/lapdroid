#!/usr/bin/env bash
# Build the Bluetooth-only companion using the same SDK tools as the full app.
set -euo pipefail
cd "$(dirname "$0")/.."
sdk=${ANDROID_HOME:-/opt/android-sdk}
tools=${BUILD_TOOLS:-$sdk/build-tools/android-13}
jar=${ANDROID_JAR:-$sdk/platforms/android-13/android.jar}
main=android/app/src/main
remote=android/app/src/remote
pkg=com/antigravity/btbridge
mkdir -p .build
work=$(mktemp -d .build/remote.XXXXXXXX)
mkdir -p "$work"/{gen,obj,res/{values,values-night,layout,drawable}}
for variant in values values-night; do
    cp "$main/res/$variant"/{colors,styles}.xml "$work/res/$variant/"
done
cp -r "$main/res"/mipmap-* "$work/res/"
cp "$main/res/layout/activity_digitizer.xml" "$work/res/layout/"
cp "$main/res/drawable"/{m3_btn_tonal,m3_btn_filled_primary,m3_btn_outlined,m3_card_bg}.xml "$work/res/drawable/"
"$tools/aapt2" compile --dir "$work/res" -o "$work/res.zip"
"$tools/aapt2" link -I "$jar" --manifest "$remote/AndroidManifest.xml" \
    --custom-package com.antigravity.btbridge --java "$work/gen" -o "$work/base.apk" "$work/res.zip"
javac --release 11 -cp "$jar" -d "$work/obj" "$work/gen/$pkg/R.java" \
    "$main/java/$pkg"/{Protocol,PeerSearch,ThemedActivity,InputAccess,CombinedPad,TouchRouter,PcActivity,PcPad,PcCommands,PcEditor,DigitizerView,DigitizerActivity}.java \
    "$remote/java/$pkg"/{BluetoothBridgeService,RemoteActivity}.java
"$tools/d8" --min-api 26 --lib "$jar" --output "$work" "$work/obj/$pkg"/*.class
zip -qj "$work/base.apk" "$work/classes.dex"
"$tools/zipalign" -f -p 4 "$work/base.apk" "$work/aligned.apk"
if [[ -n "${REMOTE_KEYSTORE:-}" ]]; then
    : "${REMOTE_STORE_PASS:?Set REMOTE_STORE_PASS for release signing}"
    out=.build/Lapdroid-Remote.apk
    "$tools/apksigner" sign --ks "$REMOTE_KEYSTORE" --ks-pass env:REMOTE_STORE_PASS --out "$out" "$work/aligned.apk"
else
    if [[ ! -f .build/debug.jks ]]; then
        keytool -genkeypair -keystore .build/debug.jks -storepass android -alias debug \
            -keyalg RSA -validity 365 -dname CN=LapdroidDebug
    fi
    out=.build/Lapdroid-Remote-debug.apk
    "$tools/apksigner" sign --ks .build/debug.jks --ks-pass pass:android --out "$out" "$work/aligned.apk"
fi
"$tools/apksigner" verify "$out"
"$tools/aapt2" dump permissions "$out"
echo "$out"
