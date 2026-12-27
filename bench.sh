#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-/home/sumukha/.sarvam/toolchain/jdk-17.0.21.1+2}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-/home/sumukha/.sarvam/gradle-home}"

# Step 1: TDD gate. Exit 1 immediately if any test fails.
./gradlew :tests:test --console=plain

# Step 2: Research gate. Prints METRIC: <number> as the final line.
python3 harness/bench.py "$@"
