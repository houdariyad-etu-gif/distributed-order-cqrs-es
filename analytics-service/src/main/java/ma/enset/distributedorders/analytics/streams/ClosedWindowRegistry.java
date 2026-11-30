package ma.enset.distributedorders.analytics.streams;

import ma.enset.distributedorders.analytics.model.OrderWindowRow;
import ma.enset.distributedorders.analytics.model.WindowStat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * The last N closed windows, in memory, for the dashboard endpoint.
 *
 * <p>Deliberately not the source of truth. Every window the topology computes is also written to
 * the output topic, and that topic is what survives a restart; this map only saves the REST layer
 * from running a second consumer group to answer "what happened in the last minute". A freshly
 * started instance shows an empty list until its first window closes, which is the honest answer.
 *
 * <p>A window is considered closed once the stream has seen an order belonging to a later window.
 * That is why {@link #current()} is exposed separately: on a quiet system the newest window may
 * still be open for a long time, and hiding it would make the dashboard look broken.
 */
public class ClosedWindowRegistry {

    private final NavigableMap<Long, WindowStat> open = new ConcurrentSkipListMap<>();
    private final NavigableMap<Long, WindowStat> closed = new ConcurrentSkipListMap<>();
    private final long windowMillis;
    private final int keep;

    public ClosedWindowRegistry(long windowMillis, int keepWindows) {
        this.windowMillis = windowMillis;
        this.keep = Math.max(1, keepWindows);
    }

    public void observe(Instant start, Instant end, WindowStat stat) {
        long startMs = start.toEpochMilli();
        open.put(startMs, stat);

        // Everything strictly earlier is finished: tumbling windows never overlap.
        open.headMap(startMs, false).keySet().stream().toList().forEach(older -> {
            WindowStat finalValue = open.remove(older);
            if (finalValue != null) closed.put(older, finalValue);
        });

        while (closed.size() > keep) {
            closed.pollFirstEntry();
        }
    }

    /** Oldest first, so a chart appends rather than reverses. */
    public List<OrderWindowRow> recent() {
        return closed.entrySet().stream()
                .map(e -> row(e.getKey(), e.getValue()))
                .toList();
    }

    public OrderWindowRow current() {
        Map.Entry<Long, WindowStat> newest = open.lastEntry();
        return newest == null ? null : row(newest.getKey(), newest.getValue());
    }

    public Map<String, Object> totals() {
        WindowStat sum = closed.values().stream().reduce(WindowStat.EMPTY, WindowStat::merge);
        return Map.of(
                "closedWindowsHeld", closed.size(),
                "openWindowsTracked", open.size(),
                "ordersInClosedWindows", sum.orderCount(),
                "amountInClosedWindows", sum.totalRounded());
    }

    private OrderWindowRow row(long startMs, WindowStat stat) {
        return OrderWindowRow.of(Instant.ofEpochMilli(startMs),
                Instant.ofEpochMilli(startMs + windowMillis), stat);
    }
}
