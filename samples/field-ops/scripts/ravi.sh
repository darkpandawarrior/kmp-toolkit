#!/usr/bin/env bash
# Ravi, the second device, on the laptop. See: scripts/ravi.sh help
# Examples: scripts/ravi.sh offline | remove butter 2 | online | sync | status
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BIN="$ROOT/desk/build/install/desk/bin/desk"
if [ ! -x "$BIN" ] || [ -n "$(find "$ROOT/desk" "$ROOT/remote" "$ROOT/core" -name '*.kt' -newer "$BIN" 2>/dev/null | head -1)" ]; then
  echo "Building the desk client (once, or after a source change)..." >&2
  (cd "$ROOT" && ./gradlew --max-workers=2 -q :desk:installDist)
fi
# State lives in the repo folder, so every command sees the same saved queue.
export RAVI_STATE="${RAVI_STATE:-$ROOT/.ravi/state.json}"
exec "$BIN" "$@"
