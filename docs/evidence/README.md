# Verification evidence

Raw, unedited tool output captured during development on 2026-12-06. Machine: Windows 11, 12 logical
CPUs. JDK: Temurin 21.0.13. Docker: Desktop 29.9.3 (WSL2 backend, 7.6 GiB). Every file is
**observed** output. The only estimate in the project, the fully cold one-command time, is
labelled as an estimate in the top-level README and is not backed by any file here.

| File | What it shows | Conditions |
|---|---|---|
| `mvn-verify.txt` | `mvn -B clean verify`: enforcer rules, all test classes, totals | Local JDK 21 |
| `docker-build-cold.txt` | First build, fully cold: 207 s | **Pre-optimization** Dockerfile (go-offline layer); base images not present; build only |
| `docker-build-nocache-images-present.txt` | Optimized Dockerfile, `--no-cache`: 49 s | Base images local; Maven cache cold |
| `docker-build-run-base-images-cached.txt` | Optimized build + default run: 62 s | Base-image layers still cached in the content store; **not** fully cold |
| `docker-final-verification.txt` | Final `--no-cache` build (50 tests) + default run | Base images local |
| `docker-release-gate.txt` | Documented one-command routine at release: exit 0, 30 s | Build layers cached from the final `--no-cache` verification of identical sources |
| `docker-run.txt` | Default container workflow: 14.7 s | Prebuilt image |
| `docker-warm.txt` | Cached rebuild 1.6 s + run 17.8 s | Prebuilt image |
| `benchmark-20k.txt` | Latency percentiles, 1 vs 12 thread throughput, output SHA-256 | 20,000 seeded instruments, local JDK |
| `thread-scaling-5k.txt` | Throughput at 2/4/8/12 threads, determinism per run | 5,000 seeded instruments, local JDK |
| `stress-200k-container.txt` | 200,000 quotes priced in a `--memory=2g` container | Input from `generate --seed 314`; output written to a bind mount |
| `stress-200k-rejection-audit.txt` | All 200,000 outcomes re-derived independently (`scripts/audit_rejections.py`): 0 inconsistent | Same stress input |
| `independent-audit.txt` | Python re-pricing (`scripts/independent_check.py`): 10/10 sample, 1,993/1,993 generated | See README for scope |

Large generated CSVs (stress inputs and outputs, about 1 GB) are reproducible from the seeds and are
deliberately not committed (`out/` is git-ignored).
