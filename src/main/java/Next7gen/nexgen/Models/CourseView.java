package Next7gen.nexgen.Models;

// Build at response time so a cached course never freezes an active offer.
public record CourseView(String id, String name, String price, String duration, String features, String description,
                         CourseOffer offer, String pricingRevision, long serverTime, Plans regular, Plans promotional,
                         FeePlan oneTimePlan, FeePlan monthlyPlan) {
    public record Plans(FeePlan oneTimePlan, FeePlan monthlyPlan) {
        static Plans of(long fee) {
            return new Plans(FeePlan.forFee(fee, FeePlan.FULL),FeePlan.forFee(fee, FeePlan.MONTHLY));
        }
    }

    public static CourseView of(Course c, long now) {
        FeePlan base = FeePlan.calculate(c.getPrice(),FeePlan.MONTHLY);
        Plans regular = base == null ? new Plans(null,null) : Plans.of(base.feePaise());
        var offer = c.getOffer();
        Plans promotional = offer == null || base == null ? null : Plans.of(offer.reducedFee(base.feePaise()));
        Plans current = promotional != null && offer.active(now) ? promotional : regular;
        return new CourseView(c.getId(),c.getName(),c.getPrice(),c.getDuration(),c.getFeatures(),c.getDescription(),
                offer,c.getPricingRevision(),now,regular,promotional,current.oneTimePlan(),current.monthlyPlan());
    }
}
