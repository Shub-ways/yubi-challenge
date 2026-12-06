package com.bondprecision.demand;

import com.bondprecision.TestBonds;
import com.bondprecision.domain.DemandSpec;
import com.bondprecision.domain.ErrorCode;
import com.bondprecision.domain.PricingException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;

import static org.junit.jupiter.api.Assertions.*;

class DemandTest {

    private static final MathContext MC = new MathContext(40);

    private static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    @Test
    void quantityAtReferencePriceIsBaseQuantity() {
        DemandSpec s = new DemandSpec(bd("1.8"), bd("1000000"));
        TestBonds.assertClose(bd("1000000"), DemandModel.quantityAt(s, bd("98.5"), bd("98.5")), "1e-28", "Q(P0)");
    }

    @Test
    void zeroElasticityIsPerfectlyInelastic() {
        DemandSpec s = new DemandSpec(BigDecimal.ZERO, bd("500"));
        assertEquals(0, bd("500").compareTo(DemandModel.quantityAt(s, bd("100"), bd("120"))));
    }

    @Test
    void handComputedConstantElasticity() {
        // Q = 1000 * (1.1)^-2 = 1000 / 1.21
        DemandSpec s = new DemandSpec(bd("2"), bd("1000"));
        BigDecimal expected = bd("1000").divide(bd("1.21"), MC);
        TestBonds.assertClose(expected, DemandModel.quantityAt(s, bd("100"), bd("110")), "1e-30", "Q");
    }

    @Test
    void positiveElasticityMeansHigherPriceLowerQuantity() {
        DemandSpec s = new DemandSpec(bd("0.7"), bd("1000"));
        assertTrue(DemandModel.quantityAt(s, bd("100"), bd("101")).compareTo(bd("1000")) < 0);
        assertTrue(DemandModel.quantityAt(s, bd("100"), bd("99")).compareTo(bd("1000")) > 0);
    }

    @Test
    void arcElasticityHandComputedAndSymmetric() {
        // (-100/950) / (10/105) = -21/19
        BigDecimal expected = bd("-21").divide(bd("19"), MC);
        TestBonds.assertClose(expected, ArcElasticity.estimate(bd("100"), bd("1000"), bd("110"), bd("900")), "1e-36", "arc");
        TestBonds.assertClose(expected, ArcElasticity.estimate(bd("110"), bd("900"), bd("100"), bd("1000")), "1e-36", "swap");
    }

    @Test
    void invalidDemandInputsRejected() {
        assertEquals(ErrorCode.INVALID_DEMAND,
                assertThrows(PricingException.class, () -> new DemandSpec(bd("-1"), bd("1"))).code());
        assertEquals(ErrorCode.INVALID_DEMAND,
                assertThrows(PricingException.class, () -> new DemandSpec(bd("1"), bd("0"))).code());
        assertEquals(ErrorCode.INVALID_DEMAND,
                assertThrows(PricingException.class, () -> ArcElasticity.estimate(bd("1"), bd("1"), bd("1"), bd("2"))).code());
    }
}
