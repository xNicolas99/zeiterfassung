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
echo "64816822a5865ce5094a7a4ac6530a749f12c1769358385f94a646ead9c106b1  $apks/WorkLog.apk" | sha256sum --check
mkdir "$out"
tmp="$(mktemp -d "${RUNNER_TEMP:-/tmp}/worklog-XXXXXXXX")"
export ANDROID_AVD_HOME="$tmp/avds"
name="${tmp##*/}"
serial=emulator-5580
app=io.github.xnicolas99.zeiterfassung.debug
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
"$emulator" -avd "$name" -port 5580 -accel on -gpu swiftshader -cores 2 -memory 3072 \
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

# For quota-limited CI, start the untouched old APK with only a cache of the
# already published release metadata. No backup password or APK is preloaded.
left="$(curl --max-time 12 -fsS -H 'User-Agent: WorkLog-Android' https://api.github.com/rate_limit | jq -er '.resources.core.remaining' || echo 0)"
export FEED_MODE=live
if [[ "$left" =~ ^[0-9]+$ ]] && (( left < 3 )); then
    export FEED_MODE=cached
fi
device install "$apks/WorkLog.apk"
if [[ "$FEED_MODE" == cached ]]; then
    python3 - "$apks" "$tmp/worklog.xml" <<'PYXML'
import json,sys,xml.etree.ElementTree as ET
from pathlib import Path
folder=Path(sys.argv[1])
root=ET.Element("map")
for attr,name in [('updateRelease','release.json'),('updateManifest','update.json')]:
    raw=json.loads((folder/name).read_text())
    ET.SubElement(root,"string",name=attr).text=json.dumps(raw,separators=(',',':'),ensure_ascii=False)
ET.ElementTree(root).write(sys.argv[2],encoding='utf-8',xml_declaration=True)
PYXML
    pkg=io.github.xnicolas99.zeiterfassung
    folder=/data/user/0/$pkg
    test "$(device shell getprop ro.debuggable | tr -d '\r')" = 1
    device root
    device wait-for-device
    test "$(device shell id -u | tr -d '\r')" = 0
    test "$(device emu avd name | tr -d '\r' | sed -n '1p')" = "$name"
    owner="$(device shell stat -c %u "$folder" | tr -d '\r')"
    [[ "$owner" =~ ^[0-9]+$ ]] && (( owner >= 10000 )) || exit 1
    target="$folder/shared_prefs/worklog.xml"
    device shell test ! -e "$target"
    device shell mkdir -p "$folder/shared_prefs"
    device push "$tmp/worklog.xml" "$target"
    device shell chown "$owner:$owner" "$folder/shared_prefs" "$target"
    device shell chmod 700 "$folder/shared_prefs"
    device shell chmod 600 "$target"
    device shell restorecon -R "$folder/shared_prefs"
    device unroot
    device wait-for-device
    test "$(device shell id -u | tr -d '\r')" != 0
fi
echo "WorkLog release metadata mode: $FEED_MODE"
sleep 5
python3 -u scripts/inapp.py "$out"
