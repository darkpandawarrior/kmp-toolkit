#!/usr/bin/env bash
# Starts the fake store server on this laptop: http://localhost:8080 (emulator: http://10.0.2.2:8080).
# Usage: scripts/server.sh [port]
set -euo pipefail
cd "$(dirname "$0")/.."
BIN=server/build/install/server/bin/server
if [ ! -x "$BIN" ] || [ -n "$(find server remote core -name '*.kt' -newer "$BIN" 2>/dev/null | head -1)" ]; then
  echo "Building the server (once, or after a source change)..." >&2
  ./gradlew --max-workers=2 -q :server:installDist
fi
exec "$BIN" "$@"
