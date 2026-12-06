package com.bondprecision.pricing;

import ch.obermuhlner.math.big.BigDecimalMath;
import com.bondprecision.domain.Bond;
import com.bondprecision.domain.CashFlow;
import com.bondprecision.domain.CouponPeriod;
import com.bondprecision.domain.ErrorCode;
import com.bondprecision.domain.PricingException;
import com.bondprecision.math.Precision;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Everything about (bond, settlement) that does not depend on the yield, precomputed once so a
 * yield solver or scenario can re-value cheaply.
 *
 * <h2>Supported yield convention (stated precisely, not claimed universal)</h2>
 * ICMA / ISMA compound yield to maturity, compounded at the coupon frequency f:
 * <pre>
 *   Dirty = sum_i CF_i * (1 + y/f)^-(w + i),  i = 0..n-1 over entitled cash flows
 *   w     = DC(settlement, refEnd_c) / DC(refStart_c, refEnd_c)
 * </pre>
 * where c is the period containing settlement and [refStart_c, refEnd_c] is its NOMINAL
 * reference period. For a short first stub refStart_c lies before the issue date, so settling at
 * issue gives w &lt; 1, not a full period. Every period is compounded, including the final one (no
 * simple-interest money-market convention). Discounting uses unadjusted nominal dates.
 *
 * <h2>Entitlement</h2>
 * The buyer receives every cash flow whose unadjusted accrual end (nominal coupon date) is
 * strictly after settlement. Settlement strictly between a nominal coupon date and its different,
 * adjusted payment date is ambiguous (record-date convention unknown) and is REJECTED, so a
 * payment is never omitted or double-counted.
 *
 * <h2>Coupon amounts</h2>
 * Regular period: face * rate / f. Short stub: face * rate * DC(issue, firstCoupon, ref).
 * Accrued interest: face * rate * DC(accrualStart, settlement, ref).
 */
public final class PricingContext {

    /** Highest accepted yield (1000%). Bounds the solver bracket and rejects absurd inputs. */
    public static final BigDecimal MAX_YIELD = BigDecimal.TEN;

    private final Bond bond;
    private final LocalDate settlement;
    private final List<CouponPeriod> entitled;
    private final BigDecimal[] coupons;
    private final BigDecimal[] principals;
    private final BigDecimal w;
    private final BigDecimal accruedAmount;
    private final BigDecimal f;

    private PricingContext(Bond bond, LocalDate settlement, List<CouponPeriod> entitled,
                           BigDecimal[] coupons, BigDecimal[] principals, BigDecimal w, BigDecimal accruedAmount) {
        this.bond = bond;
        this.settlement = settlement;
        this.entitled = entitled;
        this.coupons = coupons;
        this.principals = principals;
        this.w = w;
        this.accruedAmount = accruedAmount;
        this.f = bond.frequency().perYearDecimal();
    }

    public static PricingContext prepare(Bond bond, LocalDate settlement, List<CouponPeriod> schedule) {
        PricingException.require(!settlement.isBefore(bond.issueDate()), ErrorCode.SETTLEMENT_OUT_OF_RANGE,
                "settlement " + settlement + " precedes issue " + bond.issueDate());
        PricingException.require(settlement.isBefore(bond.maturityDate()), ErrorCode.SETTLEMENT_OUT_OF_RANGE,
                "settlement " + settlement + " is not before maturity " + bond.maturityDate());
        for (CouponPeriod p : schedule) {
            rejectAmbiguous(p, settlement);
        }

        MathContext mc = Precision.MC;
        List<CouponPeriod> entitled = new ArrayList<>();
        for (CouponPeriod p : schedule) {
            if (p.accrualEnd().isAfter(settlement)) {
                entitled.add(p);
            }
        }
        int n = entitled.size();
        BigDecimal[] coupons = new BigDecimal[n];
        BigDecimal[] principals = new BigDecimal[n];
        BigDecimal regularCoupon = bond.faceValue().multiply(bond.couponRate(), mc)
                .divide(bond.frequency().perYearDecimal(), mc);
        for (int i = 0; i < n; i++) {
            CouponPeriod p = entitled.get(i);
            coupons[i] = p.isRegular()
                    ? regularCoupon
                    : bond.faceValue().multiply(bond.couponRate(), mc).multiply(dc(bond, p.accrualStart(), p.accrualEnd(), p), mc);
            principals[i] = i == n - 1 ? bond.redemptionAmount() : BigDecimal.ZERO;
        }

        CouponPeriod current = entitled.get(0);
        BigDecimal w = dc(bond, settlement, current.refEnd(), current)
                .divide(dc(bond, current.refStart(), current.refEnd(), current), mc);
        BigDecimal accrued = bond.faceValue().multiply(bond.couponRate(), mc)
                .multiply(dc(bond, current.accrualStart(), settlement, current), mc);
        return new PricingContext(bond, settlement, List.copyOf(entitled), coupons, principals, w, accrued);
    }

    private static BigDecimal dc(Bond bond, LocalDate a, LocalDate b, CouponPeriod ref) {
        return bond.dayCount().yearFraction(a, b, ref.refStart(), ref.refEnd(), bond.frequency());
    }

    private static void rejectAmbiguous(CouponPeriod p, LocalDate settlement) {
        LocalDate nominal = p.accrualEnd();
        LocalDate pay = p.paymentDate();
        boolean afterNominalBeforePayment = nominal.isBefore(settlement) && settlement.isBefore(pay);
        boolean paidBeforeNominal = !pay.isAfter(settlement) && settlement.isBefore(nominal);
        if (afterNominalBeforePayment || paidBeforeNominal) {
            throw new PricingException(ErrorCode.AMBIGUOUS_SETTLEMENT, "settlement " + settlement
                    + " lies between nominal coupon date " + nominal + " and adjusted payment date " + pay);
        }
    }

    /** Fraction of the current nominal period remaining at settlement; in (0, 1]. */
    public BigDecimal firstPeriodFraction() {
        return w;
    }

    public BigDecimal accruedAmount() {
        return accruedAmount;
    }

    public Bond bond() {
        return bond;
    }

    public LocalDate settlement() {
        return settlement;
    }

    public int cashFlowCount() {
        return entitled.size();
    }

    static void checkYieldDomain(BigDecimal y, BigDecimal f) {
        BigDecimal v = BigDecimal.ONE.add(y.divide(f, Precision.MC), Precision.MC);
        PricingException.require(v.signum() > 0, ErrorCode.YIELD_OUT_OF_DOMAIN,
                "yield " + y + " gives non-positive 1 + y/f");
        PricingException.require(y.compareTo(MAX_YIELD) <= 0, ErrorCode.YIELD_OUT_OF_DOMAIN,
                "yield " + y + " exceeds maximum " + MAX_YIELD);
    }

    /** Dirty amount and its first derivative in y, the solver's fast path (no cash-flow list). */
    BigDecimal[] dirtyAndSlope(BigDecimal y) {
        Sums s = sums(y, Mode.PV_AND_SLOPE);
        return new BigDecimal[]{s.pv, s.dPv};
    }

    /** Dirty amount only, for scenario revaluation. */
    public BigDecimal dirtyAmount(BigDecimal y) {
        return sums(y, Mode.PV_ONLY).pv;
    }

    /** Clean price per 100 at yield y (scenario revaluation, no analytics). */
    public BigDecimal cleanPer100(BigDecimal y) {
        MathContext mc = Precision.MC;
        return dirtyAmount(y).subtract(accruedAmount, mc).multiply(Precision.HUNDRED, mc)
                .divide(bond.faceValue(), mc);
    }

    /** Full valuation at yield y, with cash flows and analytics. */
    public Valuation value(BigDecimal y) {
        Sums s = sums(y, Mode.FULL);
        MathContext mc = Precision.MC;
        BigDecimal mac = s.tPv.divide(s.pv, mc).divide(f, mc);
        BigDecimal mod = s.dPv.negate().divide(s.pv, mc);
        BigDecimal cvx = s.d2Pv.divide(s.pv, mc);
        return new Valuation(bond.id(), settlement, y, s.pv, accruedAmount, bond.faceValue(), mac, mod, cvx,
                s.flows);
    }

    private record Sums(BigDecimal pv, BigDecimal dPv, BigDecimal d2Pv, BigDecimal tPv, List<CashFlow> flows) {
    }

    private enum Mode { PV_ONLY, PV_AND_SLOPE, FULL }

    private Sums sums(BigDecimal y, Mode mode) {
        boolean keepFlows = mode == Mode.FULL;
        boolean slope = mode != Mode.PV_ONLY;
        checkYieldDomain(y, f);
        MathContext mc = Precision.MC;
        BigDecimal v = BigDecimal.ONE.add(y.divide(f, mc), mc);
        BigDecimal inv = BigDecimal.ONE.divide(v, mc);
        BigDecimal inv2 = inv.multiply(inv, mc);
        // One fractional power per valuation; later factors follow by exact-integer stepping.
        BigDecimal df = BigDecimalMath.pow(v, w.negate(), mc);
        BigDecimal pv = BigDecimal.ZERO;
        BigDecimal tPv = BigDecimal.ZERO;
        BigDecimal t2Pv = BigDecimal.ZERO; // sum t(t+1) * pv
        List<CashFlow> flows = keepFlows ? new ArrayList<>(entitled.size()) : List.of();
        BigDecimal t = w;
        for (int i = 0; i < entitled.size(); i++) {
            if (i > 0) {
                df = df.multiply(inv, mc);
                t = t.add(BigDecimal.ONE);
            }
            BigDecimal amount = coupons[i].add(principals[i], mc);
            BigDecimal flowPv = amount.multiply(df, mc);
            pv = pv.add(flowPv, mc);
            if (slope) {
                tPv = tPv.add(t.multiply(flowPv, mc), mc);
            }
            if (keepFlows) {
                t2Pv = t2Pv.add(t.multiply(t.add(BigDecimal.ONE), mc).multiply(flowPv, mc), mc);
            }
            if (keepFlows && amount.signum() != 0) {   // zero-coupon: periods still step t, no row
                flows.add(new CashFlow(entitled.get(i), coupons[i], principals[i], t, df, flowPv));
            }
        }
        // dP/dy = -(1/f) * sum t * CF * v^-(t+1);  d2P/dy2 = (1/f^2) * sum t(t+1) * CF * v^-(t+2)
        BigDecimal dPv = tPv.multiply(inv, mc).divide(f, mc).negate();
        BigDecimal d2Pv = t2Pv.multiply(inv2, mc).divide(f.multiply(f), mc);
        return new Sums(pv, dPv, d2Pv, tPv, keepFlows ? List.copyOf(flows) : flows);
    }
}
