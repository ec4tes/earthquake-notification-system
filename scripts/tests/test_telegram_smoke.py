"""Offline checks: no real gcloud access or Telegram calls."""

import contextlib
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import unittest
from unittest.mock import MagicMock, patch
import urllib.error


path = Path(__file__).resolve().parents[1] / "test_telegram.py"
spec = importlib.util.spec_from_file_location("telegram_smoke", path)
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


class TelegramSmokeTest(unittest.TestCase):
    def invoke(self, send=True):
        output = io.StringIO()
        with contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
            result = smoke.main(["--project", "demo-project"] + (["--send"] if send else []))
        return result, output.getvalue()

    def test_preview_never_accesses_credentials_or_network(self):
        with patch.object(smoke, "read_secret") as secret, patch.object(smoke, "send_once") as send:
            result, _ = self.invoke(send=False)
            self.assertEqual(0, result)
            secret.assert_not_called()
            send.assert_not_called()

    def test_failed_secret_read_does_not_send_or_expose_output(self):
        failed = subprocess.CompletedProcess([], 1, "sensitive-test-value", "sensitive-test-value")
        with patch.object(smoke.subprocess, "run", return_value=failed), patch.object(smoke, "send_once") as send:
            result, output = self.invoke()
            self.assertEqual(1, result)
            self.assertNotIn("sensitive-test-value", output)
            send.assert_not_called()

    def test_success_posts_one_explicit_test_message_and_redacts_response(self):
        response = MagicMock()
        response.__enter__.return_value.read.return_value = json.dumps({
            "ok": True, "result": {"message_id": 42, "chat": {"id": "private-chat"}}
        }).encode()
        opener = MagicMock()
        opener.open.return_value = response
        with patch.object(smoke, "read_secret", side_effect=["test-token", "private-chat"]), patch.object(
            smoke.urllib.request, "build_opener", return_value=opener
        ):
            result, output = self.invoke()
            self.assertEqual(0, result)
            opener.open.assert_called_once()
            request = opener.open.call_args.args[0]
            body = json.loads(request.data)
            self.assertEqual("POST", request.method)
            self.assertIn("TEST", body["text"])
            self.assertIn("Gerçek deprem bildirimi değildir", body["text"])
            self.assertIn("message_id=42", output)
            self.assertNotIn("test-token", output)
            self.assertNotIn("private-chat", output)

    def test_timeout_does_not_retry_or_expose_url(self):
        opener = MagicMock()
        opener.open.side_effect = urllib.error.URLError("https://api.telegram.org/botPRIVATE/sendMessage")
        with patch.object(smoke, "read_secret", side_effect=["PRIVATE", "private-chat"]), patch.object(
            smoke.urllib.request, "build_opener", return_value=opener
        ):
            result, output = self.invoke()
            self.assertEqual(1, result)
            opener.open.assert_called_once()
            self.assertNotIn("PRIVATE", output)
            self.assertIn("Mesaj ulaşmış olabilir", output)

    def test_http_error_body_and_url_are_not_printed(self):
        opener = MagicMock()
        opener.open.side_effect = urllib.error.HTTPError(
            "https://api.telegram.org/botPRIVATE/sendMessage", 401, "PRIVATE", {}, None
        )
        with patch.object(smoke, "read_secret", side_effect=["PRIVATE", "private-chat"]), patch.object(
            smoke.urllib.request, "build_opener", return_value=opener
        ):
            result, output = self.invoke()
            self.assertEqual(1, result)
            self.assertIn("401", output)
            self.assertNotIn("PRIVATE", output)
            opener.open.assert_called_once()
            self.assertTrue(opener.open.side_effect.closed)

    def test_redirect_is_rejected(self):
        with self.assertRaises(smoke.SafeTestError):
            smoke.NoRedirect().redirect_request(None, None, 302, "", {}, "https://example.invalid")


if __name__ == "__main__":
    unittest.main()
