#!/bin/sh
# End-to-end demo: sample pricing, adversarial rejection demo, small benchmark.
# Extra arguments, if given, are passed straight to the CLI instead (e.g. "bench --instruments 20000").
set -u
JAR="${JAR:-/app/bondprecision.jar}"
if [ "$#" -gt 0 ]; then
  exec java -jar "$JAR" "$@"
fi
echo "== 1/3 Sample pricing (data/bonds.csv x data/quotes.csv) =="
java -jar "$JAR" price --out out || exit $?
echo
echo "== 2/3 Adversarial inputs (every row must be REJECTED with a typed code; exit 3 expected) =="
java -jar "$JAR" price --quotes data/adversarial/quotes.csv --out out/adversarial
rc=$?
if [ "$rc" -ne 3 ]; then echo "unexpected exit code $rc"; exit 1; fi
echo
echo "== 3/3 Benchmark (seeded synthetic workload) =="
java -jar "$JAR" bench --instruments "${BENCH_INSTRUMENTS:-2000}" --seed 42 --rounds 3
