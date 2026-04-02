#!/usr/bin/env bash
# logpipe — Apache log pipeline and EspoCRM sync tool.
#
# Usage: ./run.sh <command> [options]
#
# Commands:
#   import      Parse Apache log files into the database
#   rebuild     Re-evaluate ignore/delete rules against stored data
#   check       Validate database integrity
#   delete-old  Purge records older than N days (default 180)
#   sync-crm    Push LinkedIn click events to EspoCRM
#   help        Show help for a command
#
# Run ./run.sh --help or ./run.sh <command> --help for full usage.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$SCRIPT_DIR/target/logpipe-1.0.0.jar"

if [[ ! -f "$JAR" ]]; then
  echo "Jar not found: $JAR"
  echo "Build with: mvn -q -DskipTests package"
  exit 1
fi

if find "$SCRIPT_DIR/src" "$SCRIPT_DIR/pom.xml" -type f -newer "$JAR" | grep -q .; then
  printf "\033[33mWarning: JAR is older than source changes. Run ./rebuild.sh first.\033[0m\n" >&2
fi

cd "$SCRIPT_DIR"
exec java -jar "$JAR" "$@"
