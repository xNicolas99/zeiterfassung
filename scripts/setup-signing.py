#!/usr/bin/env python3
"""WorkLog-Signierung im geprüften Projektordner mit der GitHub CLI einrichten."""
import argparse
import base64
import getpass
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import warnings

REPO = "xNicolas99/zeiterfassung"
OWNER_ID = 61602869
API = "repos/" + REPO
FORK_APPROVAL = API + "/actions/permissions/fork-pr-contributor-approval"
ENV_NAME = "worklog-production"
ENV = API + "/environments/" + ENV_NAME
CERT = "10b3573fc8693d447990ad21c5febf3d5ae41128f50b822c1b22f63bc60e6c58"
SWITCH = "WORKLOG_AUTO_RELEASE_ENABLED"
SECRETS = {"ANDROID_KEYSTORE_B64", "ANDROID_KEYSTORE_PASSWORD"}
TAGS = "v*.*.*"
POLICY = {"protected_branches": False, "custom_branch_policies": True}
RULESET = {
    "name": "WorkLog release tags",
    "target": "tag",
    "enforcement": "active",
    "conditions": {"ref_name": {"include": ["refs/tags/" + TAGS], "exclude": []}},
    "rules": [{"type": kind} for kind in ("creation", "update", "deletion")],
    # GitHub's built-in repository administrator role.
    "bypass_actors": [{"actor_type": "RepositoryRole", "actor_id": 5, "bypass_mode": "always"}],
}


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def gh(*args, data=b""):
    # Do not let debug output or an interactive prompt expose the command's input.
    env = dict(os.environ, GH_HOST="github.com", GH_PROMPT_DISABLED="1", GH_NO_UPDATE_NOTIFIER="1")
    env.pop("GH_DEBUG", None)
    p = subprocess.run(["gh", *args], input=data, capture_output=True, env=env, timeout=90)
    if p.returncode:
        status = re.search(rb"HTTP [0-9]{3}", p.stderr)
        code = status[0].decode() if status else "Zugriff prüfen"
        raise RuntimeError(f"GitHub hat {' '.join(args[:2])} abgelehnt ({code}).")
    return p.stdout


def api(path, method="GET", body=None):
    if body is None:
        result = gh("api", path)
    else:
        result = gh("api", path, "--method", method, "--input", "-", data=json.dumps(body).encode())
    return json.loads(result) if result else None


def collection(path, field):
    result = api(path + "?per_page=100")
    require(result["total_count"] == len(result[field]), "Unvollständige GitHub-Liste. Abbruch.")
    return result[field]


def check_store(path, password):
    require(password and not any(c in password for c in "\n\r\0"), "Ungültiges Passwortformat.")
    require(0 < path.stat().st_size <= 36 * 1024, "Keystore fehlt oder ist zu groß.")
    raw = path.read_bytes()
    env = {k: v for k, v in os.environ.items() if k not in (
        "GH_TOKEN", "GITHUB_TOKEN", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS")}
    env["WORKLOG_LOCAL_STOREPASS"] = password
    result = subprocess.run([
        "keytool", "-J-Duser.language=en", "-J-Duser.country=US", "-list", "-v",
        "-storetype", "PKCS12", "-alias", "worklog", "-keystore", str(path.resolve()),
        "-storepass:env", "WORKLOG_LOCAL_STOREPASS",
    ], capture_output=True, stdin=subprocess.DEVNULL, env=env, timeout=30)
    require(result.returncode == 0 and b"PrivateKeyEntry" in result.stdout,
            "Passwort, PKCS12-Datei oder privater Alias worklog ungültig.")
    match = re.search(rb"SHA256:\s*([0-9A-Fa-f:]+)", result.stdout)
    require(match and match[1].decode().replace(":", "").lower() == CERT,
            "Das Zertifikat passt nicht zu WorkLog 1.0.0 und 1.0.1.")
    require(path.read_bytes() == raw, "Keystore hat sich während der Prüfung verändert.")
    return base64.b64encode(raw)


def check_workflow():
    name = ".github/workflows/release.yml"
    live = api(f"{API}/contents/{name}?ref=main")
    local = Path(__file__).resolve().parents[1] / name
    require(base64.b64decode(live["content"]).replace(b"\r\n", b"\n") ==
            local.read_bytes().replace(b"\r\n", b"\n"),
            "Der geprüfte Workflow muss mit dem auf main übereinstimmen.")


def protect_fork_workflows(create=False):
    policy = {"approval_policy": "all_external_contributors"}
    if api(FORK_APPROVAL)["approval_policy"] == policy["approval_policy"]:
        return
    require(create, "Für externe Fork-Workflows fehlt die Freigabepflicht.")
    print("Aktiviere die Freigabepflicht für Workflows aller externen Fork-Beiträge.")
    api(FORK_APPROVAL, "PUT", policy)
    require(api(FORK_APPROVAL)["approval_policy"] == policy["approval_policy"],
            "GitHub hat die Freigabepflicht für externe Fork-Workflows nicht bestätigt.")


def protect_tags(create=True):
    existing = api(API + "/rulesets?per_page=100")
    require(len(existing) < 100, "Zu viele Regelsätze für eine eindeutige Prüfung.")
    matches = [r for r in existing if r["name"] == RULESET["name"]]
    require(len(matches) <= 1, "Mehrere passende Regelsätze gefunden.")
    require(matches or create, "Der Regelsatz für Release-Tags fehlt.")
    rule = matches[0] if matches else api(API + "/rulesets", "POST", RULESET)
    actual = api(f"{API}/rulesets/{rule['id']}")
    require(all(actual[k] == RULESET[k] for k in ("target", "enforcement", "conditions", "bypass_actors"))
            and sorted(r["type"] for r in actual["rules"]) == ["creation", "deletion", "update"],
            "Regelsatz für Release-Tags prüfen. Vorhandene Regeln wurden nicht geändert.")


def check_environment(create=False):
    if create and not any(e["name"].lower() == ENV_NAME for e in collection(API + "/environments", "environments")):
        api(ENV, "PUT", {"deployment_branch_policy": POLICY})
    env = api(ENV)
    require(env["deployment_branch_policy"] == POLICY,
            "Die Umgebung worklog-production muss auf ausgewählte Tags beschränkt sein.")
    policies = collection(ENV + "/deployment-branch-policies", "branch_policies")
    if create and not policies:
        api(ENV + "/deployment-branch-policies", "POST", {"name": TAGS, "type": "tag"})
        policies = collection(ENV + "/deployment-branch-policies", "branch_policies")
    require([(r["type"], r["name"]) for r in policies] == [("tag", TAGS)],
            "Es ist nur die Tag-Regel v*.*.* zulässig. Freigabe prüfen.")
    if create and any(p["type"] == "required_reviewers" for p in env["protection_rules"]):
        print("Die bereits vorhandene manuelle Genehmigung je Release bleibt erhalten.")


def enabled():
    return any(v["name"] == SWITCH and v["value"].lower() == "true"
               for v in collection(API + "/actions/variables", "variables"))


def installed():
    return {s["name"] for s in collection(ENV + "/secrets", "secrets")} & SECRETS


def configure(path, resume=False):
    require(api("user")["id"] == OWNER_ID, "Bitte mit dem GitHub-Konto xNicolas99 anmelden.")
    repo = api(API)
    require(repo["id"] == 1506614868 and repo["owner"]["id"] == OWNER_ID and repo["permissions"]["admin"],
            "Eigentümer, Repository oder Adminrechte stimmen nicht.")
    active = enabled()
    check_workflow()
    if active:
        protect_fork_workflows()
        protect_tags(create=False)
        check_environment()
        require(installed() == SECRETS, "Die Freigabe ist aktiv, aber Secrets fehlen. Keine Änderungen.")
        print("Freigabe und Secret-Namen sind vorhanden. Keine Werte überschrieben.")
        return
    require(sys.stdin.isatty(), "Verwende ein privates interaktives Terminal.")
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        password = getpass.getpass("Passwort der bestehenden WorkLog.p12 (verdeckt): ")
    encoded = check_store(path, password)
    print("Zertifikat bestätigt. Richte Schutz für Release-Tags und Umgebung ein.")
    protect_fork_workflows(create=True)
    protect_tags()
    check_environment(create=True)
    require(not installed() or resume, "Schon Secrets vorhanden. Nach Prüfung ggf. mit --resume fortsetzen.")
    check_workflow()
    require(not enabled(), "Freigabe wurde zwischenzeitlich geändert.")
    # gh encrypts each value locally for the public key of the release environment.
    for name, value in (("ANDROID_KEYSTORE_B64", encoded), ("ANDROID_KEYSTORE_PASSWORD", password.encode())):
        check_environment()
        gh("secret", "set", name, "--env", ENV_NAME, "--repo", REPO, data=value)
    require(installed() == SECRETS, "GitHub hat die Signatur-Secrets nicht bestätigt.")
    check_environment()
    protect_fork_workflows()
    protect_tags(create=False)
    check_workflow()
    gh("variable", "set", SWITCH, "--repo", REPO, "--body", "true")
    require(enabled(), "Die Freigabe wurde nicht bestätigt.")
    print("WorkLog-Signierung eingerichtet. Kein Tag und keine Veröffentlichung erstellt.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("keystore", type=Path, help="Pfad zur bestehenden WorkLog.p12")
    parser.add_argument("--resume", action="store_true",
                        help="Bei inaktiver Freigabe beide Secrets nach einem Teilfehler neu schreiben.")
    args = parser.parse_args()
    try:
        configure(args.keystore, args.resume)
    except (OSError, RuntimeError, subprocess.TimeoutExpired, getpass.GetPassWarning,
            KeyError, ValueError, EOFError) as error:
        sys.exit(str(error) if isinstance(error, RuntimeError) else
                 "Einrichtung abgebrochen. Prüfe GitHub CLI, JDK, Keystore und Verbindung.")
