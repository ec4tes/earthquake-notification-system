import importlib.util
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
        anonymous = patch.object(MODULE, "anonymous_denied")
        anonymous.start()
        self.addCleanup(anonymous.stop)
        self.calls = []
        self.current = "old"
        self.created = "old"
        self.fail_deploy = False

    def fake_gcloud(self, *args):
        self.calls.append(args)
        if args[:3] == ("run", "services", "describe"):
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


if __name__ == "__main__":
    unittest.main()
