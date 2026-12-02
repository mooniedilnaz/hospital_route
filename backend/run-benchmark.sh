#!/usr/bin/env bash
# Runs all experiments and writes results/benchmark.{json,md} and results/p2p_queries.csv
set -euo pipefail
cd "$(dirname "$0")"
./build.sh
exec java -Xmx2g ${BENCH_OPTS:-} -cp out -Ddata.dir=../data -Dresults.dir=../results hospitalroute.bench.Benchmark "$@"
