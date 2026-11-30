package ma.enset.distributedorders.analytics.model;

import java.math.BigDecimal;
import java.time.Instant;

/** One row of the windowed result, as published to the analytics output topic. */
public record OrderWindowRow(Instant windowStart, Instant windowEnd,
                             long orderCount, BigDecimal totalAmount) {

    public static OrderWindowRow of(Instant start, Instant end, WindowStat stat) {
        return new OrderWindowRow(start, end, stat.orderCount(), stat.totalRounded());
    }
}
