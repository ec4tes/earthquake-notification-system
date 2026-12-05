#!/usr/bin/env bash
# Emulator is loopback-only and uses a demo project. No Google login is used.
set -euo pipefail
mkdir -p target
EMULATOR_JAR="${RUNNER_TEMP:-/tmp}/cloud-firestore-emulator-v1.22.0.jar"
curl --fail --silent --show-error --location \
  https://storage.googleapis.com/firebase-preview-drop/emulator/cloud-firestore-emulator-v1.22.0.jar \
  --output "$EMULATOR_JAR"
printf '9b6498b7f62714d67f48f59b3818883cd682dbcd46b9f59511de81c97bb5166c  %s\n' "$EMULATOR_JAR" | sha256sum --check
java -jar "$EMULATOR_JAR" --host 127.0.0.1 --port 8080 \
  --project_id demo-earthquake-notification --single_project_mode true \
  --single_project_mode_error true >target/firestore-emulator.log 2>&1 &
EMULATOR_PID=$!
trap 'kill "$EMULATOR_PID" 2>/dev/null || true' EXIT
for attempt in $(seq 1 60); do
  kill -0 "$EMULATOR_PID"
  if curl --silent --output /dev/null http://127.0.0.1:8080/; then break; fi
  sleep 1
done
curl --silent --output /dev/null http://127.0.0.1:8080/
export FIRESTORE_EMULATOR_HOST=127.0.0.1:8080
export GOOGLE_CLOUD_PROJECT=demo-earthquake-notification
unset GOOGLE_APPLICATION_CREDENTIALS
chmod +x mvnw
./mvnw --batch-mode --no-transfer-progress verify
python3 -m unittest discover -s scripts/tests -v
# Guard against a green build that silently skipped emulator tests.
python3 - <<'PY'
import xml.etree.ElementTree as ET
from pathlib import Path
for name in ('FirestoreClaimConcurrencyIntegrationTest', 'OrchestrationIntegrationTest'):
    paths = list(Path('target/surefire-reports').glob(f'TEST-*{name}.xml'))
    assert len(paths) == 1, f'Missing report: {name}'
    suite = ET.parse(paths[0]).getroot()
    assert int(suite.get('tests', '0')) >= 2 and int(suite.get('skipped', '0')) == 0, name
PY
