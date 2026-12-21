#!/bin/bash
set -euo pipefail

BASE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK_BUILD_TOOLS="${BUILD_TOOLS:-/opt/android-sdk/build-tools/36.0.0}"
ANDROID_JAR="${ANDROID_JAR:-/opt/android-sdk/platforms/android-36/android.jar}"
BIN_DIR="${BIN_DIR:-${BASE_DIR}/../bin}"
BUILD_DIR="${BUILD_DIR:-${BASE_DIR}/build}"

mkdir -p "${BIN_DIR}" "${BUILD_DIR}/gen" "${BUILD_DIR}/compiled_res" "${BUILD_DIR}/obj"

mkdir -p "${BUILD_DIR}/assets"
cp "${BASE_DIR}/../PRIVACY.md" "${BUILD_DIR}/assets/PRIVACY.md"

echo "=== 1. Compiling Android Resources with AAPT2 ==="
"${SDK_BUILD_TOOLS}/aapt2" compile --dir "${BASE_DIR}/app/src/main/res" -o "${BUILD_DIR}/compiled_res.zip"

echo "=== 2. Linking Resources and Generating R.java ==="
"${SDK_BUILD_TOOLS}/aapt2" link \
    -I "${ANDROID_JAR}" \
    --manifest "${BASE_DIR}/app/src/main/AndroidManifest.xml" \
    --min-sdk-version 26 \
    -A "${BUILD_DIR}/assets" \
    --java "${BUILD_DIR}/gen" \
    -o "${BUILD_DIR}/unaligned.apk" \
    "${BUILD_DIR}/compiled_res.zip"

echo "=== 3. Compiling Java Source Files ==="
javac --release 11 \
    -cp "${ANDROID_JAR}:${BUILD_DIR}/gen" \
    -d "${BUILD_DIR}/obj" \
    $(find "${BUILD_DIR}/gen" "${BASE_DIR}/app/src/main/java" -name "*.java")

echo "=== 4. Converting Bytecode to DEX with D8 ==="
"${SDK_BUILD_TOOLS}/d8" \
    --min-api 26 --lib "${ANDROID_JAR}" \
    --output "${BUILD_DIR}" \
    $(find "${BUILD_DIR}/obj" -name "*.class")

echo "=== 5. Adding classes.dex to APK ==="
cd "${BUILD_DIR}"
zip -uj "${BUILD_DIR}/unaligned.apk" classes.dex
cd "${BASE_DIR}"

echo "=== 6. Aligning APK with zipalign ==="
rm -f "${BIN_DIR}/Lapdroid-unsigned.apk" "${BIN_DIR}/Lapdroid.apk"
"${SDK_BUILD_TOOLS}/zipalign" -v -p 4 "${BUILD_DIR}/unaligned.apk" "${BIN_DIR}/Lapdroid-unsigned.apk"

if [[ "${UNSIGNED_ONLY:-0}" == 1 ]]; then
    echo "Unsigned package for downstream signing: ${BIN_DIR}/Lapdroid-unsigned.apk"
    exit 0
fi

echo "=== 7. Signing APK with apksigner (Formal Release Certificate) ==="
KEYSTORE="${LAPDROID_KEYSTORE:-${BUILD_DIR}/lapdroid-release.keystore}"
if [[ ! -f "$KEYSTORE" ]]; then
    echo "Missing signing key. Set LAPDROID_KEYSTORE and LAPDROID_STORE_PASS. Never generate a replacement silently." >&2
    exit 1
fi
: "${LAPDROID_STORE_PASS:?Set LAPDROID_STORE_PASS for release signing}"
export LAPDROID_KEY_PASS="${LAPDROID_KEY_PASS:-$LAPDROID_STORE_PASS}"

"${SDK_BUILD_TOOLS}/apksigner" sign \
    --ks "${KEYSTORE}" \
    --ks-pass env:LAPDROID_STORE_PASS \
    --ks-key-alias lapdroidkey \
    --key-pass env:LAPDROID_KEY_PASS \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --out "${BIN_DIR}/Lapdroid.apk" \
    "${BIN_DIR}/Lapdroid-unsigned.apk"

rm -f "${BIN_DIR}/Lapdroid-unsigned.apk"

echo "=== SUCCESS! Lapdroid APK generated: ${BIN_DIR}/Lapdroid.apk ==="
ls -lh "${BIN_DIR}/Lapdroid.apk"

echo "=== 8. Building Android App Bundle (AAB) with Bundletool ==="
AAB_DIR="${BUILD_DIR}/aab_module"
rm -rf "${AAB_DIR}"
mkdir -p "${AAB_DIR}/manifest" "${AAB_DIR}/dex" "${AAB_DIR}/res"

# Generate proto resource apk
"${SDK_BUILD_TOOLS}/aapt2" link \
    --proto-format \
    -I "${ANDROID_JAR}" \
    --manifest "${BASE_DIR}/app/src/main/AndroidManifest.xml" \
    --min-sdk-version 26 \
    -A "${BUILD_DIR}/assets" \
    -o "${BUILD_DIR}/proto_res.apk" \
    "${BUILD_DIR}/compiled_res.zip"

rm -rf "${BUILD_DIR}/proto_extracted"
unzip -q "${BUILD_DIR}/proto_res.apk" -d "${BUILD_DIR}/proto_extracted"
cp "${BUILD_DIR}/proto_extracted/AndroidManifest.xml" "${AAB_DIR}/manifest/"
[ -f "${BUILD_DIR}/proto_extracted/resources.pb" ] && cp "${BUILD_DIR}/proto_extracted/resources.pb" "${AAB_DIR}/"
[ -d "${BUILD_DIR}/proto_extracted/res" ] && cp -r "${BUILD_DIR}/proto_extracted/res" "${AAB_DIR}/"
cp "${BUILD_DIR}/classes.dex" "${AAB_DIR}/dex/"

cp -r "${BUILD_DIR}/proto_extracted/assets" "${AAB_DIR}/"
(cd "${AAB_DIR}" && zip -q -r "${BUILD_DIR}/base.zip" .)
BUNDLETOOL="${BUNDLETOOL:-/opt/bundletool/bundletool.jar}"
if [ -f "$BUNDLETOOL" ]; then
    java -jar "$BUNDLETOOL" build-bundle \
        --modules="${BUILD_DIR}/base.zip" \
        --output="${BIN_DIR}/Lapdroid.aab" --overwrite
    jarsigner -keystore "${KEYSTORE}" \
        -storepass:env LAPDROID_STORE_PASS \
        -keypass:env LAPDROID_KEY_PASS \
        "${BIN_DIR}/Lapdroid.aab" lapdroidkey
    java -jar "$BUNDLETOOL" validate --bundle="${BIN_DIR}/Lapdroid.aab"
    echo "=== SUCCESS! Lapdroid AAB generated: ${BIN_DIR}/Lapdroid.aab ==="
    ls -lh "${BIN_DIR}/Lapdroid.aab"
fi

