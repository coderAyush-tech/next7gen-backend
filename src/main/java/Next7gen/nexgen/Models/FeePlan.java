package Next7gen.nexgen.Models;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

public record FeePlan(long feePaise, long discountPaise, List<Long> paymentsPaise) {
    public static final String FULL = "One Time Payment";
    public static final String MONTHLY = "Installments (2 Months)";
    public static final String SCHOLARSHIP = "Scholarship";
    private static final Pattern PRICE = Pattern.compile(
            "(?i)^(?:₹|INR|Rs\\.?)?\\s*([0-9]+|[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,2}(?:,[0-9]{2})+,[0-9]{3})(\\.[0-9]{1,2})?\\s*(?:/-)?$");

    public static FeePlan calculate(String price, String option) {
        if (price == null || SCHOLARSHIP.equals(option)) return null;
        var match = PRICE.matcher(price.trim());
        if (!match.matches()) return null;
        var amount = new BigDecimal(match.group(1).replace(",", "") +
                (match.group(2) == null ? "" : match.group(2))).movePointRight(2);
        if (amount.precision() > 15) return null;
        long fee = amount.longValueExact();
        if (FULL.equals(option)) {
            long discount = (fee + 10) / 20;
            return new FeePlan(fee, discount, List.of(fee - discount));
        }
        if (MONTHLY.equals(option)) {
            return new FeePlan(fee, 0, List.of(fee - fee / 2, fee / 2));
        }
        return null;
    }

    public String summary() {
        if (paymentsPaise.size() == 1) {
            return "5% off (INR " + money(discountPaise) + ") | Pay INR " + money(paymentsPaise.get(0));
        }
        return "Month 1 INR " + money(paymentsPaise.get(0)) + " | Month 2 INR " + money(paymentsPaise.get(1));
    }

    private static String money(long paise) {
        return BigDecimal.valueOf(paise, 2).toPlainString();
    }
}
