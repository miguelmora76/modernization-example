#!/usr/bin/env bash
# Verify the current stage: run on the JDK pinned in .java-version (jenv), unit/characterization tests included.
set -euo pipefail
cd "$(dirname "$0")/.."
echo "JDK: $(java -version 2>&1 | head -1)"
mvn -B clean verify
