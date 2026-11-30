package ma.enset.distributedorders.analytics.streams;

import ma.enset.distributedorders.analytics.model.OrderWindowRow;
import ma.enset.distributedorders.analytics.model.WindowStat;
import ma.enset.distributedorders.analytics.serde.JsonSerde;
import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.event.EventTypes;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.KTable;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.apache.kafka.streams.kstream.Windowed;
import org.apache.kafka.streams.state.WindowStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

/**
 * Real-time order analytics: how many orders and how much money per tumbling window.
 *
 * <p>Input is the analytics copy of the order facts rather than order-events. Same messages, but
 * the two consumers have opposite retention needs — a state store full of 5-second windows has no
 * business sitting next to the full replayable history the query side keeps.
 *
 * <p>Everything is keyed to one constant so each window holds a single global total. That is the
 * simple shape, and it costs parallelism: with one key all the work lands on one stream task. The
 * change to "per customer" is the selectKey below plus a field on the output record.
 */
@Configuration
public class OrderWindowTopology {

    private static final Logger log = LoggerFactory.getLogger(OrderWindowTopology.class);

    public static final String AGGREGATE_STORE = "order-window-aggregate";
    private static final String GLOBAL_KEY = "all-orders";

    /** How many finished windows the in-memory dashboard view keeps (576 x 5s = 48 minutes). */
    private static final int WINDOWS_KEPT = 576;

    @Bean
    public ClosedWindowRegistry closedWindowRegistry(@Value("${app.window-seconds:5}") long windowSeconds) {
        return new ClosedWindowRegistry(Duration.ofSeconds(windowSeconds).toMillis(), WINDOWS_KEPT);
    }

    @Bean
    public KStream<String, OrderWindowRow> orderWindowStream(
            StreamsBuilder builder,
            ClosedWindowRegistry registry,
            @Value("${app.order-events-topic:order-events-analytics}") String inputTopic,
            @Value("${app.output-topic:analytics-orders-window}") String outputTopic,
            @Value("${app.window-seconds:5}") long windowSeconds) {

        Duration size = Duration.ofSeconds(windowSeconds);
        log.info("Analytics topology: {}s tumbling window on '{}' -> '{}'",
                windowSeconds, inputTopic, outputTopic);

        KStream<String, WindowStat> placed = builder
                .stream(inputTopic, Consumed.<String, EventEnvelope>as("read-order-events")
                        .with(Serdes.String(), JsonSerde.of(EventEnvelope.class))
                        .withTimestampExtractor(new EnvelopeTimestampExtractor()))
                .filter((key, envelope) -> envelope != null
                                && EventTypes.ORDER_PLACED.equals(envelope.eventType()),
                        Named.as("keep-placed-only"))
                .mapValues(envelope -> new WindowStat(1L,
                                BigDecimal.valueOf(envelope.decimal("totalAmount", 0d))),
                        Named.as("to-window-stat"))
                .selectKey((key, stat) -> GLOBAL_KEY, Named.as("globalise"));

        // windowedBy, not windowBy: the rename landed after the kafka-streams version this
        // reactor resolves, and the materialised store has to be handed to reduce.
        KTable<Windowed<String>, WindowStat> windows = placed
                .groupByKey(Grouped.with(Serdes.String(), JsonSerde.of(WindowStat.class)))
                .windowedBy(TimeWindows.ofSizeWithNoGrace(size))
                .reduce(WindowStat::merge,
                        Materialized.<String, WindowStat, WindowStore<Bytes, byte[]>>as(AGGREGATE_STORE)
                                .withKeySerde(Serdes.String())
                                .withValueSerde(JsonSerde.of(WindowStat.class))
                                // Two windows wide: a late record inside the previous window can
                                // still update it, and the changelog stays bounded.
                                .withRetention(size.multipliedBy(2)));

        KStream<String, OrderWindowRow> rows = windows.toStream()
                .peek((windowed, stat) -> registry.observe(
                        Instant.ofEpochMilli(windowed.window().start()),
                        Instant.ofEpochMilli(windowed.window().end()),
                        stat), Named.as("feed-dashboard-view"))
                .map((windowed, stat) -> new KeyValue<>(
                        Long.toString(windowed.window().start()),
                        OrderWindowRow.of(Instant.ofEpochMilli(windowed.window().start()),
                                Instant.ofEpochMilli(windowed.window().end()), stat)),
                        Named.as("to-window-row"));

        // to() is terminal and returns void, so the stream is materialised before writing it.
        rows.to(outputTopic, Produced.as("write-window-rows")
                .with(Serdes.String(), JsonSerde.of(OrderWindowRow.class)));

        return rows;
    }
}
