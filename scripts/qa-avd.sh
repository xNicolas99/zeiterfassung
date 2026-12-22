#!/usr/bin/env bash
# Run only against the disposable AVD started by this process.
set -Eeuo pipefail
umask 077
source "$(dirname "${BASH_SOURCE[0]}")/android-env.sh"

image='system-images;android-35;google_apis;x86_64'
emulator="$ANDROID_HOME/emulator/emulator"
avdmanager="$(command -v avdmanager || true)"
adb="$ANDROID_HOME/platform-tools/adb"
if [[ ! -c /dev/kvm || ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    echo 'No KVM access for this runner.' >&2
    exit 1
fi
if [[ ! -x "$avdmanager" || ! -x "$adb" || ! -x "$emulator" ||
      ! -s "$ANDROID_HOME/system-images/android-35/google_apis/x86_64/system.img" ]]; then
    echo "Missing emulator, SDK tools or $image." >&2
    exit 1
fi
"$emulator" -accel-check
if [[ ${1:-} == --check ]]; then exit 0; fi

apks=${1:?Pass the APK directory and a new output directory}
out=${2:?Missing output directory}
for version in 1.0.1 1.0.2; do
    bash scripts/check-upgrade.sh "$apks/$version" "$version"
done
mkdir "$out"
tmp="$(mktemp -d "${RUNNER_TEMP:-/tmp}/worklog-XXXXXXXX")"
export ANDROID_AVD_HOME="$tmp/avds"
name="${tmp##*/}"
serial=emulator-5580
pid=
device() { "$adb" -s "$serial" "$@"; }
cleanup() {
    if [[ -n "$pid" ]]; then
        kill "$pid" 2>/dev/null || true
        wait "$pid" 2>/dev/null || true
    fi
    rm -rf -- "$tmp"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

mkdir "$ANDROID_AVD_HOME"
printf 'no\n' | "$avdmanager" create avd --name "$name" --package "$image" --device pixel_6
"$adb" start-server
if "$adb" devices | grep -q "^$serial[[:space:]]"; then
    echo "$serial is already in use. No tests started." >&2
    exit 1
fi
# Keep the time axis on one calendar day, even for a run near midnight UTC.
zone=Etc/UTC
if [[ "$(date -u +%H)" == 23 ]]; then zone=America/Los_Angeles; fi
"$emulator" -avd "$name" -timezone "$zone" -port 5580 -accel on -gpu swiftshader -cores 2 -memory 3072 \
    -no-window -no-snapshot -no-boot-anim -no-audio -no-metrics -camera-back none -camera-front none \
    > "$tmp/emulator.log" 2>&1 &
pid=$!
deadline=$((SECONDS + 360))
until [[ "$(device shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; do
    if ! kill -0 "$pid" 2>/dev/null || (( SECONDS >= deadline )); then
        tail -n 40 "$tmp/emulator.log" >&2
        echo 'Android boot failed.' >&2
        exit 1
    fi
    sleep 3
done
# Refuse to touch a pre-existing emulator or a different device, even after a port race.
test "$(device emu avd name | tr -d '\r' | sed -n '1p')" = "$name"
test "$(device shell getprop ro.kernel.qemu | tr -d '\r')" = 1
test "$(device shell getprop ro.build.version.sdk | tr -d '\r')" = 35
echo "Booted disposable Android 15 emulator."
device shell input keyevent 82
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
    device shell settings put global "$setting" 0
done
# sys.boot_completed can precede the launcher by several seconds on a busy AVD.
# Only handle a stuck Pixel Launcher before instrumentation. Never dismiss app dialogs.
for attempt in {1..8}; do
    # On a cold boot uiautomator can exit zero even when it produced no file.
    if device shell uiautomator dump /data/local/tmp/worklog-home.xml 2>/dev/null | grep -F 'dumped to' >/dev/null &&
       home="$(device shell cat /data/local/tmp/worklog-home.xml 2>/dev/null)"; then
        if [[ "$home" == *"Pixel Launcher isn"* && "$home" == *"responding"* && "$home" == *'package="android"'* ]]; then
            device shell am force-stop com.google.android.apps.nexuslauncher
            device shell input keyevent KEYCODE_HOME
        elif [[ "$home" == *'package="com.google.android.apps.nexuslauncher"'* ]]; then
            break
        fi
    fi
    sleep 2
done

# Only the old APK is installed by adb. The app must fetch and install its own update.
test "$(device emu avd name | tr -d '\r' | sed -n '1p')" = "$name"
device install "$apks/1.0.1/WorkLog.apk"
sleep 5
export QA_AVD="$name"
python3 -u scripts/qa-inapp.py "$out" "$apks"
