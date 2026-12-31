#!/usr/bin/env bash
set -euo pipefail
apk=${1:?APK required}
expected=21e6b3f6a5678cbf747324d730ec2244f2893e1c0dec62ae7badc21a76d8a109
tools="${ANDROID_HOME:?}/build-tools/35.0.0"
report=$("$tools/apksigner" verify --verbose --print-certs "$apk")
actual=$(sed -nE 's/^Signer #[0-9]+ certificate SHA-256 digest: ([[:xdigit:]]+)$/\1/p' <<<"$report")
if ! grep -Fxq 'Number of signers: 1' <<<"$report" || [[ "${actual,,}" != "$expected" ]]; then
    echo 'Unexpected signing certificate' >&2
    exit 1
fi
badging=$("$tools/aapt" dump badging "$apk")
grep -q "^package: name='com.bv.libauto.yaris' " <<<"$badging"
"$tools/zipalign" -c -p 4 "$apk"
echo "BV Launcher SHA-256: $actual"
