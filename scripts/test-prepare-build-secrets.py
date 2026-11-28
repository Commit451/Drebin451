#!/usr/bin/env python3
"""Exercise build credential preparation using fake credentials in an isolated checkout."""

import base64
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).with_name("prepare-build-secrets.sh")
RUNTIME_NAMES = {
    name: name
    for name in (
        "B2_KEY_ID",
        "B2_APPLICATION_KEY",
        "STRIPE_SECRET_KEY",
        "STRIPE_WEBHOOK_SECRET",
        "DREBIN451_CRON_SECRET",
    )
}
RUNTIME_NAMES["FIREBASE_SERVICE_ACCOUNT_BASE64"] = "FIREBASE_ADMIN_JSON_BASE64"


def encoded_account(email):
    return base64.b64encode(json.dumps({
        "type": "service_account",
        "project_id": "drebin451",
        "client_email": email,
        "private_key": "unit-test-not-a-private-key",
    }).encode()).decode()


class PrepareBuildSecretsTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="drebin451-build-secrets-test-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.script = self.root / "scripts" / SCRIPT.name
        self.script.parent.mkdir()
        shutil.copyfile(SCRIPT, self.script)
        self.runner_temp = self.root / "runner-temp"
        self.environment_file = self.root / "github-env"
        self.bundle = self.runner_temp / "drebin451-runtime-secrets.json"
        self.env = {
            "PATH": os.environ["PATH"],
            "RUNNER_TEMP": str(self.runner_temp),
            "GITHUB_ENV": str(self.environment_file),
            "GCP_DEPLOY_SERVICE_ACCOUNT_JSON_BASE64": encoded_account(
                "github-actions-deploy@drebin451.iam.gserviceaccount.com"
            ),
            "FIREBASE_ADMIN_JSON_BASE64": encoded_account("firebase-admin@example.test"),
        }
        for name in RUNTIME_NAMES.values():
            self.env.setdefault(name, f"test-only-{name.lower()}-\"\\\n雪")

    def run_script(self, mode="server"):
        return subprocess.run(
            ["bash", str(self.script), mode], env=self.env,
            capture_output=True, text=True, timeout=15,
        )

    def assert_no_secret_output(self, result):
        for name in [*RUNTIME_NAMES.values(), "GCP_DEPLOY_SERVICE_ACCOUNT_JSON_BASE64"]:
            value = self.env.get(name)
            if value and value.strip():
                self.assertNotIn(value, result.stdout + result.stderr)

    def test_server_bundle_round_trips_exactly_six_values(self):
        result = self.run_script()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(
            {destination: self.env[source] for destination, source in RUNTIME_NAMES.items()},
            json.loads(self.bundle.read_text(encoding="utf-8")),
        )
        self.assertEqual(0o600, stat.S_IMODE(self.bundle.stat().st_mode))
        self.assertIn(
            f"SERVER_SECRETS_FILE={self.bundle}\n", self.environment_file.read_text()
        )
        self.assert_no_secret_output(result)

    def test_each_missing_runtime_secret_fails_and_removes_stale_bundle(self):
        for name in RUNTIME_NAMES.values():
            with self.subTest(name=name):
                value = self.env.pop(name)
                self.runner_temp.mkdir(exist_ok=True)
                self.bundle.write_text("stale")
                result = self.run_script()
                self.assertNotEqual(0, result.returncode)
                self.assertIn(name, result.stderr)
                self.assertFalse(self.bundle.exists())
                self.assert_no_secret_output(result)
                self.env[name] = value

    def test_blank_runtime_secret_is_rejected(self):
        self.env["B2_APPLICATION_KEY"] = " \t\n"
        result = self.run_script()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("B2_APPLICATION_KEY", result.stderr)
        self.assertFalse(self.bundle.exists())
        self.assert_no_secret_output(result)

    def test_invalid_admin_base64_is_rejected_without_echoing_input(self):
        self.env["FIREBASE_ADMIN_JSON_BASE64"] = "test-only-invalid-base64!"
        result = self.run_script()
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(self.bundle.exists())
        self.assert_no_secret_output(result)

    def test_wrong_deploy_account_is_rejected(self):
        self.env["GCP_DEPLOY_SERVICE_ACCOUNT_JSON_BASE64"] = encoded_account(
            "wrong-deploy@example.test"
        )
        result = self.run_script()
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(self.bundle.exists())
        self.assert_no_secret_output(result)

    def test_optional_mode_does_not_generate_a_runtime_bundle(self):
        result = self.run_script("optional")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertFalse(self.bundle.exists())
        self.assertNotIn("SERVER_SECRETS_FILE=", self.environment_file.read_text())
        self.assert_no_secret_output(result)

    def test_web_mode_does_not_require_runtime_credentials(self):
        for name in RUNTIME_NAMES.values():
            del self.env[name]
        self.env["FIREBASE_WEB_CONFIG_BASE64"] = base64.b64encode(
            "\n".join(f"{name}=test-only" for name in [
                "applicationId", "apiKey", "projectId", "storageBucket",
                "gcmSenderId", "authDomain", "webClientId",
            ]).encode()
        ).decode()
        result = self.run_script("web")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertFalse(self.bundle.exists())


if __name__ == "__main__":
    unittest.main()
