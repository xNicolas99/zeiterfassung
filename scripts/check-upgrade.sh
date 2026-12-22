#!/usr/bin/env bash
# Validate a public release or a staged triplet, without installing it.
set -Eeuo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/android-env.sh"
dir=${1:?release directory}
version=${2:?version}
case "$version" in
    1.0.1) code=5 ;;
    1.0.2) code=6 ;;
    *) exit 2 ;;
esac
pkg=io.github.xnicolas99.zeiterfassung
tools="$ANDROID_HOME/build-tools/$WORKLOG_BUILD_TOOLS"
cert=10b3573fc8693d447990ad21c5febf3d5ae41128f50b822c1b22f63bc60e6c58
cd "$dir"
actual="$(sha256sum WorkLog.apk | cut -d' ' -f1)"
if [[ "$version" == 1.0.1 ]]; then
    test "$actual" = 497d23afb5a85237ba214c1d90d7aaff970a349e90228d6f1fdf4de8de789ba6
fi
printf '%s  WorkLog.apk\n' "$actual" | cmp - WorkLog.apk.sha256
size="$(stat --format=%s WorkLog.apk)"
jq -e --arg version "$version" --argjson code "$code" --arg pkg "$pkg" \
      --arg sha "$actual" --argjson size "$size" '
      .schemaVersion == 1 and .applicationId == $pkg and .versionName == $version and
      .versionCode == $code and .apkAsset == "WorkLog.apk" and .sha256 == $sha and
      .sizeBytes == $size and .sizeBytes > 0 and .sizeBytes <= 209715200' update.json > /dev/null
test "$(stat --format=%s update.json)" -le 16384
signers="$("$tools/apksigner" verify --verbose --print-certs WorkLog.apk)"
grep -Fxq 'Number of signers: 1' <<< "$signers"
grep -Fxq "Signer #1 certificate SHA-256 digest: $cert" <<< "$signers"
badging="$("$tools/aapt2" dump badging WorkLog.apk)"
[[ "$badging" == "package: name='$pkg' versionCode='$code' versionName='$version' "* ]]
echo "Verified official WorkLog $version ($code), $size bytes, SHA-256 $actual"
