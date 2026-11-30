package ma.enset.distributedorders.common.event;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The single wire format used on every public Kafka topic.
 *
 * <p>The payload is a loose map rather than a typed class on purpose: a query side must be
 * able to consume an event without having the producer's command-side classes on its
 * classpath, which would recreate the compile-time coupling the split exists to remove.
 * {@code eventType} selects the handler, {@code schemaVersion} lets a consumer accept two
 * shapes of the same event during a rolling upgrade.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record EventEnvelope(
        String eventId,
        String eventType,
        String aggregateType,
        String aggregateId,
        int schemaVersion,
        Instant occurredAt,
        String correlationId,
        String source,
        Map<String, Object> payload
) {

    public static final int CURRENT_SCHEMA = 1;

    public EventEnvelope {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(aggregateId, "aggregateId");
    }

    public static EventEnvelope of(String eventType,
                                   String aggregateType,
                                   String aggregateId,
                                   String correlationId,
                                   String source,
                                   Map<String, Object> payload) {
        return new EventEnvelope(
                UUID.randomUUID().toString(),
                eventType,
                aggregateType,
                aggregateId,
                CURRENT_SCHEMA,
                Instant.now(),
                correlationId == null ? UUID.randomUUID().toString() : correlationId,
                source,
                payload);
    }

    /** Kafka message key: ordering is guaranteed per aggregate, not across aggregates. */
    @JsonIgnore
    public String key() {
        return aggregateId;
    }

    public Map<String, Object> payloadOrEmpty() {
        return payload == null ? Map.of() : payload;
    }

    public String text(String field) {
        Object v = payloadOrEmpty().get(field);
        return v == null ? null : String.valueOf(v);
    }

    public int integer(String field, int fallback) {
        Object v = payloadOrEmpty().get(field);
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public double decimal(String field, double fallback) {
        Object v = payloadOrEmpty().get(field);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    /**
     * Nested collections in the payload, e.g. the {@code lines} array of an order. Jackson
     * materialises them as generic maps, which is fine: the consumer only reads a few keys.
     */
    public List<Map<String, Object>> objects(String field) {
        Object v = payloadOrEmpty().get(field);
        if (!(v instanceof List<?> list)) return List.of();
        List<Map<String, Object>> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> copy = new LinkedHashMap<>();
                map.forEach((k, value) -> copy.put(String.valueOf(k), value));
                out.add(copy);
            }
        }
        return out;
    }

    public boolean bool(String field, boolean fallback) {
        Object v = payloadOrEmpty().get(field);
        if (v instanceof Boolean b) return b;
        if (v instanceof String s && !s.isBlank()) return Boolean.parseBoolean(s);
        return fallback;
    }
}
