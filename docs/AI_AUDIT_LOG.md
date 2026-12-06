# AI Assistance Audit Log

**Tools used:**
- Claude (Anthropic, Opus 5.5) through Claude Code in VS Code: architecture proposal, code, tests,
  verification runs and documentation drafts.
- ChatGPT (OpenAI): used by the candidate during architecture and release review.

The candidate made every architectural decision, reviewed the output, and performed all Git
operations manually.

Each entry records the original AI assumption, the diagnosis, the correction and the regression
test. An entry is marked **Verified** only when the regression test passes in the recorded build.

---

## Defects in the Phase 1 architecture proposal (found in the candidate's review)

### A1. Short-stub discount timing: wrong exponent at issuance
- **Original AI assumption:** the fraction of the first period is `w = DCF(settle, next) / DCF(prev, next)`,
  where `prev` is the previous *actual* period start.
- **Diagnosis:** for a short first coupon, the previous actual date is the issue date. Settling at
  issuance then gives `w = 1`, so the first cash flow is discounted over a full regular period even
  though the stub is shorter. ICMA measures the fraction against the *nominal reference period*,
  which starts before the issue date.
- **Correction:** `CouponPeriod` now carries `refStart/refEnd` (nominal dates anchored to maturity)
  separately from `accrualStart/accrualEnd` and `paymentDate`. `PricingContext` computes
  `w = DC(settle, refEnd) / DC(refStart, refEnd)`.
- **Regression tests:** `PricingReferenceTest.shortFirstStubSettledAtIssueUsesNominalReferenceTiming`.
  It uses an independent double-precision derivation with `w = 59/181` and also asserts that the
  engine price differs from the faulty `w = 1` price by more than 1.0 per 100.
  `shortStubMidPeriodAccruesFromIssue` checks accrued `4*31/181` and `w = 28/181`. **Verified.**

### A2. Round-trip tolerances inconsistent with published precision
- **Original AI assumption:** round trips assert 1e-18 (price) and 1e-20 (yield), while the outputs
  are published at 10 and 12 decimal places.
- **Diagnosis:** a round trip through a serialized value can never be better than that value's
  rounding. A yield recovered from a price rounded to 1e-9 can be off by about 0.5e-9 / |dP/dy|.
  The proposal mixed internal precision with output accuracy.
- **Correction:** two separate tests.
  1. `yieldRoundTripAtInternalPrecision`: no rounding involved, |dy| < 1e-25.
  2. `yieldRecoveryFromPublishedPriceWithinRoundingImpliedTolerance`: tolerance =
     2 x 0.5e-9 / (ModDur x Dirty per 100) + 1e-25, derived per instrument.
  The published identity dirty = clean + accrued is kept exact by defining
  clean = round(dirty) - round(accrued) (`publishedDirtyEqualsCleanPlusAccruedExactly`). **Verified.**

### A3. Month-end and leap-year schedule drift
- **Original AI assumption:** dates "roll backward from maturity in steps of 12/f months". The proposal
  did not say whether each step is taken from maturity or from the previous date.
- **Diagnosis:** repeated subtraction from the previous date drifts (Aug-31, Feb-28, Aug-28) and loses
  Feb-29.
- **Correction:** nominal date k is `maturity.minusMonths(k * months)`, which is never chained.
  An optional end-of-month flag snaps dates to month-end when maturity is a month-end.
- **Regression tests:** `ScheduleGeneratorTest.anchoredToMaturityNoDayOfMonthDrift`,
  `endOfMonthRuleSnapsEveryDateIncludingLeapFebruary` and `leapDayMaturityAnnualReturnsToLeapDay`.
  **Verified.**

---

## Defects in AI-generated implementation code (found by the test suite)

### B1. Zero-coupon bonds emitted zero-amount cash-flow rows
- The AI-generated valuation loop recorded a cash-flow row for every nominal period, including
  15 rows with zero amount for a zero-coupon bond. The closed-form test
  (`zeroCouponOnGridMatchesClosedFormForDeclaredCompounding`, which expects 1 flow) failed with
  "expected 1 but was 16". **Fix:** periods still advance the discount exponent, but only non-zero
  flows are recorded. **Verified.**

### B2. Degenerate ACT/ACT-ICMA reference period caused a raw ArithmeticException
- The AI-written test helper passed a zero-length reference period. The engine failed with
  `ArithmeticException: Division undefined` (0/0) instead of a clear domain error.
  **Fix:** a positive-length reference period is validated and raises `IllegalArgumentException`,
  and the test helper now supplies a real reference period. **Verified.**

### B3. Wrong assumption in an AI-written test input
- The test assumed a clean price of 1e9 per 100 was unattainable. Within the documented solver
  domain (1 + y/f >= 0.1) it *is* attainable (about -170% yield). The engine was right and the test
  input was wrong. The input was changed to 1e30, which exceeds the maximum attainable price. The
  expected behaviour (PRICE_NOT_ATTAINABLE) was **not** changed.

### B4. Unpinned Maven lifecycle plugins
- The first AI-generated `pom.xml` left `maven-site-plugin` and `maven-deploy-plugin` to Maven's
  defaults. The `requirePluginVersions` enforcer rule rejected the build. **Fix:** both pinned.
  **Verified** (enforcer passes).

### B5. Unnecessary work in scenario revaluation (performance)
- The first version computed duration and convexity sums and built cash-flow records for each of
  the two shock revaluations per row. Measured on the same 20,000-instrument seeded workload
  (seed 42, JDK 21, 12 CPUs): 333 req/s single-threaded and 2,579 req/s at 12 threads before the
  fix. **Fix:** revaluation modes (PV only, PV + slope, full). `fastScenarioPathEqualsFullValuation`
  proves the fast path matches the full path exactly. Post-fix, on the same workload: 1,060 req/s
  single-threaded and 5,084 req/s at 12 threads. YIELD-quote p50 latency fell from 1,665 to 526 µs.
  The SHA-256 of the full rendered output (`bf67da64…`) was **identical before and after** the change,
  so no published digit moved. **Verified** (`docs/evidence/benchmark-20k.txt`).

### B6. Docker offline build risk (not yet verified)
- The first AI-written Dockerfile ran `dependency:go-offline` (unpinned) and then `mvn -o package`.
  go-offline does not reliably fetch surefire's runtime JUnit provider, so the offline build could
  fail. **Fix:** the go-offline plugin version is pinned and the package step runs online.
- **Follow-up, measured once Docker was available:** the cold build took **207 s**, already over the
  180 s budget before the container even ran. BuildKit step timings: base-image pull ~114 s,
  `go-offline` **66 s**, compile + tests 15 s. go-offline downloads plugin trees the build never
  uses. **Fix:** the go-offline layer was removed (a single `mvn package` step), and both base images
  were pinned by digest. **Verified:** the Maven step fell from 81.5 s to 45.7 s, all 49 tests pass in
  the image, and container output is byte-identical to local JDK 21 output
  (`docs/evidence/docker-*.txt`).

### B7. Whole-batch materialization would not scale 10x (found by analysis, not by a crash)
- The AI-generated `price` command held every result, including every cash-flow record, in
  memory before writing. At 200k quotes that is about 14M `BigDecimal`-heavy records, which risks
  the container's default ~1.9 GiB heap. **Fix:** ordered chunks (default 5,000) streamed to disk.
  **Verified:** `generatedCsvChunkedRunIsByteIdenticalToInMemoryRun` (chunk = 7, 3 threads, output
  byte-identical), and a 200,000-quote run completed inside a `--memory=2g` container
  (`docs/evidence/stress-200k-container.txt`). An out-of-memory failure was never observed before
  the fix, so this is a removed risk, not a reproduced bug.

### B8. Independent audit flagged a 1e-9 difference, which turned out to be expected
- The cross-language checker (`scripts/independent_check.py`) reprices from the *published*
  yield, which is rounded to 1e-12. For the one CLEAN_PRICE sample row (EURO-425-31) that moves the
  price by about 1e-9, so an exact-match rule reported a false mismatch. **Diagnosis:** the
  rounding propagates through |dP/dy|. **Fix:** prices are compared with a 2e-9 tolerance (accrued
  interest is still exact), and the reason is documented in the script. **Verified:** 10/10 sample rows
  and 1,993/1,993 unseen generated rows match (`docs/evidence/independent-audit.txt`).
