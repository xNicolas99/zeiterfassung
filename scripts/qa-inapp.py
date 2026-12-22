#!/usr/bin/env python3
"""Run only from qa-avd.sh on its new disposable Android 15 emulator."""
import json
import os
import re
import secrets
import subprocess
import sys
import time
from datetime import datetime
from pathlib import Path
from xml.etree import ElementTree as ET

SERIAL = "emulator-5580"
APP = "io.github.xnicolas99.zeiterfassung"
SETTINGS = "com.android.settings"
INSTALLERS = {"com.android.packageinstaller", "com.google.android.packageinstaller",
              "com.android.permissioncontroller", "com.google.android.permissioncontroller"}
CHECK = "Auf Updates prüfen"
READY = "Installation vorbereiten"
AVAILABLE = "Verfügbar · 1.0.2"
DOWNLOAD = "Update herunterladen"
WIFI = "Nur über WLAN herunterladen"
BACKUP = "Sicherung & Wiederherstellung"
PAUSE = "Pause beginnen"
origin = time.monotonic()
phase = "preflight"
safe_capture = False
seq = 0


class Stop(Exception):
    """Only fixed, non-sensitive failure labels are allowed."""


def event(name, **details):
    row = json.dumps(dict(event=name, phase=phase, elapsed_s=round(time.monotonic()-origin, 1),
                          **details), ensure_ascii=False)
    print(row, flush=True)
    with (out / "events.jsonl").open("a", encoding="utf-8") as log:
        print(row, file=log)


def stage(name):
    global phase
    phase = name
    event("start")


def adb(*args, data=None, binary=False):
    # Never echo a command, exception, raw hierarchy, keyboard state or device output.
    try:
        proc = subprocess.run(["adb", "-s", SERIAL, *map(str, args)], input=data,
                              capture_output=True, timeout=40)
    except (OSError, subprocess.SubprocessError):
        raise Stop("adb_unavailable_or_timeout") from None
    if proc.returncode:
        raise Stop("adb_command_failed")
    return proc.stdout if binary else proc.stdout.decode("utf-8", "replace").strip()


def sh(*args):
    return adb("shell", *args)


def version():
    raw = sh("dumpsys package " + APP + " | grep -E 'version(Name|Code)='")
    code = re.search(r"\bversionCode=(\d+)\b", raw)
    name = re.search(r"\bversionName=([^\s]+)", raw)
    return (name[1], int(code[1])) if code and name else ("", 0)


def bounds(n):
    return tuple(map(int, re.findall(r"-?\d+", n.get("bounds", ""))))


def visible(n):
    b = bounds(n)
    return len(b) == 4 and b[2] - b[0] > 4 and b[3] - b[1] > 6


def tree():
    # Keep snapshots transient and remove each even if parsing fails.
    path = "/data/local/tmp/worklog-" + secrets.token_hex(8) + ".xml"
    command = (f"uiautomator dump {path} >/dev/null 2>&1 && cat {path}; "
               f"rm -f {path}")
    for _ in range(4):
        try:
            root = ET.fromstring(adb("exec-out", command))
            nodes = [n for n in root.iter("node") if visible(n)]
            if any(n.get("package")=="android" and "Pixel Launcher isn" in n.get("text","") for n in nodes):
                close = match(nodes, "Close app", {"android"})
                if close is not None:
                    tap(close)
                    continue
            if nodes:
                return nodes
        except (ET.ParseError, Stop):
            pass
        time.sleep(0.7)
    raise Stop("ui_hierarchy_unavailable")


def text(n):
    return " ".join((n.get("text") or n.get("content-desc") or "").split())


def screen(nodes, packages=(APP,)):
    return [n for n in nodes if n.get("package") in packages]


def match(nodes, label, packages=(APP,)):
    return next((n for n in screen(nodes, packages) if text(n) == label), None)


def has(nodes, label):
    return match(nodes, label) is not None


def until(read, timeout, failure):
    end = time.monotonic() + timeout
    while True:
        result = read()
        if result is not None and result is not False:
            return result
        if time.monotonic() >= end:
            raise Stop(failure)
        time.sleep(0.8)


def tap(n):
    if n.get("enabled") == "false" or not visible(n):
        raise Stop("action_disabled")
    l, t, r, b = bounds(n)
    sh("input", "tap", (l+r)//2, (t+b)//2)
    time.sleep(0.8)


def swipe(down=True):
    y1, y2 = (.73, .36) if down else (.34, .71)
    sh("input", "swipe", width//2, int(height*y1), width//2, int(height*y2), 500)
    time.sleep(0.6)


def back():
    sh("input", "keyevent", "KEYCODE_BACK")
    time.sleep(0.9)


def shot(label):
    global seq
    if not safe_capture:
        raise Stop("capture_forbidden")
    nodes = tree()
    if not screen(nodes, INSTALLERS | {APP, SETTINGS}) or any(
            n.get("password") == "true" or n.get("class", "").endswith("EditText") for n in nodes):
        raise Stop("unexpected_or_sensitive_screen")
    png = adb("exec-out", "screencap", "-p", binary=True)
    if not png.startswith(b"\x89PNG\r\n\x1a\n"):
        raise Stop("capture_error")
    seq += 1
    name = f"{seq:02d}-{label}.png"
    (out / name).write_bytes(png)
    event("screenshot", file=name)


def locate(label, scroll=0, down=True):
    # WorkLog is a single scrolling Compose column. Never scroll outside it.
    nodes = tree()
    for attempt in range(scroll + 1):
        found = match(nodes, label)
        if found is not None:
            return found
        if attempt == scroll or not screen(nodes):
            break
        swipe(down)
        nodes = tree()
    return None


def press(label, scroll=0, down=True):
    found = locate(label, scroll, down)
    if found is None:
        # Only pass hardcoded UI labels here.
        event("missing_control", label=label)
        raise Stop("app_control_not_found")
    tap(found)
    event("tap", label=label)


def launch():
    sh("am", "start", "-W", "-n", APP + "/.MainActivity")
    until(lambda: has(tree(), "Optionen"), 50, "app_not_ready")


def options(label):
    press("Optionen")
    press(label, 8)


def installed_hash(version_name):
    # Compare Android's installed base.apk with the independently verified release.
    paths = sh("pm", "path", APP).splitlines()
    if len(paths) != 1 or not re.fullmatch(r"package:/data/app/[a-zA-Z0-9._~=/+-]+/base[.]apk", paths[0]):
        raise Stop("unexpected_installed_apk_path")
    actual = sh("sha256sum", paths[0].removeprefix("package:")).split()[0]
    metadata = json.loads((Path(sys.argv[2]) / version_name / "update.json").read_text())
    if actual != metadata["sha256"]:
        raise Stop("installed_package_digest_mismatch")
    event("verified_installed_bytes", version=version_name, sha256=actual)


def preflight():
    global width, height
    name = os.environ.get("QA_AVD", "")
    if (not re.fullmatch(r"worklog-[A-Za-z0-9]{8}", name)
            or adb("emu", "avd", "name").splitlines()[0] != name):
        raise Stop("unexpected_emulator")
    if ("1" not in {sh("getprop", "ro.kernel.qemu"), sh("getprop", "ro.boot.qemu")}
            or sh("getprop", "ro.build.version.sdk") != "35"
            or sh("getprop", "sys.boot_completed") != "1"):
        raise Stop("expected_disposable_api35_emulator")
    if version() != ("1.0.1", 5):
        raise Stop("expected_stable_1_0_1_code_5")
    sizes = re.findall(r"(\d+)x(\d+)", sh("wm", "size"))
    if not sizes:
        raise Stop("no_screen_size")
    width, height = map(int, sizes[-1])
    if height <= width:
        raise Stop("expected_portrait")
    installed_hash("1.0.1")
    event("verified_installed_package", version="1.0.1", code=5, api=35)
    launch()


def configure_backup():
    global safe_capture
    stage("backup")
    options(BACKUP)
    # No readout of edit fields, screenshots or raw XML in the artifact directory.
    nodes = tree()
    if not any(text(n).startswith("0 Protokolleinträge") for n in screen(nodes)):
        raise Stop("expected_empty_test_installation")
    password = secrets.token_hex(12)
    for index in (0, 1):
        fields = [n for n in screen(tree()) if n.get("class", "").endswith(".EditText")]
        fields.sort(key=lambda n: bounds(n)[1])
        if len(fields) < 2:
            raise Stop("backup_fields_unavailable")
        tap(fields[index])
        # Do not expose the generated value in host argv, CI logs or error output.
        adb("shell", "-T", 'read -r value && input text "$value"', data=(password + "\n").encode())
        time.sleep(1.0)
        if "mInputShown=true" in sh("dumpsys input_method | grep mInputShown || true"):
            back()
    del password
    press("Für automatische Sicherungen speichern", 5)
    until(lambda: any(text(n).startswith(("Auf diesem Gerät ist ein Passwort", "Passwort auf diesem Gerät geschützt",
                                          "Täglich lokal sichern", "Gespeichertes Passwort entfernen"))
                      for n in screen(tree())), 35, "password_not_saved")
    event("synthetic_backup_password_saved")
    press("Heute")
    until(lambda: has(tree(), "Arbeit beginnen"), 20, "expected_idle_clock")
    safe_capture = True


def check_release():
    stage("public_release")
    options("Updates")
    if not has(tree(), "Installiert · 1.0.1 (5)"):
        raise Stop("old_version_label_missing")
    shot("installed-1.0.1")
    for attempt in range(3):
        press(CHECK)
        deadline = time.monotonic() + 85
        while time.monotonic() < deadline:
            nodes = tree()
            labels = [text(n) for n in screen(nodes)]
            if has(nodes, AVAILABLE):
                event("public_release_available", version="1.0.2")
                shot("public-1.0.2")
                return
            if any(s.startswith("Verfügbar · ") for s in labels):
                raise Stop("unexpected_release")
            if any("Zugriff begrenzt" in s for s in labels):
                raise Stop("github_rate_limited")
            if has(nodes, CHECK) and not any("Bei der Prüfung wird" in s for s in labels):
                break
            time.sleep(1)
        if attempt != 2:
            event("retry_public_release", attempt=attempt+2)
            time.sleep(15 * (attempt+1))
    raise Stop("public_release_unavailable")


def wait_download():
    deadline = time.monotonic() + 300
    progress = -1
    while time.monotonic() < deadline:
        nodes = tree()
        labels = [text(n) for n in screen(nodes)]
        if has(nodes, READY) or has(nodes, "APK geprüft. Bereit zur Installation."):
            event("apk_downloaded_and_verified")
            return "ready"
        if any("WLAN erforderlich" in s for s in labels):
            return "wifi"
        if any("Download verworfen" in s for s in labels):
            raise Stop("app_rejected_download")
        if any("Zugriff begrenzt" in s for s in labels):
            raise Stop("github_rate_limited")
        if any("nicht verfügbar (HTTP" in s or "Dateizugriff fehlgeschlagen" in s for s in labels):
            return "retry"
        for s in labels:
            m = re.fullmatch(r"Download · (\d+) %", s)
            if m and int(m[1]) // 10 > progress:
                progress = int(m[1]) // 10
                event("download_progress", percent=int(m[1]))
        if not any("Download" in s or "Abbrechen" == s or "herunterladen" in s for s in labels):
            # The progress bar and action can move below the fold when the layout changes.
            if screen(nodes):
                swipe()
        time.sleep(1)
    raise Stop("download_timeout")


def set_wifi_only(value):
    def control():
        label = locate(WIFI, 5)
        if label is None:
            return None
        l,t,r,b = bounds(label)
        y = (t+b)//2
        switches = [n for n in screen(tree()) if n.get("checkable") == "true"
                    and bounds(n)[1] <= y <= bounds(n)[3]]
        if len(switches) != 1:
            return None
        return switches[0]
    switch = control()
    if switch is None or switch.get("checked") != str(not value).lower():
        raise Stop("unexpected_wifi_toggle")
    tap(switch)
    until(lambda: (n:=control()) is not None and n.get("checked") == str(value).lower(), 20, "wifi_change_failed")


def download():
    stage("download")
    changed_wifi = False
    for attempt in range(3):
        press(DOWNLOAD, 40)
        result = wait_download()
        if result == "ready":
            break
        if result == "wifi" and not changed_wifi:
            # Some fresh AVDs provide only a simulated mobile route. Change the
            # app's public toggle only on this disposable emulator, then restore it.
            set_wifi_only(False)
            changed_wifi = True
            event("emulated_mobile_route_enabled")
            if locate(DOWNLOAD, 5, False) is None:
                raise Stop("download_control_lost")
        elif result == "retry":
            event("retry_download", attempt=attempt+2)
            time.sleep(8)
        else:
            raise Stop("wifi_unavailable")
    else:
        raise Stop("download_failed")
    if locate(READY, 4) is None:
        raise Stop("install_action_missing_after_download")
    shot("verified-apk")
    if changed_wifi:
        set_wifi_only(True)
        event("wifi_preference_restored")


def start_shift():
    stage("start_shift")
    press("Heute")
    press("Arbeit beginnen", 4)
    until(lambda: has(tree(), PAUSE), 30, "shift_not_running")
    event("shift_running_on_1_0_1")
    shot("shift-before")
    options("Updates")
    if not has(tree(), AVAILABLE):
        raise Stop("unexpected_target_before_install")
    press(READY, 40)


def source_switch():
    nodes = screen(tree(), {SETTINGS})
    def labels(n):
        return " ".join((n.get("text", "")+" "+n.get("content-desc", "")).lower().split())
    if not any(re.search(r"\bworklog\b", labels(n)) for n in nodes):
        return None
    if not any("install unknown apps" in labels(n) for n in nodes):
        return None
    captions=[n for n in nodes if "allow from this source" in labels(n)]
    if not captions:
        return None
    caption=min(captions,key=lambda n:bounds(n)[3]-bounds(n)[1])
    center=(bounds(caption)[1]+bounds(caption)[3])//2
    toggles=[n for n in nodes if bounds(n)[1] <= center <= bounds(n)[3] and
        (n.get("checkable")=="true" or n.get("class","").endswith("Switch") or
         "switch" in n.get("resource-id", ""))]
    return min(toggles,key=lambda n:bounds(n)[2]-bounds(n)[0]) if toggles else caption


def allowed():
    return "REQUEST_INSTALL_PACKAGES: allow" in sh("cmd appops get "+APP+" REQUEST_INSTALL_PACKAGES")


def allow_source():
    stage("android_source_permission")
    switch = until(source_switch, 30, "worklog_source_settings_missing")
    if switch.get("checked") == "true" or allowed():
        raise Stop("source_was_already_allowed")
    shot("android-source-before")
    tap(switch)
    def granted():
        if allowed(): return True
        n=source_switch()
        return n is not None and n.get("checked")=="true"
    until(granted, 20, "source_permission_not_confirmed")
    event("allowed_from_worklog_in_android_settings")
    shot("android-source-after")
    back()
    until(lambda: bool(screen(tree())), 40, "worklog_did_not_return")
    press(READY, 40)


def installer_button():
    nodes = tree()
    for package in INSTALLERS:
        system = screen(nodes, {package})
        words = [text(n).lower() for n in system]
        if not any(re.search(r"\bworklog\b",w) for w in words):
            continue
        if not any("update" in s and ("app" in s or "worklog" in s) for s in words):
            continue
        # A safety or Play Protect screen must never be treated as an update dialog.
        if any("blocked" in s or "unsafe" in s or "play protect" in s for s in words):
            raise Stop("android_security_warning")
        for button in system:
            if (text(button).lower() in {"update", "install"} and button.get("enabled") == "true"
                    and (button.get("clickable") == "true" or button.get("class", "").endswith("Button"))):
                return button
    for node in screen(nodes):
        if "Sicherung fehlgeschlagen" in text(node):
            raise Stop("preupdate_backup_failed")
        if "Prüfung oder Installation fehlgeschlagen" in text(node):
            raise Stop("app_install_preparation_failed")
    return None


def confirm_update():
    stage("android_install_confirmation")
    until(installer_button, 130, "worklog_update_confirmation_missing")
    shot("android-update-prompt")
    confirm = until(installer_button, 12, "update_prompt_changed")
    tap(confirm)
    event("confirmed_worklog_update_in_android_installer")
    stage("package_replacement")
    until(lambda: version() == ("1.0.2", 6), 170, "package_not_upgraded")
    installed_hash("1.0.2")
    event("verified_installed_package", version="1.0.2", code=6)
    time.sleep(3)


def verify():
    global safe_capture
    stage("shift_after_update")
    launch()
    press("Heute")
    until(lambda: has(tree(), PAUSE) and has(tree(), "In Arbeit"), 45, "shift_not_resumed")
    shot("shift-continued")
    event("shift_running_on_1_0_2")
    options("Updates")
    until(lambda: has(tree(), "Installiert · 1.0.2 (6)"), 20, "new_version_label_missing")

    def interval():
        for node in screen(tree()):
            value = text(node)
            if value.startswith("Update-Zeitraum unklar") or value.startswith("Update-Pause konnte"):
                raise Stop("update_pause_rejected")
            m = re.fullmatch(r"Update-Pause · (\d\d\.\d\d\.\d{4} \d\d:\d\d:\d\d) – "
                             r"(\d\d\.\d\d\.\d{4} \d\d:\d\d:\d\d)", value)
            if m:
                return [datetime.strptime(part, "%d.%m.%Y %H:%M:%S") for part in m.groups()]
        return None

    started, ended = until(interval, 40, "update_pause_notice_missing")
    seconds = int((ended-started).total_seconds())
    if not 0 < seconds <= 900:
        raise Stop("update_pause_duration_invalid")
    event("verified_update_pause_notice", duration_s=seconds)
    if any("Eine neue Version ist verfügbar." in text(n) or AVAILABLE in text(n)
           for n in screen(tree())):
        raise Stop("stale_update_offer")
    event("verified_no_stale_offer")
    shot("installed-1.0.2-pause")
    press(CHECK,3)
    def current():
        labels = [text(n) for n in screen(tree())]
        if any("Zugriff begrenzt" in line for line in labels):
            raise Stop("github_rate_limited")
        if any("Verfügbar · " in line for line in labels):
            raise Stop("unexpected_release_after_install")
        return any("Keine neuere Version verfügbar." in line for line in labels)
    until(current, 75, "check_after_install_failed")
    event("verified_no_further_update")
    shot("up-to-date")

    stage("timeline")
    press("Zeitachse")
    until(lambda: has(tree(), "Tagesverlauf"), 30, "timeline_missing")
    expected = {"Arbeitsbeginn", "Update-Pause beginnt", "Update-Pause endet"}
    found = set()
    for page in range(6):
        nodes = tree()
        visible_events = {text(n) for n in screen(nodes)} & expected
        if visible_events - found:
            shot(f"timeline-{page+1}")
            found |= visible_events
        if found == expected:
            break
        if has(nodes, "Zeit nachtragen") and has(nodes, "Tätigkeiten"):
            break
        swipe()
    event("timeline_events", shift_start="Arbeitsbeginn" in found,
          update_pause="Update-Pause beginnt" in found, resumed="Update-Pause endet" in found)
    if found != expected:
        raise Stop("missing_timeline_event")
    stage("preserved_journal")
    press("Optionen")
    press("Integrität prüfen", 6)
    until(lambda: locate("Hash-Kette intakt · 3 Einträge", 1), 30, "unexpected_journal_or_integrity")
    event("verified_journal_three_records")
    shot("verified-journal")
    safe_capture = False
    press("Heute")
    options(BACKUP)
    if locate("Lokale Versionen · 1", 9) is None:
        raise Stop("preupdate_local_backup_missing")
    event("verified_local_backup_present")
    press("Heute")
    until(lambda: has(tree(), PAUSE), 30, "shift_not_running_at_end")
    safe_capture = True
    shot("final-running")


def run():
    event("metadata_source",live=True)
    preflight()
    configure_backup()
    check_release()
    download()
    start_shift()
    allow_source()
    confirm_update()
    verify()
    event("PASS", version="1.0.2", code=6, screenshots=seq)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("Run only from scripts/qa-avd.sh")
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    try:
        run()
    except Exception as exc:
        # Never pass through arbitrary exception texts or tracebacks.
        event("FAIL", reason=str(exc) if isinstance(exc, Stop) else type(exc).__name__)
        if safe_capture:
            try:
                shot("failure")
            except Exception:
                pass
        sys.exit(1)
