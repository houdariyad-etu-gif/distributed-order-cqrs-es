package ma.enset.distributedorders.order.query.projection;

import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.event.EventTypes;
import ma.enset.distributedorders.common.event.PayloadFields;
import ma.enset.distributedorders.order.query.readmodel.CustomerCacheRepository;
import ma.enset.distributedorders.order.query.readmodel.CustomerCacheView;
import ma.enset.distributedorders.order.query.readmodel.OrderLineView;
import ma.enset.distributedorders.order.query.readmodel.OrderLineViewRepository;
import ma.enset.distributedorders.order.query.readmodel.OrderView;
import ma.enset.distributedorders.order.query.readmodel.OrderViewRepository;
import ma.enset.distributedorders.order.query.readmodel.ProductCacheRepository;
import ma.enset.distributedorders.order.query.readmodel.ProductCacheView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Rebuilds the order read model from {@code order-events}.
 *
 * <p>Every branch is an upsert keyed by the aggregate id, which is what makes the projection
 * safe under Kafka's at-least-once delivery: the topic is compacted by nothing and a rebalance
 * re-reads a message, so applying OrderPlaced twice must land the same rows.
 */
@Service
public class OrderProjectionService {

    private static final Logger log = LoggerFactory.getLogger(OrderProjectionService.class);

    private final OrderViewRepository orders;
    private final OrderLineViewRepository lines;
    private final CustomerCacheRepository customers;

    public OrderProjectionService(OrderViewRepository orders,
                                  OrderLineViewRepository lines,
                                  CustomerCacheRepository customers) {
        this.orders = orders;
        this.lines = lines;
        this.customers = customers;
    }

    @Transactional
    public void apply(EventEnvelope envelope) {
        switch (envelope.eventType()) {
            case EventTypes.ORDER_PLACED -> place(envelope);
            case EventTypes.ORDER_ACTIVATED -> move(envelope, "ACTIVATED");
            case EventTypes.ORDER_IN_PREPARATION -> move(envelope, "IN_PREPARATION");
            case EventTypes.ORDER_SHIPPED -> move(envelope, "SHIPPED");
            case EventTypes.ORDER_DELIVERED -> deliver(envelope);
            case EventTypes.ORDER_ABANDONED -> abandon(envelope);
            default -> log.debug("Ignoring order event '{}'", envelope.eventType());
        }
    }

    private void place(EventEnvelope e) {
        String orderId = e.aggregateId();
        OrderView order = orders.findById(orderId).orElseGet(OrderView::new);
        order.setId(orderId);
        order.setCustomerId(e.text("customerId"));
        order.setCustomerName(customerName(order.getCustomerId()));
        order.setDeliveryAddress(e.text("deliveryAddress"));
        order.setOrderDate(dateTime(e.text("orderDate")));
        order.setDeliveryDate(dateTime(e.text("deliveryDate")));
        order.setTotalAmount(PayloadFields.money(e.payloadOrEmpty(), "totalAmount"));
        order.setStatus(orNull(e.text("status"), "CREATED"));
        order.setFailureReason(null);

        List<Map<String, Object>> payloadLines = e.objects("lines");
        order.setLineCount(payloadLines.size());
        orders.save(order);

        // Replace, never merge: the event carries the whole line set, so this is the one
        // authoritative statement about the order's content at the moment it was placed.
        lines.deleteAllForOrder(orderId);
        for (Map<String, Object> raw : payloadLines) {
            OrderLineView line = new OrderLineView();
            line.setId(OrderLineView.key(orderId, PayloadFields.text(raw, "orderLineId")));
            line.setOrderId(orderId);
            line.setProductId(PayloadFields.text(raw, "productId"));
            line.setQuantity(PayloadFields.integer(raw, "quantity", 0));
            line.setUnitPrice(PayloadFields.money(raw, "unitPrice"));
            line.setDiscount(PayloadFields.money(raw, "discount"));
            line.setLineTotal(PayloadFields.money(raw, "lineTotal"));
            lines.save(line);
        }
        log.info("Projected OrderPlaced {} with {} line(s)", orderId, payloadLines.size());
    }

    private void move(EventEnvelope e, String status) {
        orders.findById(e.aggregateId()).ifPresent(o -> {
            o.setStatus(status);
            touch(o);
            orders.save(o);
        });
    }

    private void deliver(EventEnvelope e) {
        orders.findById(e.aggregateId()).ifPresent(o -> {
            o.setStatus("DELIVERED");
            o.setDeliveredAt(dateTime(e.text("deliveredAt")));
            touch(o);
            orders.save(o);
        });
    }

    private void abandon(EventEnvelope e) {
        orders.findById(e.aggregateId()).ifPresent(o -> {
            o.setStatus("ABANDONED");
            o.setFailureReason(e.text("reason"));
            touch(o);
            orders.save(o);
        });
    }

    private String customerName(String customerId) {
        if (customerId == null || customerId.isBlank()) return null;
        return customers.findById(customerId).map(CustomerCacheView::getName).orElse(null);
    }

    private void touch(OrderView view) {
        view.setUpdatedAt(Instant.now());
    }

    /** Event dates are ISO-8601 strings; an unparseable one degrades to null, not a dead letter. */
    private static LocalDateTime dateTime(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDateTime.parse(raw.trim());
        } catch (RuntimeException ignored) {
            try {
                return Instant.parse(raw.trim()).atZone(java.time.ZoneOffset.UTC).toLocalDateTime();
            } catch (RuntimeException stillBad) {
                return null;
            }
        }
    }

    private static String orNull(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
