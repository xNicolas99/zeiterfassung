#!/usr/bin/env bash
set -Eeuo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/android-env.sh
[[ -f gradlew && -f gradle/wrapper/gradle-wrapper.jar && -d app ]] || {
  echo 'Android project not initialized. Implement app and generate/commit the verified Gradle wrapper first.' >&2
  exit 2
}
bash scripts/check-env.sh
bash ./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
mapfile -t apks < <(find app/build/outputs/apk/debug -type f -name '*.apk' -print)
(( ${#apks[@]} > 0 )) || { echo 'No debug APK produced.' >&2; exit 1; }
printf 'Debug APK: %s\n' "${apks[@]}"
