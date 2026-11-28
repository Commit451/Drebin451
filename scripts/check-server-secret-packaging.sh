#!/usr/bin/env bash
set -euo pipefail
umask 077

# CI-only packaging checks. All credentials below are synthetic; no cloud services are contacted.
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
work_dir="$(mktemp -d)"
trap 'rm -rf "$work_dir"' EXIT
export SERVER_SECRETS_FILE="$work_dir/runtime-secrets.json"
gradle_args=(:server:shadowJar --no-build-cache --no-configuration-cache --no-daemon --console=plain)

write_fixture() {
  FIXTURE_VERSION="$1" python3 - <<'PY'
import base64
import json
import os
from pathlib import Path

version = os.environ["FIXTURE_VERSION"]
admin = {"type": "service_account", "project_id": "synthetic-ci", "private_key": "synthetic-ci-key"}
values = {
    "FIREBASE_SERVICE_ACCOUNT_BASE64": base64.b64encode(json.dumps(admin).encode()).decode(),
    "B2_KEY_ID": f"synthetic-b2-id-{version}",
    "B2_APPLICATION_KEY": f"synthetic-b2-key-{version}",
    "STRIPE_SECRET_KEY": f"synthetic-stripe-key-{version}",
    "STRIPE_WEBHOOK_SECRET": f"synthetic-webhook-{version}",
    # Exercise JSON encoding through the actual archive, including quotes, escapes, and UTF-8.
    "DREBIN451_CRON_SECRET": f'synthetic-cron-{version}-"quoted"-\\-\n-é',
}
Path(os.environ["SERVER_SECRETS_FILE"]).write_text(json.dumps(values), encoding="utf-8")
PY
}

check_archive() {
  EXPECT_BUNDLE="$1" python3 - <<'PY'
import json
import os
from pathlib import Path
from zipfile import ZipFile

jars = list(Path("server/build/libs").glob("*-all.jar"))
if len(jars) != 1:
    raise SystemExit("Expected exactly one server fat JAR")
resource = "drebin451-runtime-secrets.json"
with ZipFile(jars[0]) as jar:
    count = jar.namelist().count(resource)
    if os.environ["EXPECT_BUNDLE"] == "true":
        if count != 1:
            raise SystemExit("Embedded build must contain exactly one credential resource")
        expected = json.loads(Path(os.environ["SERVER_SECRETS_FILE"]).read_text(encoding="utf-8"))
        if json.loads(jar.read(resource)) != expected:
            raise SystemExit("Embedded credentials do not match the current build input")
    elif count:
        raise SystemExit("Ordinary build retained bundled credentials from the previous build")
PY
}

write_fixture v1
./gradlew "${gradle_args[@]}" -PembedServerSecrets=true
check_archive true

# The same input path must notice a credential rotation without cleaning build outputs.
write_fixture v2
./gradlew "${gradle_args[@]}" -PembedServerSecrets=true
check_archive true

# Keeping the file and environment variable present must not opt ordinary builds into embedding.
./gradlew "${gradle_args[@]}"
check_archive false

rm "$SERVER_SECRETS_FILE"
if ./gradlew "${gradle_args[@]}" -PembedServerSecrets=true >"$work_dir/missing-input.log" 2>&1; then
  echo "Embedding succeeded without its required credentials file." >&2
  exit 1
fi
FAILURE_LOG="$work_dir/missing-input.log" python3 - <<'PY'
import os
from pathlib import Path

output = Path(os.environ["FAILURE_LOG"]).read_text()
if "serverSecretsFile" not in output and "SERVER_SECRETS_FILE" not in output:
    raise SystemExit("Missing-input build failed for an unexpected reason")
PY

echo "Server credential packaging, rotation, opt-out, and missing-input checks passed."
