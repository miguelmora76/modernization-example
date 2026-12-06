#!/usr/bin/env bash
# Verify the current stage on the JDK pinned in .java-version.
# jenv only switches the `java` shim; Maven picks its own JDK from JAVA_HOME, so pin it explicitly,
# otherwise tests silently run on whatever JDK Maven was installed with.
set -euo pipefail
cd "$(dirname "$0")/.."
WANT="$(cut -d. -f1 .java-version)"
JAVA_HOME="$(jenv prefix "$(cat .java-version)")"
export JAVA_HOME
echo "Maven will run on: $("$JAVA_HOME/bin/java" -version 2>&1 | head -1)"
[ "$("$JAVA_HOME/bin/java" -version 2>&1 | sed -nE '1s/.*"([0-9]+).*/\1/p')" = "$WANT" ] || { echo "JDK mismatch"; exit 1; }
mvn -B clean verify
