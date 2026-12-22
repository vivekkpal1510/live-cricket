#!/bin/sh
# Optional, isolated two-hub demo. Leave the regular database and stack alone.
set -eu
cd "$(dirname "$0")"
export COMPOSE_FILE=compose.yaml:compose.bonus.yaml
export PREVIEW_PORT="${PREVIEW_PORT:-3001}"
export LLM_SAVE_QUOTA=true
exec ./preview.command
