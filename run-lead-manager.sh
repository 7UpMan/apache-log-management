#!/usr/bin/env bash
# Run ProcessClicks — the LinkedIn click tracker / EspoCRM synchroniser.
# Usage: ./run-lead-manager.sh [ProcessClicks options...]
#
# CLI options:
#   --start <date>   Start date  (yyyy-MM-dd [HH:mm:ss[.SSS]])
#   --end   <date>   End date    (yyyy-MM-dd [HH:mm:ss[.SSS]])
#   --info           Show INFO and above on console
#   --debug          Show DEBUG and above on console
#   -? / --help      Display help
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
exec java -cp "$JAR" com.s4apps.leadmanager.ProcessClicks "$@"
