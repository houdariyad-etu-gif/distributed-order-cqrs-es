package ma.enset.distributedorders.analytics.serde;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.json.StandardJson;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serde;
import org.apache.kafka.common.serialization.Serializer;

/**
 * Jackson-backed serde for the small POJOs the topology moves around.
 *
 * <p>Kafka Streams ships {@code JsonSerde} since 3.2, but it pins the type into a header and
 * insists on a trusted package. Here every record lives in this artifact, so a plain mapper
 * with a fixed target class is both shorter and impossible to abuse.
 */
public final class JsonSerde<T> implements Serde<T> {

    private static final ObjectMapper MAPPER = StandardJson.mapper();

    private final Class<T> type;

    public JsonSerde(Class<T> type) {
        this.type = type;
    }

    @Override
    public Serializer<T> serializer() {
        return (topic, value) -> {
            if (value == null) return null;
            try {
                return MAPPER.writeValueAsBytes(value);
            } catch (Exception e) {
                throw new IllegalStateException("Cannot serialise " + type.getSimpleName(), e);
            }
        };
    }

    @Override
    public Deserializer<T> deserializer() {
        return (topic, bytes) -> {
            if (bytes == null || bytes.length == 0) return null;
            try {
                return MAPPER.readValue(bytes, type);
            } catch (Exception e) {
                // Returning null lets the topology filter the record out instead of taking the
                // whole stream container down over one malformed message.
                return null;
            }
        };
    }

    public static <T> JsonSerde<T> of(Class<T> type) {
        return new JsonSerde<>(type);
    }
}
