#!/usr/bin/env bash
# Verify the exact APK intended for a GitHub prerelease. Never sign here.
set -Eeuo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/android-env.sh"
apk="${1:?Usage: check-preview.sh APK TAG}"
tag="${2:?Missing preview tag}"
[[ "$tag" =~ ^v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)-rc\.[1-9][0-9]*$ ]]
zipalign -c -P 16 4 "$apk"
apksigner verify --verbose --print-certs "$apk"
badging="$(aapt2 dump badging "$apk")"
grep -E '^(package:|native-code:|launchable-activity:)' <<< "$badging"
grep -qE "^package: name='io\.github\.xnicolas99\.zeiterfassung\.preview' versionCode='[1-9][0-9]*' " <<< "$badging"
grep -Fq "versionName='${tag#v}' " <<< "$badging"
grep -q '^launchable-activity:' <<< "$badging"
if grep -q '^application-debuggable' <<< "$badging"; then
  echo 'Debuggable APK rejected.' >&2
  exit 1
fi
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
  grep -E "^native-code: .*'${abi}'" <<< "$badging" > /dev/null
done
