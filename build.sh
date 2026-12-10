#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
: "${ANDROID_JAR:?Pad naar platforms/android-35/android.jar}"
: "${ANDROID_BUILD_TOOLS:?Pad naar build-tools/35.0.0}"
# Optional experimental unsigned AAB; never generates or changes a signing key.
if [[ "${1:-}" == "--bundle" ]]; then
    shift
    exec bash scripts/build-bundle.sh "$@"
fi
unsigned=false
if [[ "${1:-}" == "--unsigned" ]]; then
    unsigned=true
    shift
fi
default_output=out/iziAirco.apk
if "$unsigned"; then default_output=out/iziAirco-unsigned.apk; fi
output="${1:-$default_output}"
rm -rf out/classes out/dex out/generated
mkdir -p out/classes out/dex out/generated "$(dirname "$output")"
rm -f out/classes.jar out/resources.zip out/unsigned.apk out/aligned.apk
"$ANDROID_BUILD_TOOLS/aapt2" compile --dir res -o out/resources.zip
"$ANDROID_BUILD_TOOLS/aapt2" link -A assets -I "$ANDROID_JAR" --manifest AndroidManifest.xml --custom-package nl.iziairco --java out/generated -o out/unsigned.apk out/resources.zip
if [[ -n "${AIRCO_ECJ_JAR:-}" ]]; then
    cp "$ANDROID_JAR" out/android-compiler.jar
    zip -qd out/android-compiler.jar 'java/*' 'javax/*' 'org/w3c/*' 'org/xml/*' 'org/ietf/*'
    java -jar "$AIRCO_ECJ_JAR" -1.8 -proc:none -classpath out/android-compiler.jar -d out/classes out/generated/nl/iziairco/R.java src/nl/iziairco/*.java
else
    javac --release 8 -proc:none -classpath "$ANDROID_JAR" -d out/classes out/generated/nl/iziairco/R.java src/nl/iziairco/*.java
fi
jar_path="$PWD/out/classes.jar"
(cd out/classes && zip -q -r "$jar_path" .)
"$ANDROID_BUILD_TOOLS/d8" --min-api 29 --lib "$ANDROID_JAR" --output out/dex "$jar_path"
# Use a fixed ZIP timestamp to reproduce the unsigned APK.
TZ=UTC0 touch -t 200001010000 out/dex/classes.dex
(cd out/dex && TZ=UTC0 zip -X -q -0 ../unsigned.apk classes.dex)
"$ANDROID_BUILD_TOOLS/zipalign" -f -p 4 out/unsigned.apk out/aligned.apk

if "$unsigned"; then
    cp out/aligned.apk "$output"
    exit 0
fi

if [[ -n "${AIRCO_SIGNING_KEY:-}" ]]; then
    signing_key="$AIRCO_SIGNING_KEY"
    : "${AIRCO_KEY_PASSWORD:?Set AIRCO_KEY_PASSWORD for your signing key}"
    [[ -f "$signing_key" ]] || { printf 'Signing key not found.\n' >&2; exit 1; }
else
    signing_key="$PWD/out/local-signing.p12"
    password_file="$PWD/out/local-signing.password"
    if [[ -z "${AIRCO_KEY_PASSWORD:-}" ]]; then
        if [[ ! -f "$password_file" ]]; then
            if [[ -f "$signing_key" ]]; then
                printf 'Set AIRCO_KEY_PASSWORD for the existing local signing key.\n' >&2
                exit 1
            fi
            (umask 077; od -An -N24 -tx1 /dev/urandom | tr -d ' \n' > "$password_file")
        fi
        AIRCO_KEY_PASSWORD="$(cat "$password_file")"
    fi
fi
export AIRCO_KEY_PASSWORD
if [[ ! -f "$signing_key" ]]; then
    (umask 077; keytool -genkeypair -keystore "$signing_key" -storetype PKCS12 -storepass:env AIRCO_KEY_PASSWORD \
        -alias airco -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=iziAirco local test build")
fi
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks "$signing_key" --ks-key-alias airco \
    --ks-pass env:AIRCO_KEY_PASSWORD --out "$output" out/aligned.apk
"$ANDROID_BUILD_TOOLS/apksigner" verify --verbose "$output"
