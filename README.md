# BondPrecision: High-Precision Bond Pricing Engine

**Yubi Engineering Campus Challenge, Problem 1: High-Precision Bond Pricing Engine.**

A deterministic engine that prices fixed-rate and zero-coupon bonds with `BigDecimal` at 40
significant digits. From CSV term sheets and market quotes it produces:
- cash-flow schedules;
- accrued interest, and clean and dirty prices;
- yield (solved from price when the quote is a price);
- duration, convexity and DV01;
- a price-elasticity-of-demand scenario.

```bash
docker build -t bondprecision . && docker run --rm bondprecision      # or: make run
```

| | |
|---|---|
| Conventions | ACT/ACT-ICMA, 30/360 Bond Basis, 30E/360, ACT/360, ACT/365F · Following, Modified Following, Preceding, Unadjusted · end-of-month rule · short first stubs · ICMA compound yield |
| Tests | **50 passing** (unit, closed-form reference, seeded randomized invariants, adversarial, determinism, end-to-end) |
| Independent cross-check | **2,003 results** (10 sample + 1,993 unseen generated) re-priced by a separate Python `decimal` implementation, 0 mismatches |
| Throughput (measured) | 1,060 req/s on 1 thread, 5,084 req/s on 12 threads (20,000 seeded bonds, JDK 21, 12 logical CPUs) |
| Stress (measured) | 200,000 quotes in a container capped at 2 GiB: 199,308 priced and 692 rejected, all 692 independently confirmed policy-consistent |
| Determinism (measured) | Byte-identical output across thread counts, chunk sizes, and Windows host against the Linux container |

Stack: Java 21, Maven (every plugin pinned, checked by the enforcer), `java.time`, big-math 2.3.2,
JUnit 5, Docker (base images pinned by digest). Evidence: [docs/evidence/](docs/evidence/).

---

## Architecture

```
 bonds.csv ─┐                                  ┌─ ScheduleGenerator  nominal dates anchored to maturity,
 quotes.csv ┼─► InputReader ─► PricingEngine ──┤                     short stub, EOM, adjusted payments
 holidays ──┘   (typed row     bounded pool,   ├─ PricingContext     entitlement, ambiguity check,
                 errors)       ordered chunks  │                     coupons, accrued, w
                                               ├─ YieldSolver        CLEAN_PRICE → yield (Newton + bisection)
                                               ├─ Valuation          dirty, accrued, duration, convexity
                                               └─ DemandModel        exact ±shock revaluation → Q(P)
                                                        │
                                          ResultWriter (streaming) ─► results.csv, cashflows.csv
```

| Package | Responsibility |
|---|---|
| `math` | `Precision`: the whole numerical and rounding policy |
| `domain` | Immutable records that validate themselves; typed `ErrorCode` |
| `convention` | Day counts (ISDA 2006 §4.16), business-day rolls, holiday calendar |
| `schedule` / `pricing` | Schedule, valuation, yield solver |
| `demand` | Constant-elasticity demand, arc elasticity |
| `engine` / `io` / `cli` / `bench` | Deterministic batches, strict CSV, entry point, seeded workload |

Each row is a pure function of immutable inputs. Worker threads write to disjoint, input-indexed
slots, so output order and content do not depend on scheduling. A failing row is recorded with a
typed code and never aborts the batch.

---

## Running

The **default container run** is the acceptance workflow:
1. Price the sample in [data/](data/).
2. Price [data/adversarial/quotes.csv](data/adversarial/quotes.csv). All 13 rows must be rejected with typed codes; exit 3 is expected and checked.
3. Run a seeded benchmark of 2,000 instruments.

The image build itself runs the full test suite, so a failing test fails the build. The benchmark
step takes about half of the 15–18 s run and was kept on purpose: it also re-checks determinism
inside the container. Larger benchmarks run separately:

```bash
docker run --rm bondprecision bench --instruments 20000 --seed 42 --rounds 3
java -jar target/bondprecision.jar generate --instruments 200000 --seed 314 --out out/stress-in
```

**Custom input** (mounted read-only):
```bash
docker run --rm -v "$PWD/my-input:/app/in:ro" -v "$PWD/my-output:/app/out" bondprecision \
  price --bonds in/bonds.csv --quotes in/quotes.csv --out out
```

**Without Docker** (JDK 21+, Maven 3.9+): `mvn -B package`, then
`java -jar target/bondprecision.jar price` (or `bench`, or `generate`).

```
price    [--bonds data/bonds.csv] [--quotes data/quotes.csv] [--holidays data/holidays.csv]
         [--out out] [--threads <cpus>] [--shock-bp 25] [--chunk 5000]
bench    [--instruments 20000] [--seed 42] [--threads <cpus>] [--rounds 3]
generate [--instruments 10000] [--seed 42] [--out out/generated]
```

| Exit code | Meaning |
|---|---|
| 0 | All rows priced |
| 3 | Some rows rejected (details in `results.csv`) |
| 2 | Usage error or fatal input-file error (missing column, duplicate `bond_id`, missing file) |
| 4 | The benchmark detected non-deterministic output |

### Execution time against the 3-minute requirement

| | Time | Status |
|---|---|---|
| First build, fully cold, **pre-optimization** Dockerfile (build only) | 207 s | Observed |
| Optimized build `--no-cache`, base images local (Maven downloads + compile + tests) | 49 s | Observed |
| Optimized build + default run, base-image layers cached | 62 s | Observed |
| Default container run | 15–18 s | Observed |
| Cached rebuild | 1.6 s | Observed |
| Fully cold build + run with the optimized Dockerfile | **~180 s** | **Estimate** |

The estimate is the observed base-image pull of about 114 s plus about 50 s of build, about 4 s of
image export and about 15 s of run. It is **dominated by network speed and has not been observed
directly**. Docker Desktop kept the pulled layers after `docker rmi`, and clearing them needs a
global prune. The application's own build and run takes about 65 s.

---

## Input schema

CSV files use a header row and are comma-separated, with no quoted fields. Columns are matched
**by name** (any order; extra columns are ignored). Lines starting with `#` are comments.

| File | Column | Required | Format |
|---|---|---|---|
| bonds | `bond_id` | yes | unique, non-blank |
| bonds | `issue_date`, `maturity_date` | yes | ISO `yyyy-MM-dd`; issue < maturity ≤ issue + 100y |
| bonds | `coupon_rate` | yes | decimal fraction in [0, 1), e.g. `0.0710`; `0` = zero-coupon |
| bonds | `frequency` | yes | 1, 2, 4 or 12 (also the yield compounding frequency) |
| bonds | `face_value` | yes | > 0, any currency amount |
| bonds | `day_count` | yes | `ACT_ACT_ICMA`, `THIRTY_360_BOND_BASIS`, `THIRTY_E_360`, `ACT_360`, `ACT_365F` |
| bonds | `business_day_convention` | yes | `UNADJUSTED`, `FOLLOWING`, `MODIFIED_FOLLOWING`, `PRECEDING` |
| bonds | `redemption_pct` | no | default 100 |
| bonds | `end_of_month` | no | `true` / `false` (default false) |
| quotes | `bond_id`, `settlement_date` | yes | issue ≤ settlement < maturity |
| quotes | `quote_type`, `quote_value` | yes | `YIELD` (decimal, 1 + y/f > 0, y ≤ 10) or `CLEAN_PRICE` (per 100, > 0) |
| quotes | `demand_elasticity`, `base_quantity` | no | both or neither; ε ≥ 0, Q0 > 0 |
| holidays | `date` | yes | non-business days in addition to weekends |

**Output.** `results.csv` has one row per quote, in input order. A row is either `OK`, with yield,
clean/accrued/dirty per 100 and in currency, Macaulay and modified duration, convexity, DV01, and
±shock prices and quantities; or `REJECTED`, with `error_code` and a message. `cashflows.csv`
lists each entitled flow with its accrual dates, reference dates, payment date, discount exponent,
discount factor and PV. Published scales are 9 dp for prices, 6 for amounts, 12 for yields and 9
for analytics, all rounded HALF_EVEN. Clean = round(dirty) − round(accrued), so
**dirty = clean + accrued exactly**.

## Financial conventions (precisely what is supported)

- **Schedule.** Nominal date k is `maturity − k·12/f` months, computed directly from maturity and
  never chained, so there is no month-end or leap-day drift. With the end-of-month flag, and only
  when maturity is a month-end, dates snap to month-end. An issue date off the grid gives a short
  first stub whose reference period starts before issue.
- **Dates.** Accrual uses unadjusted dates. Cash moves on the adjusted payment date. Discounting
  uses nominal dates.
- **Entitlement.** Every flow whose nominal date is after settlement belongs to the buyer.
  Settlement strictly between a nominal date and its different adjusted payment date is
  **rejected** (`AMBIGUOUS_SETTLEMENT`), because without a record-date convention the payment would
  be omitted or double-counted.
- **Coupons.** A regular period pays `face·rate/f`. A stub pays `face·rate·DC(issue, firstCoupon)`.
  Accrued interest is `face·rate·DC(accrualStart, settlement)`.
- **Yield.** ICMA compound yield at frequency f: `Dirty = Σ CFᵢ(1+y/f)^−(w+i)`, where
  `w = DC(settle, refEnd)/DC(refStart, refEnd)` on the nominal reference period. Every period
  compounds, including the last. **Other market conventions are not claimed**, such as US Street
  simple final-period interest or SEBI/XIRR.
- **Precision.** `MathContext(40, HALF_EVEN)` with big-math `pow`. Precision is not accuracy;
  accuracy is shown by the closed-form tests, hand calculations and independent re-pricing.

**Demand.** `Q(P) = Q0·(P/P0)^−ε`, where ε and Q0 are user assumptions; the sample values are
illustrative and not calibrated. The engine revalues exactly at y ± shock, then maps ΔP to ΔQ.
This is kept separate from price-yield sensitivity (duration, DV01), which is a property of the
cash flows.

## Verification and benchmark methodology

- **Tests.** There are 50 tests in [tests/java](tests/java); Maven's `testSourceDirectory` is set to
  `tests/java`. They cover:
  - closed forms (par = 100, zero-coupon) and hand-computed accrued interest for every day count;
  - the short-stub regression (w = 59/181);
  - face-value scaling;
  - schedules: 2,000 random bonds, end-of-month and leap-day cases;
  - monotonicity, convexity and finite-difference duration, asserted only where their preconditions hold;
  - internal round trips (1e-25) and recovery from published prices (tolerance derived from |dP/dy|);
  - typed adversarial rejections;
  - byte-identical output across 1, 2, 3 and 8 threads and across chunk sizes.
- **Independent re-pricing.** [scripts/independent_check.py](scripts/independent_check.py) is a
  separate Python `decimal` (50-digit) implementation of the *same documented conventions*. It
  independently checks schedule generation, day counts, stubs, accrued interest, discounting, face
  normalization and rounding. It does **not** check business-day adjustment, solver behaviour (it
  re-prices from the published yield), analytics, or the demand model. It shares the engine's
  convention definitions, so it verifies the implementation against the specification, not the
  specification against an external market source. No vendor reference was available offline.
- **Rejection audit.** [scripts/audit_rejections.py](scripts/audit_rejections.py) re-derives every
  outcome of the 200,000-quote run, including business-day rolls and solver price bounds:
  0 inconsistent.
- **Benchmarks.** A wall-clock harness, not JMH. It does one warm-up pass, then single-thread
  per-request latency percentiles (nearest rank), then the median of 3 batch rounds at 1 and N
  threads, plus the SHA-256 of the rendered output. Workloads are seeded synthetic instruments.
  Results vary about ±10% between runs.
- **CI.** [.github/workflows/ci.yml](.github/workflows/ci.yml) runs tests, the sample and
  adversarial runs, the independent audit, and the Docker build and run. It is configured but
  **unverified until its first GitHub Actions run**.

## Limitations

- Only fixed-rate and zero-coupon bullets. No floating-rate notes, amortisers, call or put
  options, inflation-linked bonds, long stubs, ex-coupon periods or record dates.
- Yield-to-maturity quotes only. No curve or spread pricing, and no built-in market holiday calendars.
- 40-digit `BigDecimal` costs roughly two orders of magnitude of throughput compared with `double`.
  At 200,000 quotes, writing about 1 GB of cash flows through a bind mount dominated wall time
  (264 s). That attribution is a hypothesis; it was not profiled.
- The fully cold one-command time is an estimate (see above).

AI assistance and the defects it introduced: [docs/AI_AUDIT_LOG.md](docs/AI_AUDIT_LOG.md).
