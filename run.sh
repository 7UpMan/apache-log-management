#!/usr/bin/env bash
# Run ProcessLog — the Apache log processor.
# Usage: ./run.sh [ProcessLog options...]
#
# To run ProcessClicks (lead-manager), use: ./run-lead-manager.sh
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$SCRIPT_DIR/target/s4apps-1.0.0.jar"

if [[ ! -f "$JAR" ]]; then
  echo "Jar not found: $JAR"
  echo "Build with: mvn -q -DskipTests package"
  exit 1
fi

if find "$SCRIPT_DIR/src" "$SCRIPT_DIR/pom.xml" -type f -newer "$JAR" | grep -q .; then
  printf "\033[33mWarning: JAR is older than source changes. Run ./rebuild.sh first.\033[0m\n" >&2
fi

cd "$SCRIPT_DIR"
exec java -cp "$JAR" com.s4apps.processlog.ProcessLog "$@"
