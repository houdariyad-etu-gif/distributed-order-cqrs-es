package ma.enset.distributedorders.order.command.events;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Facts of the Order aggregate. Also the contract the query side and analytics consume. */
public interface OrderEvent {

    String aggregateId();

    String publicType();

    Map<String, Object> publicPayload();

    /** A line exactly as the aggregate holds it, safe to embed in an event. */
    record LineSnapshot(String orderLineId, String productId, int quantity,
                        BigDecimal unitPrice, BigDecimal discount, BigDecimal lineTotal) {

        public Map<String, Object> toMap() {
            Map<String, Object> m = new HashMap<>();
            m.put("orderLineId", orderLineId);
            m.put("productId", productId);
            m.put("quantity", quantity);
            m.put("unitPrice", unitPrice);
            m.put("discount", discount);
            m.put("lineTotal", lineTotal);
            return m;
        }
    }

    record OrderPlacedEvent(String aggregateId, String customerId, String deliveryAddress,
                            LocalDateTime orderDate, LocalDateTime deliveryDate,
                            List<LineSnapshot> lines, BigDecimal totalAmount) implements OrderEvent {
        @Override public String publicType() { return "OrderPlaced"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("orderId", aggregateId);
            m.put("customerId", nullToEmpty(customerId));
            m.put("deliveryAddress", nullToEmpty(deliveryAddress));
            m.put("orderDate", orderDate == null ? "" : orderDate.toString());
            m.put("deliveryDate", deliveryDate == null ? "" : deliveryDate.toString());
            m.put("totalAmount", totalAmount);
            // The lines ride along: the query side needs them to populate order_lines and
            // the saga needs them to know which products to ask inventory to hold.
            m.put("lines", mapList(lines));
            m.put("status", "CREATED");
            return m;
        }
    }

    /**
     * Progress marker written by the saga for each inventory confirmation. Not published to
     * the public topic: it exists so the aggregate can remember which lines are covered,
     * which is what makes the ACTIVATED decision replayable.
     */
    record OrderLineReservedEvent(String aggregateId, String orderLineId,
                                  String productId) implements OrderEvent {
        @Override public String publicType() { return "OrderLineReserved"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("orderId", aggregateId);
            m.put("orderLineId", orderLineId);
            m.put("productId", productId);
            return m;
        }
    }

    record OrderActivatedEvent(String aggregateId, String customerId, BigDecimal totalAmount,
                               int lineCount) implements OrderEvent {
        @Override public String publicType() { return "OrderActivated"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("orderId", aggregateId);
            m.put("customerId", nullToEmpty(customerId));
            m.put("totalAmount", totalAmount);
            m.put("lineCount", lineCount);
            m.put("status", "ACTIVATED");
            return m;
        }
    }

    record OrderAbandonedEvent(String aggregateId, String customerId, String reason,
                               List<LineSnapshot> linesToRelease) implements OrderEvent {
        @Override public String publicType() { return "OrderAbandoned"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("orderId", aggregateId);
            m.put("customerId", nullToEmpty(customerId));
            m.put("reason", nullToEmpty(reason));
            m.put("status", "ABANDONED");
            m.put("lines", mapList(linesToRelease));
            return m;
        }
    }

    record OrderInPreparationEvent(String aggregateId, String customerId) implements OrderEvent {
        @Override public String publicType() { return "OrderInPreparation"; }
        @Override public Map<String, Object> publicPayload() {
            return Map.of("orderId", aggregateId, "status", "IN_PREPARATION");
        }
    }

    /** Carries the lines so the saga can confirm the stock deduction on the far side. */
    record OrderShippedEvent(String aggregateId, String customerId,
                            List<LineSnapshot> lines) implements OrderEvent {
        @Override public String publicType() { return "OrderShipped"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("orderId", aggregateId);
            m.put("customerId", nullToEmpty(customerId));
            m.put("status", "SHIPPED");
            m.put("lines", mapList(lines));
            return m;
        }
    }

    record OrderDeliveredEvent(String aggregateId, String customerId,
                              LocalDateTime deliveredAt) implements OrderEvent {
        @Override public String publicType() { return "OrderDelivered"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("orderId", aggregateId);
            m.put("customerId", nullToEmpty(customerId));
            m.put("status", "DELIVERED");
            m.put("deliveredAt", deliveredAt == null ? "" : deliveredAt.toString());
            return m;
        }
    }

    default Map<String, Object> base() {
        Map<String, Object> m = new HashMap<>();
        m.put("orderId", aggregateId());
        return m;
    }

    static List<Map<String, Object>> mapList(List<LineSnapshot> lines) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (lines != null) {
            lines.forEach(l -> out.add(l.toMap()));
        }
        return out;
    }

    static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }
}
