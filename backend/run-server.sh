#!/usr/bin/env bash
# Starts the REST API on http://localhost:8080
set -euo pipefail
cd "$(dirname "$0")"
./build.sh
exec java -Xmx2g -cp out -Ddata.dir=../data -Dresults.dir=../results hospitalroute.api.Server
