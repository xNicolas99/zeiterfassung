#!/usr/bin/env bash
# Source this file in a Bash shell; no network calls.
export WORKLOG_TOOLCHAIN_HOME="${WORKLOG_TOOLCHAIN_HOME:-$HOME/.local/share/zeiterfassung}"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$WORKLOG_TOOLCHAIN_HOME/android-sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export WORKLOG_SDK_API=37
export WORKLOG_BUILD_TOOLS=36.0.0
export WORKLOG_CMDLINE_TOOLS=15859902
export WORKLOG_GRADLE_VERSION=9.6.1
export GRADLE_HOME="$WORKLOG_TOOLCHAIN_HOME/gradle-$WORKLOG_GRADLE_VERSION"
export WORKLOG_SDKMANAGER="$ANDROID_HOME/cmdline-tools/$WORKLOG_CMDLINE_TOOLS/bin/sdkmanager"
export PATH="$GRADLE_HOME/bin:$ANDROID_HOME/cmdline-tools/$WORKLOG_CMDLINE_TOOLS/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/$WORKLOG_BUILD_TOOLS:$PATH"

# Prefer a known JDK 17 when available, rather than a random global Java.
for candidate in /usr/lib/jvm/java-17-openjdk-* /usr/lib/jvm/temurin-17-jdk-*; do
  if [[ -x "$candidate/bin/java" ]]; then
    export JAVA_HOME="$candidate"
    break
  fi
done
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
