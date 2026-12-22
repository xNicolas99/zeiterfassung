"""Offline tests. Never talk to GitHub or read a real signing key."""
import base64
import importlib.util
import json
from pathlib import Path
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("setup", Path(__file__).parents[1] / "setup-signing.py")
setup = importlib.util.module_from_spec(spec)
spec.loader.exec_module(setup)


class SetupTest(unittest.TestCase):
    def setUp(self):
        self.fork_policy = "all_external_contributors"
        self.rules = []
        self.environment = False
        self.policies = []
        self.secrets = set()
        self.enabled = False
        self.events = []
        self.workflow = (Path(__file__).parents[2] / ".github/workflows/release.yml").read_bytes()
        for mock in (patch("builtins.print"), patch.object(setup, "gh", self.cli),
                     patch.object(setup, "check_store", return_value=b"fixture"),
                     patch.object(setup.getpass, "getpass", return_value="sample"),
                     patch.object(setup.sys.stdin, "isatty", return_value=True)):
            mock.start()
            self.addCleanup(mock.stop)

    def cli(self, *args, data=b""):
        if args[:2] == ("secret", "set"):
            self.assertEqual(args[3:], ("--env", "worklog-production", "--repo", setup.REPO))
            self.assertEqual(data, b"fixture" if args[2].endswith("_B64") else b"sample")
            self.secrets.add(args[2])
            self.events.append(args[2])
            return b""
        if args[:2] == ("variable", "set"):
            self.assertEqual(self.secrets, setup.SECRETS)
            self.assertEqual(args[2:], (setup.SWITCH, "--repo", setup.REPO, "--body", "true"))
            self.enabled = True
            self.events.append(args[2])
            return b""
        self.assertEqual(args[0], "api")
        path = args[1].split("?")[0]
        if data:
            self.events.append(path)
            body = json.loads(data)
            if path == setup.FORK_APPROVAL:
                self.assertEqual(args[2:4], ("--method", "PUT"))
                self.assertEqual(body, {"approval_policy": "all_external_contributors"})
                self.fork_policy = body["approval_policy"]
                return b""
            if path == setup.API + "/rulesets":
                self.rules.append(dict(**body, id=1))
                return json.dumps(self.rules[0])
            if path == setup.ENV:
                self.assertEqual(body["deployment_branch_policy"], setup.POLICY)
                self.environment = True
                return b""
            if path == setup.ENV + "/deployment-branch-policies":
                self.policies.append(body)
                return b""
            self.fail(path)
        switches = [{"name": setup.SWITCH, "value": "true"}] if self.enabled else []
        envs = [{"name": "worklog-production"}] if self.environment else []

        def page(key, items):
            return {key: items, "total_count": len(items)}

        return json.dumps({
            "user": {"id": setup.OWNER_ID},
            setup.FORK_APPROVAL: {"approval_policy": self.fork_policy},
            setup.API: {"owner": {"id": setup.OWNER_ID}, "id": 1506614868, "permissions": {"admin": True}},
            setup.API + "/actions/variables": page("variables", switches),
            setup.API + "/contents/.github/workflows/release.yml": {"content": base64.b64encode(self.workflow).decode()},
            setup.API + "/rulesets": self.rules,
            setup.API + "/rulesets/1": self.rules[0] if self.rules else {},
            setup.API + "/environments": page("environments", envs),
            setup.ENV: {"deployment_branch_policy": setup.POLICY, "protection_rules": []},
            setup.ENV + "/deployment-branch-policies": page("branch_policies", self.policies),
            setup.ENV + "/secrets": page("secrets", [{"name": name} for name in self.secrets]),
        }[path])

    def test_enable_last_and_rerun_is_read_only(self):
        setup.configure(None)
        self.assertEqual(self.policies, [{"name": "v*.*.*", "type": "tag"}])
        self.assertEqual(self.events[-1], setup.SWITCH)
        self.events.clear()
        setup.configure(None)
        self.assertFalse(self.events)

    def test_branch_policy_blocks_both_secrets(self):
        self.environment = True
        self.policies.append({"type": "branch", "name": "main"})
        with self.assertRaises(RuntimeError):
            setup.configure(None)
        self.assertFalse(self.enabled or self.secrets)

    def test_different_workflow_aborts_before_modifications(self):
        self.workflow = b"unreviewed"
        with self.assertRaises(RuntimeError):
            setup.configure(None)
        self.assertFalse(self.events)

    def test_preexisting_secret_requires_explicit_recovery(self):
        self.secrets.add("ANDROID_KEYSTORE_B64")
        with self.assertRaises(RuntimeError):
            setup.configure(None)
        self.assertFalse(self.enabled)
        self.assertFalse(set(self.events) & setup.SECRETS)
        setup.configure(None, resume=True)
        self.assertTrue(self.enabled)

    def test_mismatched_certificate_is_rejected_before_network_writes(self):
        with patch.object(setup, "check_store", side_effect=RuntimeError):
            with self.assertRaises(RuntimeError):
                setup.configure(None)
        self.assertFalse(self.events)

    def test_denied_access_stops_before_prompting_for_password(self):
        with patch.object(setup, "enabled", side_effect=RuntimeError("HTTP 403")):
            with self.assertRaisesRegex(RuntimeError, "403"):
                setup.configure(None)
        setup.getpass.getpass.assert_not_called()
        self.assertFalse(self.events)

    def test_disabled_ruleset_is_not_replaced_or_accepted(self):
        self.rules = [dict(setup.RULESET, id=1, enforcement="disabled")]
        with self.assertRaisesRegex(RuntimeError, "Regelsatz"):
            setup.configure(None)
        self.assertFalse(self.events)

    def test_policy_change_after_first_secret_stops_before_password(self):
        def change_policy(*args, **kwargs):
            result = self.cli(*args, **kwargs)
            if args[:2] == ("secret", "set"):
                self.policies.append({"type": "branch", "name": "main"})
            return result

        with patch.object(setup, "gh", change_policy):
            with self.assertRaisesRegex(RuntimeError, "Tag-Regel"):
                setup.configure(None)
        self.assertEqual(self.secrets, {"ANDROID_KEYSTORE_B64"})
        self.assertFalse(self.enabled)

    def test_external_fork_approval_is_enabled_before_uploading_secrets(self):
        self.fork_policy = "first_time_contributors"
        setup.configure(None)
        self.assertEqual(self.fork_policy, "all_external_contributors")
        self.assertLess(self.events.index(setup.FORK_APPROVAL), self.events.index("ANDROID_KEYSTORE_B64"))
        self.events.clear()
        self.fork_policy = "first_time_contributors"
        with self.assertRaisesRegex(RuntimeError, "Freigabepflicht"):
            setup.configure(None)
        self.assertFalse(self.events)
