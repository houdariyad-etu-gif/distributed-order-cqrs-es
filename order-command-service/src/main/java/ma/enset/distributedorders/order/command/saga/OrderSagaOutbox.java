package ma.enset.distributedorders.order.command.saga;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.json.StandardJson;
import ma.enset.distributedorders.order.command.events.OrderEvent;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.axonframework.config.ProcessingGroup;
import org.axonframework.eventhandling.EventMessage;
import org.axonframework.eventhandling.EventHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The choreography saga: order events become inventory commands.
 *
 * <p>Three triggers, all derived from the order's own event stream, so the workflow is
 * recoverable from history alone:
 * <ul>
 *   <li>{@code OrderPlaced} → hold stock for every line</li>
 *   <li>{@code OrderAbandoned} → release only the lines actually held (compensation)</li>
 *   <li>{@code OrderShipped} → convert holds into a real deduction</li>
 * </ul>
 *
 * <p>The compensation list comes from the event payload rather than being recomputed here.
 * That is deliberate: if a replay ever re-triggers this handler, it replays the same set of
 * lines it released the first time, instead of reading live inventory state that may have
 * moved since.
 *
 * <p>No orchestrator service exists. Nothing knows the whole flow, which is the trade-off of
 * choreography - the workflow lives in this class plus the aggregate, and docs carry the
 * state machine.
 */
@ProcessingGroup("live")
@Component
public class OrderSagaOutbox {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaOutbox.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper = StandardJson.mapper();
    private final String inventoryCommandTopic;

    public OrderSagaOutbox(KafkaTemplate<String, String> kafka,
                           @Value("${app.inventory-command-topic:inventory-commands}") String topic) {
        this.kafka = kafka;
        this.inventoryCommandTopic = topic;
    }

    @EventHandler
    public void on(EventMessage<?> message) {
        switch (message.getPayload()) {
            case OrderEvent.OrderPlacedEvent placed -> reserveAll(placed);
            case OrderEvent.OrderAbandonedEvent abandoned -> releaseAll(abandoned);
            case OrderEvent.OrderShippedEvent shipped -> confirmAll(shipped);
            default -> { /* every other order event is read-only for the saga */ }
        }
    }

    private void reserveAll(OrderEvent.OrderPlacedEvent evt) {
        for (OrderEvent.LineSnapshot line : safe(evt.lines())) {
            dispatch(line.productId(), Map.of(
                    "command", "ReserveStock",
                    "orderId", evt.aggregateId(),
                    "orderLineId", line.orderLineId(),
                    "productId", line.productId(),
                    "quantity", line.quantity(),
                    "requestedBy", "order-saga"));
        }
        log.info("Saga requested stock hold for {} lines of order {}",
                safe(evt.lines()).size(), evt.aggregateId());
    }

    private void releaseAll(OrderEvent.OrderAbandonedEvent evt) {
        for (OrderEvent.LineSnapshot line : safe(evt.linesToRelease())) {
            dispatch(line.productId(), Map.of(
                    "command", "ReleaseStock",
                    "orderId", evt.aggregateId(),
                    "productId", line.productId(),
                    "reason", evt.reason() == null ? "ORDER_ABANDONED" : evt.reason()));
        }
        if (!safe(evt.linesToRelease()).isEmpty()) {
            log.info("Saga compensated {} held lines of abandoned order {}",
                    evt.linesToRelease().size(), evt.aggregateId());
        }
    }

    private void confirmAll(OrderEvent.OrderShippedEvent evt) {
        for (OrderEvent.LineSnapshot line : safe(evt.lines())) {
            dispatch(line.productId(), Map.of(
                    "command", "ConfirmStockDeduction",
                    "orderId", evt.aggregateId(),
                    "productId", line.productId()));
        }
    }

    private void dispatch(String productId, Map<String, Object> command) {
        try {
            // Keyed by productId so all commands touching one product land on one partition
            // and are applied in order; two orders fighting for the same unit then resolve
            // sequentially instead of racing.
            kafka.send(new ProducerRecord<>(inventoryCommandTopic, productId,
                    mapper.writeValueAsString(command)));
        } catch (Exception failure) {
            log.error("Failed to dispatch saga command {} for product {}",
                    command.get("command"), productId, failure);
        }
    }

    private static List<OrderEvent.LineSnapshot> safe(List<OrderEvent.LineSnapshot> lines) {
        return lines == null ? new ArrayList<>() : lines;
    }
}
