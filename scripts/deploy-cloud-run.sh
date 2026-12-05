#!/usr/bin/env bash
set -euo pipefail
set +x
exec python3 scripts/deploy_cloud_run.py "$@"
