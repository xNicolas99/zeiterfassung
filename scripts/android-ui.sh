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
test -s "$apks/app-debug.apk"
test -s "$apks/app-debug-androidTest.apk"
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
device install -t "$apks/app-debug.apk"
device install -t "$apks/app-debug-androidTest.apk"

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

# am instrument may exit zero on assertion failures. Check the runner's final result
# and reject skipped/ignored tests, including the opt-in WorkLog UI journeys.
status=0
timeout 10m "$adb" -s "$serial" shell am instrument -w -r -e worklogUi yes \
    "$app.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r' | tee "$out/tests.txt" || status=$?
# Missing test discovery must not produce a green run with only a partial suite.
for test_name in weekAndModelAreReachableWithoutPermissions liveStartBreakResumeFinishAndReopen \
    workStartDialogCanBeCancelledWithoutWriting diagnosticsRequireOptInAndCanBeErased \
    optionsShowInstalledVersionAndManualCheck testAppShowsNewStableVersionWithoutOfferingInstallation \
    payoutKeepsDirectionAcrossRecreation weekDraftSurvivesDateChangeAndRecreation annualReportAndBackKeepSelection \
    vacationOpensMatchingYearAndReport draftSurvivesRecreationAndDiscardNeedsConfirmation \
    limitDraftSurvivesRecreation vacationDraftsSurviveRecreation manualTimesSurviveRecreation \
    savedLimitsStayVisibleAfterRestoration clockCorrectionStaysOpenAfterRestoration \
    vacationEditStaysOpenAfterRestoration vacationPlanAndEntitlementSurviveRestoration dayTypeDraftSurvivesRestoration \
    manualEntrySurvivesRestoration weekModelSurvivesRestoration profileSurvivesRestoration \
    accountFormsSurviveRestoration newTaskAndSelectedDaySurviveRestoration taskEditSurvivesRestoration \
    projectFormSurvivesRestoration noteCorrectionSurvivesRestoration workplaceAndTraceFormsSurviveRestoration \
    arrivalTimeSurvivesRestoration importSelectionSurvivesRestoration exportFormSurvivesRestoration \
    backupFormsSurviveRestorationWithoutSecrets newWorkStartSurvivesRestoration workStartCorrectionSurvivesRestoration \
    pagesWaitForTheJournal todayShowsTheBalanceUntilYesterday statisticsShowTheBalanceUntilYesterday \
    accountStartingTodayHasNoBalanceUntilYesterday locationIsOnlyWatchedWhilePlacesAreRegistered \
    switchingTheDeviceLocationRenewsTheRegistration documentIsOnlyCancelledAfterConfirmation \
    notificationTargetIsNotReopenedAfterRecreation repeatedNotificationOpensItsTargetAgain \
    todayTitleChangesWhileOpen todayTitleIsCurrentAfterReturning systemBarIconsFollowTheAppTheme \
    pickersAreDarkInTheDarkTheme pickersAreLightInTheLightTheme accountBookingIsOnlyCancelledAfterConfirmation \
    cancellingPermissionKeepsCoordinatesAndShowsNextStepAboveAddress setupLinksEachNotificationChannelSeparately \
    mapCenterSupportsKeyboardAndAccessibilityWithoutOpeningOnlineMap \
    annualStatisticsKeepLabelAndHoursIntactAt320DpAndLargeText normalWidthKeepsHoursBesideLabel \
    longValuesWrapWithoutTruncatingEitherDuration veryLargeTextKeepsLabelReadable \
    annualBarsKeepMonthNamesIntactAt320DpAndDoubleTextSize \
    onlyUninterruptedOpenVisitsSuppressInitialDwellAndBothRetainFutureTransitions \
    upgradeFromIdsOnlyPreservesDwellUntilAnOpenVisitIsKnown \
    emojiBoundariesSurviveRoomAndVerifiedBackup cancellingAfterRoomCommitStillRestoresPreferencesAndReschedules \
    alreadyCancelledConfirmationPublishesNothing oldPendingUpdateCannotResetAnUnresolvedClockJump \
    manualStartCorrectionAndUpdateRemainOneAuditableShift recoverOnEmptyDatabaseAndRejectDivergence; do
    if ! grep -Fxq "INSTRUMENTATION_STATUS: test=$test_name" "$out/tests.txt"; then
        echo "Missing required Android test: $test_name" >&2
        status=1
    fi
done
for file in ui-updates.png ui-update-available.png ui-annual.png ui-annual-bars.png; do
    if device exec-out run-as "$app" cat "cache/$file" > "$tmp/$file" &&
       [[ "$(head -c 8 "$tmp/$file" | od -An -tx1 | tr -d ' \n')" == 89504e470d0a1a0a ]]; then
        mv "$tmp/$file" "$out/"
    else
        echo "Screenshot missing: $file" >&2
        status=1
    fi
done
if (( status != 0 )) || grep -qE '^INSTRUMENTATION_STATUS_CODE: -' "$out/tests.txt" ||
   ! grep -qE '^OK \([1-9][0-9]* tests?\)$' "$out/tests.txt" ||
   ! grep -q '^INSTRUMENTATION_CODE: -1$' "$out/tests.txt"; then
    echo 'Incomplete or failed Android tests.' >&2
    # A system dialog in front, such as an unresponsive launcher, explains missing window focus.
    device shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' >&2 || true
    device logcat -d -b events | grep -F am_anr >&2 || true
    device exec-out screencap -p > "$out/failure.png" || true
    exit 1
fi
if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
    echo "Android 15 · $(grep -E '^OK \(' "$out/tests.txt") · Screenshots in WorkLog-UI" >> "$GITHUB_STEP_SUMMARY"
fi
