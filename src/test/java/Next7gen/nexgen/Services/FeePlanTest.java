package Next7gen.nexgen.Services;

import Next7gen.nexgen.Models.FeePlan;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FeePlanTest {
    @Test
    void roundsDiscountToNearestPaisa() {
        var plan = FeePlan.calculate("₹1,00,000.10", FeePlan.FULL);
        assertEquals(500001, plan.discountPaise());
        assertEquals(List.of(9500009L), plan.paymentsPaise());
    }

    @Test
    void monthlyDuesSumToOriginalFee() {
        var plan = FeePlan.calculate("Rs. 10,000.01/-", FeePlan.MONTHLY);
        assertEquals(0, plan.discountPaise());
        assertEquals(List.of(500001L, 500000L), plan.paymentsPaise());
    }

    @Test
    void rejectsInvalidPricesAndDoesNotPriceScholarships() {
        assertNull(FeePlan.calculate("1,2,3", FeePlan.FULL));
        assertNull(FeePlan.calculate("1000", FeePlan.SCHOLARSHIP));
        assertNull(FeePlan.calculate("1000", "Installments (3 Months)"));
    }
}
