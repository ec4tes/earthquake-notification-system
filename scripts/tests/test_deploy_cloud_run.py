import importlib.util
import contextlib
import io
import json
from pathlib import Path
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("deploy_cloud_run", Path(__file__).parents[1] / "deploy_cloud_run.py")
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)
PROJECT = "earthquake-notification-516615"
IMAGE = f"europe-west1-docker.pkg.dev/{PROJECT}/earthquake-notification/earthquake-notification@sha256:" + "a" * 64


class DeploymentTest(unittest.TestCase):
    def setUp(self):
        environment = patch.dict(MODULE.os.environ, {}, clear=True)
        environment.start()
        self.addCleanup(environment.stop)
        anonymous = patch.object(MODULE, "anonymous_denied")
        anonymous.start()
        self.addCleanup(anonymous.stop)
        self.calls = []
        self.current = "old"
        self.created = "old"
        self.fail_deploy = False
        self.fail_promotion = False
        self.fail_rollback = False
        self.fail_recovery_read = False

    def fake_gcloud(self, *args):
        self.calls.append(args)
        if args[:3] == ("run", "services", "describe"):
            if self.fail_recovery_read and self.created == "new":
                raise RuntimeError("sensitive response")
            return json.dumps({"status": {"latestReadyRevisionName": self.created,
                "latestCreatedRevisionName": self.created, "url": "https://service.run.app",
                "traffic": [{"revisionName": self.current, "percent": 100},
                            {"revisionName": self.created, "tag": "candidate", "url": "https://candidate.run.app"}]}})
        if args[:3] == ("run", "services", "get-iam-policy"):
            return '{"bindings":[]}'
        if args[:2] == ("run", "deploy"):
            self.assertIn("--no-traffic", args)
            self.assertIn("--invoker-iam-check", args)
            if self.fail_deploy:
                raise RuntimeError("Build startup failed")
            self.created = "new"
        if args[:3] == ("run", "services", "update-traffic"):
            if "--to-revisions=new=100" in args:
                self.current = "new"
                if self.fail_promotion:
                    raise RuntimeError("response lost after promotion")
            if "--to-revisions=old=100" in args:
                if self.fail_rollback:
                    raise RuntimeError("sensitive rollback error")
                self.current = "old"
        if args[:2] == ("auth", "print-identity-token"):
            return "test-identity-token"
        return ""

    def test_startup_failure_keeps_previous_traffic(self):
        self.fail_deploy = True
        with patch.object(MODULE, "gcloud", side_effect=self.fake_gcloud), patch.object(MODULE, "health") as health:
            with self.assertRaisesRegex(RuntimeError, "PREVIOUS_TRAFFIC_PRESERVED"):
                MODULE.deploy(IMAGE, PROJECT, "europe-west1")
            health.assert_not_called()
        self.assertEqual("old", self.current)

    def test_health_failure_keeps_previous_traffic(self):
        with patch.object(MODULE, "gcloud", side_effect=self.fake_gcloud), patch.object(MODULE, "health", side_effect=RuntimeError("health failed")):
            with self.assertRaisesRegex(RuntimeError, "PREVIOUS_TRAFFIC_PRESERVED"):
                MODULE.deploy(IMAGE, PROJECT, "europe-west1")
        self.assertEqual("old", self.current)
        self.assertFalse(any("--to-revisions=new=100" in call for call in self.calls))

    def test_only_healthy_candidate_is_promoted(self):
        def health(url, token):
            self.assertEqual("old", self.current)
            self.assertEqual("https://candidate.run.app", url)
            self.assertEqual("test-identity-token", token)
        with patch.object(MODULE, "gcloud", side_effect=self.fake_gcloud), patch.object(MODULE, "health", side_effect=health):
            MODULE.deploy(IMAGE, PROJECT, "europe-west1")
        self.assertEqual("new", self.current)

    def test_mutable_tag_is_rejected_before_cloud_access(self):
        with patch.object(MODULE, "gcloud") as cloud:
            with self.assertRaises(ValueError):
                MODULE.deploy(IMAGE.split("@")[0] + ":latest", PROJECT, "europe-west1")
            cloud.assert_not_called()

    def test_ci_uses_supplied_token_without_gcloud_identity_request(self):
        with patch.dict(MODULE.os.environ, {"GITHUB_ACTIONS": "true", "HEALTH_ID_TOKEN": "ci-token"}), \
                patch.object(MODULE, "gcloud", side_effect=self.fake_gcloud), \
                patch.object(MODULE, "health") as health:
            MODULE.deploy(IMAGE, PROJECT, "europe-west1")
            health.assert_called_once_with("https://candidate.run.app", "ci-token")
            self.assertNotIn("HEALTH_ID_TOKEN", MODULE.os.environ)
        self.assertFalse(any(call[:2] == ("auth", "print-identity-token") for call in self.calls))

    def test_ci_missing_token_never_promotes_or_falls_back(self):
        with patch.dict(MODULE.os.environ, {"GITHUB_ACTIONS": "true"}), \
                patch.object(MODULE, "gcloud", side_effect=self.fake_gcloud), \
                patch.object(MODULE, "health") as health:
            with self.assertRaisesRegex(MODULE.DeploymentError, "PREVIOUS_TRAFFIC_PRESERVED; stage=obtain_health_token"):
                MODULE.deploy(IMAGE, PROJECT, "europe-west1")
            health.assert_not_called()
        self.assertEqual("old", self.current)
        self.assertFalse(any(call[:2] == ("auth", "print-identity-token") for call in self.calls))

    def test_failed_promotion_restores_and_verifies_previous_traffic(self):
        self.fail_promotion = True
        with patch.object(MODULE, "gcloud", side_effect=self.fake_gcloud), patch.object(MODULE, "health"):
            with self.assertRaisesRegex(MODULE.DeploymentError, "PREVIOUS_TRAFFIC_PRESERVED; stage=promote_candidate"):
                MODULE.deploy(IMAGE, PROJECT, "europe-west1")
        self.assertEqual("old", self.current)

    def test_failed_rollback_requires_operator_review(self):
        self.fail_promotion = self.fail_rollback = True
        with patch.object(MODULE, "gcloud", side_effect=self.fake_gcloud), patch.object(MODULE, "health"):
            with self.assertRaisesRegex(MODULE.DeploymentError, "TRAFFIC_REQUIRES_OPERATOR_REVIEW.*rollback=command_failed"):
                MODULE.deploy(IMAGE, PROJECT, "europe-west1")
        self.assertEqual("new", self.current)

    def test_unreadable_traffic_is_not_reported_as_preserved(self):
        self.fail_recovery_read = True
        with patch.object(MODULE, "gcloud", side_effect=self.fake_gcloud), patch.object(MODULE, "health"):
            with self.assertRaisesRegex(MODULE.DeploymentError, "TRAFFIC_UNKNOWN_REQUIRES_OPERATOR_REVIEW; stage=inspect_candidate"):
                MODULE.deploy(IMAGE, PROJECT, "europe-west1")

    def test_cli_reports_stage_and_http_status_without_sensitive_error(self):
        error = MODULE.urllib.error.HTTPError("https://secret-url", 403, "Bearer secret-token", {}, None)
        output = io.StringIO()
        with patch.dict(MODULE.os.environ, {"PROJECT_ID": PROJECT}), \
                patch.object(MODULE.sys, "argv", ["deploy_cloud_run.py", IMAGE]), \
                patch.object(MODULE, "gcloud", side_effect=self.fake_gcloud), \
                patch.object(MODULE, "health", side_effect=error), \
                contextlib.redirect_stderr(output), contextlib.redirect_stdout(output):
            self.assertEqual(1, MODULE.main())
        self.assertIn("PREVIOUS_TRAFFIC_PRESERVED; stage=check_candidate_health; cause=http_403", output.getvalue())
        self.assertNotIn("secret", output.getvalue())
        self.assertTrue(error.closed)

    def test_preflight_gcloud_error_does_not_print_command_or_stderr(self):
        error = MODULE.subprocess.CalledProcessError(1, ["gcloud", "secret-token"], stderr="Bearer secret-token")
        output = io.StringIO()
        with patch.dict(MODULE.os.environ, {"PROJECT_ID": PROJECT}), \
                patch.object(MODULE.sys, "argv", ["deploy_cloud_run.py", IMAGE]), \
                patch.object(MODULE, "gcloud", side_effect=error), \
                contextlib.redirect_stderr(output), contextlib.redirect_stdout(output):
            self.assertEqual(1, MODULE.main())
        self.assertIn("read_existing_service", output.getvalue())
        self.assertIn("cause=gcloud_exit_1", output.getvalue())
        self.assertNotIn("secret-token", output.getvalue())


if __name__ == "__main__":
    unittest.main()
