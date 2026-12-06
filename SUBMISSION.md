**Submission Header:** Problem 1 – High-Precision Bond Pricing Engine (BondPrecision)
**Candidate Name:** Shubham Kumar
**Institution & Roll Identifier:** VIT Bhopal University | 23BAI10755
**GitHub Repository Link:** https://github.com/Shub-ways/yubi-challenge
**Target Commit Hash:** 989e8783b2347bb90fba461c9a24a14f5ca07134
The final frozen evaluation SHA is provided in the campus submission form. The subsequent metadata commit preserves the referenced implementation.

## 1. Problem Definition

Price fixed-rate and zero-coupon bonds deterministically and at high precision: schedules, day-count and business-day conventions, accrued interest, clean/dirty prices and price elasticity of demand. It must stay correct on unseen and adversarial inputs.

## 2. Solution Approach with use case

1. The user supplies `bonds.csv`, `quotes.csv` (a yield or clean price, with optional demand parameters) and `holidays.csv`.
2. `price` streams `results.csv` (prices, yield, duration, convexity, DV01, demand scenario) and `cashflows.csv`.
3. Invalid rows receive typed rejections and never abort the batch.

Trade-offs:

- 40-digit `BigDecimal` instead of `double`: reproducible digits at roughly 100× the cost.
- A CLI instead of Spring Boot: a CPU-bound library that REST can wrap later.
- Ambiguous settlements are rejected, not guessed.

## 3. User Interface Design

A CLI with a console summary and CSV outputs, with columns matched by header name.

## 4. System Architecture & Technical Approach

- **Schedule:** nominal date k = `maturity − k·12/f` months, never chained. A short stub keeps its nominal reference period. Accrual uses unadjusted dates; payment uses adjusted dates.
- **Valuation (ICMA compound yield):** `Dirty = Σ CFᵢ(1+y/f)^−(w+i)`, with `w = DC(settle,refEnd)/DC(refStart,refEnd)`. Clean = round(Dirty) − round(Accrued), so the published identity is exact.
- **Numerics:** `MathContext(40, HALF_EVEN)`, one big-math `pow` per valuation.
- **Solver:** BigDecimal Newton with bisection safeguarding, tolerance 1e-30. The root is unique because price strictly decreases for non-negative flows.
- **Demand:** `Q = Q0(P/P0)^−ε`, with ε supplied by the user, applied to an exact ±25bp revaluation. This is distinct from duration.
- **Concurrency:** a bounded pool writes to disjoint, input-indexed slots; ordered chunks bound memory.

## 5. Invariants, Concurrency & Edge Conditions

There are 50 tests:

- Dirty = clean + accrued exactly. A par bond = 100 within 1e-30. Zero-coupon prices match the closed form.
- The short stub matches an independent derivation. Accrued interest is hand-checked for all five day counts.
- Per-100 price is invariant to face value. Schedules are tested for end-of-month, leap day and anchoring.
- Monotonicity, convexity and duration are asserted only where their preconditions hold.
- Internal round trip |dy| < 1e-25. Yield from the published price is within 2·0.5e-9/|dP/dy|.
- Output is byte-identical across thread counts and chunk sizes.
- Typed rejections cover unknown bonds, out-of-range or ambiguous settlement, out-of-domain yields, unattainable prices and malformed rows.

## 6. Empirical Benchmarks & Performance Metrics

Environment: 12 logical CPUs, JDK 21.0.13, Docker 29.9.3, wall-clock harness (not JMH), seeded workloads. Evidence: `docs/evidence/`.

**Observed:**

- 20,000 bonds: p50/p99 latency 526/2,078 µs for yield quotes and 1,697/7,329 µs for price quotes. Throughput is 1,060 req/s on 1 thread and 5,084 on 12.
- Scaling: 2/4/8/12 threads give 1.79/2.53/3.91/3.86×.
- Stress: 200,000 quotes ran in a 2 GiB container in 264 s. Priced + rejected = 200,000. All 692 rejections were independently confirmed policy-consistent.
- An independent Python `decimal` implementation agrees on 2,003 results (same conventions; no solver or business-day checks).
- Docker: pre-optimization cold build 207 s; optimized build plus run with cached base images 62 s; container run 15–18 s; output byte-identical to local.

**Estimated:** a fully cold build plus run takes about 180 s, network-dependent and not observed.

## 7. Trade-Off Analysis & Scalability Limits

- **Bottleneck:** 40-digit arithmetic (price quotes cost about 3× more); large cash-flow output is a suspected I/O bottleneck at scale.
- **Remediation at 10×:**
  - Shard by bond across workers.
  - Cache `PricingContext`.
  - Add a verified `double` screening path and a solver seed.
  - Make cash-flow output optional.
- **Unsupported:** floating-rate notes, amortisers, callables, long stubs, record dates, curve pricing.

## 8. AI Assistance Audit Log (Mandatory)

**Tools:** Claude (Opus 5.5) via Claude Code for implementation, testing, debugging, benchmarking and documentation; ChatGPT for requirements analysis, architecture selection, financial logic review, adversarial testing strategy and release acceptance review. Details: `docs/AI_AUDIT_LOG.md`.

- **Short-stub timing:** the AI's `w = DC(settle,next)/DC(prev,next)` with prev = issue gives a full period at issuance. Fixed by using the nominal reference period. Regression test: w = 59/181.
- **Tolerances:** 1e-18 and 1e-20 round trips were asserted against outputs published at 9–12 decimal places. Fixed by splitting internal-precision tests from published-rounding tests.
- **Month-end drift:** fixed by anchoring to maturity.
- **Docker:** the AI's `go-offline` layer made the cold build 207 s. Removing it cut the Maven step from 81.5 s to 45.7 s.
- **Bugs caught by tests:** zero-amount coupon flows, 0/0 on a degenerate period, unpinned plugins, and revaluation about 3× slower than necessary.
