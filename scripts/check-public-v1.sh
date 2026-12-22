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
test -s "$apks/rc1.apk"
test -s "$apks/stable.apk"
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
(
  cd "$apks"
  echo '9f9cf8a3a635befe37cece2639819cc2d766b495b3469dd6b4a0c4772c551d2a  rc1.apk' | sha256sum --check
  echo '64816822a5865ce5094a7a4ac6530a749f12c1769358385f94a646ead9c106b1  stable.apk' | sha256sum --check
)
device install "$apks/rc1.apk"
device install "$apks/stable.apk"
for attempt in {1..20}; do
    if device shell dumpsys connectivity | grep 'Capabilities:.*INTERNET.*VALIDATED' >/dev/null; then
        echo 'Android reports validated Internet access.'
        break
    fi
    sleep 2
done
curl -fsSL --max-time 45 --retry 2 -A WorkLog-Android https://api.github.com/repos/xNicolas99/zeiterfassung/releases/latest | jq -e '.tag_name=="v1.0.0"'
curl -fsSL --max-time 45 --retry 2 -A WorkLog-Android https://github.com/xNicolas99/zeiterfassung/releases/download/v1.0.0/update.json | jq -e '.versionCode==4'
python3 scripts/check-public-v1.py "$out"
