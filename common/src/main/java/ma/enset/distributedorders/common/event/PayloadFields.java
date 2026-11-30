package ma.enset.distributedorders.common.event;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * Reads values out of the loose maps that make up an {@link EventEnvelope} payload.
 *
 * <p>Same coercion rules as the envelope accessors, reused for nested entries such as the
 * {@code lines} array an order event carries.
 */
public final class PayloadFields {

    private PayloadFields() {}

    public static String text(Map<String, Object> payload, String field) {
        Object v = payload.get(field);
        return v == null ? null : String.valueOf(v);
    }

    public static int integer(Map<String, Object> payload, String field, int fallback) {
        Object v = payload.get(field);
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

    public static BigDecimal money(Map<String, Object> payload, String field) {
        Object v = payload.get(field);
        BigDecimal value = null;
        if (v instanceof BigDecimal b) value = b;
        else if (v instanceof Number n) value = BigDecimal.valueOf(n.doubleValue());
        else if (v instanceof String s && !s.isBlank()) {
            try {
                value = new BigDecimal(s.trim());
            } catch (NumberFormatException ignored) {
                value = null;
            }
        }
        return value == null ? BigDecimal.ZERO.setScale(2) : value.setScale(2, RoundingMode.HALF_UP);
    }
}
