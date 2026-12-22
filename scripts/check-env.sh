#!/usr/bin/env bash
set -Eeuo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/android-env.sh
failed=0
check() {
  if "$@"; then printf 'OK: %s\n' "$*"; else printf 'MISSING: %s\n' "$*" >&2; failed=1; fi
}
echo "ANDROID_HOME=$ANDROID_HOME"
echo "GRADLE_HOME=$GRADLE_HOME"
if java -version 2>&1 | grep -Eq 'version "17([."]|$)'; then echo 'OK: JDK 17'; else echo 'MISSING: JDK 17' >&2; failed=1; fi
check test -x "$WORKLOG_SDKMANAGER"
check test -f "$ANDROID_HOME/platforms/android-${WORKLOG_SDK_API}.0/android.jar"
check test -x "$ANDROID_HOME/build-tools/$WORKLOG_BUILD_TOOLS/apksigner"
check test -x "$ANDROID_HOME/build-tools/$WORKLOG_BUILD_TOOLS/zipalign"
check test -x "$ANDROID_HOME/platform-tools/adb"
check test -x "$GRADLE_HOME/bin/gradle"
if [[ -x "$GRADLE_HOME/bin/gradle" ]]; then "$GRADLE_HOME/bin/gradle" --version; fi
if command -v gh >/dev/null; then gh --version; else echo 'Optional: gh CLI unavailable'; fi
if [[ -r /dev/kvm && -w /dev/kvm ]]; then echo 'KVM device accessible (emulator still needs verification)'; else echo 'KVM unavailable: hardware-accelerated emulator not verified'; fi
if [[ -f gradlew && -f gradle/wrapper/gradle-wrapper.jar ]]; then echo 'Project wrapper exists.'; else echo 'Project not initialized: wrapper intentionally absent.'; fi
exit "$failed"
