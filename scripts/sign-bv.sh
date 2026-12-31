#!/usr/bin/env bash
set -euo pipefail
umask 077
input=${1:?unsigned APK required}
output=${2:?output APK required}
tools="${ANDROID_HOME:?}/build-tools/35.0.0"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
printf '%s' "${BV_PKCS12_BASE64:?}" | base64 --decode > "$tmp/signing.p12"
unset BV_PKCS12_BASE64
"$tools/zipalign" -p 4 "$input" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$tmp/signing.p12" --ks-type PKCS12 \
    --ks-key-alias bv-launcher --ks-pass env:BV_STORE_PASSWORD --key-pass env:BV_KEY_PASSWORD \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --v4-signing-enabled false --out "$tmp/signed.apk" "$tmp/aligned.apk"
unset BV_STORE_PASSWORD BV_KEY_PASSWORD
bash "$(dirname "$0")/verify-bv.sh" "$tmp/signed.apk"
mv "$tmp/signed.apk" "$output"
