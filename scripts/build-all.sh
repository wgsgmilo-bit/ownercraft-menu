#!/usr/bin/env bash
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
bash "$HERE/build-plugin.sh"
bash "$HERE/build-bedrock.sh"
bash "$HERE/build-android.sh"
