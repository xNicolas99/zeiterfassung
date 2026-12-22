#!/usr/bin/env bash
set -Eeuo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
source scripts/android-env.sh
if [[ "${1:-}" != --accept-licenses || $# != 1 ]]; then
  echo 'Usage: bash scripts/setup-android.sh --accept-licenses'
  echo 'Only use that flag after accepting the Android SDK license terms: https://developer.android.com/studio/terms'
  exit 2
fi
if [[ "$(uname -s)" != Linux || "$(uname -m)" != x86_64 ]]; then
  echo 'This bootstrap is for Linux x86_64. Install equivalent tools locally otherwise.' >&2
  exit 1
fi
java17() { command -v java >/dev/null && java -version 2>&1 | grep -Eq 'version "17([."]|$)'; }
if ! java17 || ! command -v curl >/dev/null || ! command -v unzip >/dev/null; then
  if [[ "$(id -u)" == 0 ]]; then apt=(apt-get); else apt=(sudo apt-get); fi
  "${apt[@]}" update
  "${apt[@]}" install -y openjdk-17-jdk-headless curl unzip ca-certificates
  source scripts/android-env.sh
fi
java17 || { echo 'JDK 17 is required; set JAVA_HOME accordingly.' >&2; exit 1; }
mkdir -p "$WORKLOG_TOOLCHAIN_HOME" "$ANDROID_HOME/cmdline-tools"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
download_verified() {
  local url="$1" digest="$2" output="$3"
  curl --fail --location --retry 3 --proto '=https' --proto-redir '=https' --output "$output" "$url"
  printf '%s  %s\n' "$digest" "$output" | sha256sum --check --status
}
if [[ ! -x "$WORKLOG_SDKMANAGER" ]]; then
  sdk_zip="$tmp/cmdline-tools.zip"
  download_verified "https://dl.google.com/android/repository/commandlinetools-linux-${WORKLOG_CMDLINE_TOOLS}_latest.zip" \
    4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583 "$sdk_zip"
  unzip -q "$sdk_zip" -d "$tmp/sdk"
  [[ ! -e "$ANDROID_HOME/cmdline-tools/$WORKLOG_CMDLINE_TOOLS" ]] || { echo 'Incomplete existing SDK tools directory; inspect before retrying.' >&2; exit 1; }
  mv "$tmp/sdk/cmdline-tools" "$ANDROID_HOME/cmdline-tools/$WORKLOG_CMDLINE_TOOLS"
fi
# sdkmanager exits early after accepting all licenses; ignore yes SIGPIPE, not sdkmanager errors.
set +o pipefail
yes | "$WORKLOG_SDKMANAGER" --sdk_root="$ANDROID_HOME" --licenses
set -o pipefail
"$WORKLOG_SDKMANAGER" --sdk_root="$ANDROID_HOME" \
  "platform-tools" "platforms;android-${WORKLOG_SDK_API}.0" "build-tools;$WORKLOG_BUILD_TOOLS"
if [[ ! -x "$GRADLE_HOME/bin/gradle" ]]; then
  gradle_zip="$tmp/gradle.zip"
  download_verified "https://downloads.gradle.org/distributions/gradle-${WORKLOG_GRADLE_VERSION}-bin.zip" \
    9c0f7faeeb306cb14e4279a3e084ca6b596894089a0638e68a07c945a32c9e14 "$gradle_zip"
  unzip -q "$gradle_zip" -d "$tmp"
  [[ ! -e "$GRADLE_HOME" ]] || { echo 'Incomplete existing Gradle directory; inspect before retrying.' >&2; exit 1; }
  mv "$tmp/gradle-$WORKLOG_GRADLE_VERSION" "$GRADLE_HOME"
fi
bash scripts/check-env.sh
