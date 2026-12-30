package Next7gen.nexgen.Models;

import java.math.BigDecimal;
import java.math.RoundingMode;

// Discount units are paise for AMOUNT, basis points for PERCENT. Times are UTC epoch milliseconds.
public record CourseOffer(String type, long units, long startsAt, long endsAt) {
    public boolean active(long now) {
        return startsAt <= now && now < endsAt;
    }

    public long reducedFee(long fee) {
        if (units <= 0 || startsAt < 0 || startsAt >= endsAt || endsAt > 253402300799999L)
            throw new IllegalArgumentException("Invalid offer period or discount.");
        long discount;
        if ("AMOUNT".equals(type)) discount = units;
        else if ("PERCENT".equals(type) && units <= 10000) {
            discount = BigDecimal.valueOf(fee).multiply(BigDecimal.valueOf(units,4))
                    .setScale(0,RoundingMode.HALF_UP).longValueExact();
        } else throw new IllegalArgumentException("Invalid discount type or percentage.");
        if (discount <= 0 || discount > fee) throw new IllegalArgumentException("Discount must be within the course fee.");
        return fee - discount;
    }
}
