import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch
import contextlib
import io
import json

SPEC = importlib.util.spec_from_file_location("configure_monitoring", Path(__file__).parents[1] / "configure_monitoring.py")
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class MonitoringTest(unittest.TestCase):
    def test_preview_is_read_only_and_contains_project_scoped_error_filter(self):
        with patch.object(MODULE, "cloud") as cloud, patch.object(MODULE, "api") as api, contextlib.redirect_stdout(io.StringIO()) as output:
            MODULE.configure("operator@example.com", "1TRY")
            cloud.assert_not_called()
            api.assert_not_called()
        result = json.loads(output.getvalue())
        self.assertEqual([0.1, 0.5, 1.0], result["thresholds"])
        filter_text = result["policy"]["conditions"][0]["conditionMatchedLog"]["filter"]
        self.assertIn('resource.labels.service_name="earthquake-notification"', filter_text)
        self.assertIn('jsonPayload.outcome="PARTIAL"', filter_text)

    def test_invalid_parameters_never_mutate(self):
        with patch.object(MODULE, "cloud") as cloud:
            with self.assertRaises(ValueError):
                MODULE.configure("operator@example.com", "bad", True)
            cloud.assert_not_called()

    def test_existing_named_resources_are_updated_without_duplicate_creation(self):
        calls = []
        def cloud(*args):
            calls.append(args)
            if args[:3] == ("billing", "projects", "describe"):
                return '{"billingEnabled":true,"billingAccountName":"billingAccounts/test"}'
            if args[:3] == ("billing", "budgets", "list"):
                return '[{"displayName":"earthquake-production-budget","name":"billingAccounts/test/budgets/existing"}]'
            return ""
        def items(kind):
            if kind == "notificationChannels":
                return [{"name":"projects/test/notificationChannels/1", "displayName":"earthquake-production-email", "labels":{"email_address":"operator@example.com"}}]
            return [{"name":"projects/test/alertPolicies/1", "displayName":"earthquake-production-errors"}]
        with patch.object(MODULE, "cloud", side_effect=cloud), patch.object(MODULE, "items", side_effect=items), patch.object(MODULE, "api", return_value={"name":"projects/test/alertPolicies/1"}) as api, contextlib.redirect_stdout(io.StringIO()):
            MODULE.configure("operator@example.com", "1TRY", True)
        self.assertEqual(1, api.call_count)
        self.assertEqual("PATCH", api.call_args.args[2])
        update = next(c for c in calls if c[:3] == ("billing", "budgets", "update"))
        self.assertIn("--clear-threshold-rules", update)
        self.assertIn("--add-threshold-rule=percent=0.10", update)
        self.assertFalse(any(c[:3] == ("billing", "budgets", "create") for c in calls))


if __name__ == "__main__":
    unittest.main()
