#!/usr/bin/env bash
# Compiles the backend with plain javac (JDK 17+), no Maven/Gradle needed.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf out
mkdir -p out
javac -d out $(find src -name '*.java')
echo "Compiled to backend/out"
