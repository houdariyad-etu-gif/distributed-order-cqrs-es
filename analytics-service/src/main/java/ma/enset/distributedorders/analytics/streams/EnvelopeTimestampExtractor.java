package ma.enset.distributedorders.analytics.streams;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.json.StandardJson;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.streams.processor.TimestampExtractor;

/**
 * Windows are cut on {@code occurredAt} from the event body, not on the broker timestamp.
 *
 * <p>Why it matters here: the publisher writes the Kafka record the moment the aggregate commits,
 * so broker time and business time agree in the happy path. They stop agreeing the first time a
 * consumer falls behind — after a downtime the whole backlog arrives within one second, and with
 * wall-clock extraction every order from yesterday would land in the same 5-second bucket.
 */
public class EnvelopeTimestampExtractor implements TimestampExtractor {

    private static final ObjectMapper MAPPER = StandardJson.mapper();

    @Override
    public long extract(ConsumerRecord<Object, Object> record, long currentStreamTimeMs) {
        Object value = record.value();
        if (value == null) {
            return record.timestamp();
        }
        try {
            JsonNode root = (value instanceof byte[] bytes)
                    ? MAPPER.readTree(bytes)
                    : MAPPER.readTree(String.valueOf(value));
            JsonNode occurredAt = root.get("occurredAt");
            if (occurredAt != null && occurredAt.isTextual()) {
                long parsed = java.time.Instant.parse(occurredAt.asText()).toEpochMilli();
                // Streams rejects a timestamp older than the window already closed; the broker
                // timestamp is the honest fallback for a clock that drifted backwards.
                if (parsed >= currentStreamTimeMs || currentStreamTimeMs <= 0) {
                    return parsed;
                }
            }
        } catch (Exception ignored) {
            // Fall through: an envelope we cannot read should not stop the stream.
        }
        return record.timestamp();
    }
}
