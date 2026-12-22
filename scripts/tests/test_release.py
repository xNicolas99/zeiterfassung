"""Exercise the actual Bash checks in release.yml with synthetic artifacts and a local gh stub."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile
import textwrap
import unittest

WORKFLOWS = Path(__file__).parents[2] / ".github/workflows"
RELEASE = (WORKFLOWS / "release.yml").read_text()


def shell_step(name):
    step = RELEASE.split("name: " + name, 1)[1].split("        run: |\n", 1)[1]
    return textwrap.dedent(re.match(r"(?:          [^\n]*\n)+", step)[0])


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.directory = Path(temp.name)

    def check_step(self, name, **values):
        # No inherited credentials. These steps use Bash, jq and coreutils on Ubuntu.
        mock = """
            gh() {
              case "$*" in
                "api repos/test/fixture/environments/worklog-production")
                    if [[ -z "$ENVIRONMENT" ]]; then echo "HTTP 404" >&2; return 1; fi
                    echo "$ENVIRONMENT" ;;
                "api repos/test/fixture/commits/tags/"*) echo "$TAG_REVISION" ;;
                "api --paginate repos/test/fixture/releases?per_page=100") echo "$HISTORY" ;;
                "api repos/test/fixture/releases/assets/9 "*) echo "$OLD_MANIFEST" ;;
                *) echo 'Unexpected API call' >&2; return 1 ;;
              esac
            }
        """
        result = subprocess.run(
            ["bash", "-c", mock + shell_step(name)], cwd=self.directory,
            env={"PATH": "/usr/bin:/bin", "GH_REPO": "test/fixture", **values},
            capture_output=True, timeout=10,
        )
        return result.returncode == 0

    def test_release_and_preview_use_only_disposable_github_runners(self):
        for workflow in (RELEASE, (WORKFLOWS / "preview.yml").read_text()):
            labels = re.findall(r"^    runs-on: (.+)$", workflow, re.M)
            self.assertTrue(labels)
            self.assertTrue(set(labels) <= {"ubuntu-latest", "ubuntu-24.04"})
            self.assertNotIn("self-hosted", workflow)

    def test_missing_or_unrestricted_environment_cannot_reach_signing(self):
        name = "Check production environment"
        env = {"name": "worklog-production", "deployment_branch_policy": None}
        self.assertFalse(self.check_step(name, ENVIRONMENT=""))
        self.assertFalse(self.check_step(name, ENVIRONMENT=json.dumps(env)))
        env["deployment_branch_policy"] = {"protected_branches": False, "custom_branch_policies": True}
        self.assertTrue(self.check_step(name, ENVIRONMENT=json.dumps(env)))

    def test_publish_requires_signing_job_outputs_even_for_consistent_replacements(self):
        def write_bundle(data, code):
            digest = hashlib.sha256(data).hexdigest()
            manifest = json.dumps({"versionCode": code, "sha256": digest, "sizeBytes": len(data)}).encode()
            (self.directory / "WorkLog.apk").write_bytes(data)
            (self.directory / "WorkLog.apk.sha256").write_text(f"{digest}  WorkLog.apk\n")
            (self.directory / "update.json").write_bytes(manifest)
            return {"APK_SHA256": digest, "MANIFEST_SHA256": hashlib.sha256(manifest).hexdigest()}

        name = "Match every file"
        signed = write_bundle(b"approved", 6)
        self.assertTrue(self.check_step(name, **signed))
        self.assertFalse(self.check_step(name, APK_SHA256="", MANIFEST_SHA256=""))
        (self.directory / "WorkLog.apk.sha256").write_text("wrong checksum")
        self.assertFalse(self.check_step(name, **signed))
        write_bundle(b"approved", 7)
        self.assertFalse(self.check_step(name, **signed))
        write_bundle(b"replaced", 6)
        self.assertFalse(self.check_step(name, **signed))

    def test_both_version_numbers_must_increase_and_tag_must_match(self):
        self.assertIn("      - *check_history", RELEASE)
        history = [{"tag_name": "v1.0.1", "draft": False, "prerelease": False,
                    "assets": [{"name": "update.json", "id": 9}]}]
        values = {
            "HISTORY": json.dumps(history), "REVISION": "abc", "TAG_REVISION": "abc",
            "OLD_MANIFEST": json.dumps({"applicationId": "io.github.xnicolas99.zeiterfassung", "versionCode": 5}),
        }

        def permitted(tag, code):
            (self.directory / "update.json").write_text(json.dumps({"versionCode": code}))
            return self.check_step("Reject moved tags", GITHUB_REF_NAME=tag, **values)

        self.assertTrue(permitted("v1.0.2", 6))
        self.assertTrue(permitted("v1.0.10", 14))
        self.assertFalse(permitted("v0.9.5", 6))
        self.assertFalse(permitted("v1.0.1", 6))
        self.assertFalse(permitted("v1.0.2", 5))
        values["TAG_REVISION"] = "changed"
        self.assertFalse(permitted("v1.0.2", 6))
