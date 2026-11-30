package ma.enset.distributedorders.analytics.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Running state of one tumbling window: how many orders it has seen and their money total.
 *
 * <p>Immutable, and mergeable. A windowed aggregation over a single key is re-partitioned on
 * failover, and Streams then asks for a merger of the two partial aggregates; a structure that
 * cannot be summed cannot be the accumulator of a windowed aggregation.
 */
public record WindowStat(long orderCount, BigDecimal totalAmount) {

    public static final WindowStat EMPTY = new WindowStat(0L, BigDecimal.ZERO);

    public WindowStat {
        totalAmount = totalAmount == null ? BigDecimal.ZERO : totalAmount;
    }

    public WindowStat add(long count, BigDecimal amount) {
        return new WindowStat(orderCount + count, totalAmount.add(amount));
    }

    public WindowStat merge(WindowStat other) {
        return new WindowStat(orderCount + other.orderCount, totalAmount.add(other.totalAmount));
    }

    /** Rounded once, at the edge, so the dashboard never sees 1234.9999999. */
    public BigDecimal totalRounded() {
        return totalAmount.setScale(2, RoundingMode.HALF_UP);
    }
}
