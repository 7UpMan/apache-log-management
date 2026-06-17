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
  echo "Build with: ./rebuild.sh"
  exit 1
fi

if find "$SCRIPT_DIR/src" "$SCRIPT_DIR/pom.xml" -type f -newer "$JAR" | grep -q .; then
  printf "\033[31mError: JAR is older than source changes. Run ./rebuild.sh first.\033[0m\n" >&2
  exit 1
fi

# Default secrets to the project-relative path so the JAR works regardless of CWD.
S4APPS_SECRETS="${S4APPS_SECRETS:-$SCRIPT_DIR/config/secrets.properties}"
export S4APPS_SECRETS

# --debug and --info control Logback console output level via system properties
# that logback.xml reads as ${CONSOLE_LEVEL} and ${APP_LOG_LEVEL}.
# These must appear before the subcommand name, e.g.: ./run.sh --debug import ...
JAVA_OPTS=""
if [[ "${1:-}" == "--debug" ]]; then
  JAVA_OPTS="-DCONSOLE_LEVEL=DEBUG -DAPP_LOG_LEVEL=DEBUG"
  shift
elif [[ "${1:-}" == "--info" ]]; then
  JAVA_OPTS="-DCONSOLE_LEVEL=INFO -DAPP_LOG_LEVEL=INFO"
  shift
fi

exec java $JAVA_OPTS -jar "$JAR" "$@"
