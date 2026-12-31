#!/usr/bin/env bash
set -euo pipefail
umask 077
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
# Verify the actual debug APK without accessing Gradle's private signing key.
if bash scripts/verify-bv.sh "$1" >"$tmp/debug.log" 2>&1; then
    echo 'Debug certificate accepted as permanent' >&2
    exit 1
fi
grep -Fxq 'Unexpected signing certificate' "$tmp/debug.log" || { cat "$tmp/debug.log" >&2; exit 1; }
echo 'Debug signature rejected before publication'

# Exercise the signing script with an isolated one-day test identity.
export BV_STORE_PASSWORD=android BV_KEY_PASSWORD=android
keytool -genkeypair -noprompt -alias bv-launcher -dname "CN=BV CI Test Only" \
    -keyalg RSA -keysize 2048 -validity 1 -keystore "$tmp/test.p12" \
    -storetype PKCS12 -storepass android -keypass android
BV_PKCS12_BASE64=$(base64 -w0 "$tmp/test.p12")
export BV_PKCS12_BASE64
if bash scripts/sign-bv.sh "$1" "$tmp/result.apk" >"$tmp/log" 2>&1; then
    echo 'Temporary certificate accepted as permanent' >&2
    exit 1
fi
grep -Fxq 'Unexpected signing certificate' "$tmp/log"
test ! -e "$tmp/result.apk"
echo 'Temporary signature rejected before publication'

# Test a matching pin only in an isolated fixture. Production has no override.
tools="$ANDROID_HOME/build-tools/35.0.0"
pin=$(keytool -exportcert -alias bv-launcher -keystore "$tmp/test.p12" -storepass android | sha256sum | cut -d' ' -f1)
[[ "$pin" =~ ^[a-f0-9]{64}$ ]]
cp scripts/sign-bv.sh "$tmp/"
sed "s/^expected=.*/expected=$pin/" scripts/verify-bv.sh > "$tmp/verify-bv.sh"
bash "$tmp/sign-bv.sh" "$1" "$tmp/result.apk"
"$tools/apksigner" verify "$tmp/result.apk"
printf 'corruption' >> "$tmp/result.apk"
if bash "$tmp/verify-bv.sh" "$tmp/result.apk" >/dev/null 2>&1; then
    echo 'Damaged APK accepted' >&2
    exit 1
fi
echo 'Matching fixture accepted and damaged APK rejected'
