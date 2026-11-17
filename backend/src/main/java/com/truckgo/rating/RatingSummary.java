package com.truckgo.rating;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/** Count and average stars of one driver; average is null when the driver has no rating yet. */
public record RatingSummary(UUID driverId, long count, BigDecimal average) {
    public static RatingSummary empty(UUID driverId) { return new RatingSummary(driverId, 0, null); }

    /** JPQL constructor: count() is Long and avg() is Double; the average is rounded to one decimal. */
    public RatingSummary(UUID driverId, Long count, Double average) {
        this(driverId, count == null ? 0 : count,
                average == null ? null : BigDecimal.valueOf(average).setScale(1, RoundingMode.HALF_UP));
    }
}
