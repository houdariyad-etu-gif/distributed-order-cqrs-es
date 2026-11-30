package ma.enset.distributedorders.order.command.saga;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.event.EventTypes;
import ma.enset.distributedorders.common.json.StandardJson;
import ma.enset.distributedorders.order.command.commands.OrderCommands;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.axonframework.commandhandling.gateway.CommandGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Reads inventory's replies and turns them into commands on the Order aggregate.
 *
 * <p>This is the only place the order side learns anything about stock. The consumer never
 * mutates an order directly: it re-enters through the command bus so every state change is
 * validated by the aggregate and recorded in its event stream. Skipping that and writing the
 * status straight to the read model would leave the event history describing an order that
 * never went through the saga.
 *
 * <p>Consuming the shared inventory-events topic means this group also sees product and
 * category events. That is acceptable here rather than a smell: they are filtered by type at
 * negligible cost, and inventing a separate reservation-only topic would make inventory
 * publish the same fact twice.
 */
@Component
public class InventoryReplyConsumer {

    private static final Logger log = LoggerFactory.getLogger(InventoryReplyConsumer.class);

    private final CommandGateway commands;
    private final ObjectMapper mapper = StandardJson.mapper();

    public InventoryReplyConsumer(CommandGateway commands) {
        this.commands = commands;
    }

    @KafkaListener(topics = "${app.inventory-events-topic:inventory-events}",
                   groupId = "${spring.kafka.consumer.group-id:order-command-saga-orchestrator}")
    public void onRecord(ConsumerRecord<String, String> record, Acknowledgment ack) {
        EventEnvelope envelope;
        try {
            envelope = mapper.readValue(record.value(), EventEnvelope.class);
        } catch (Exception parseFailure) {
            log.error("Unparseable inventory record {}-{}", record.topic(), record.offset(), parseFailure);
            ack.acknowledge();
            return;
        }

        try {
            switch (envelope.eventType()) {
                case EventTypes.STOCK_RESERVED -> commands.send(
                        new OrderCommands.RecordStockReservedCommand(
                                envelope.text("orderId"), envelope.text("orderLineId"),
                                envelope.aggregateId(), envelope.integer("quantity", 0)));
                case EventTypes.STOCK_RESERVATION_REJECTED -> commands.send(
                        new OrderCommands.RecordStockRejectedCommand(
                                envelope.text("orderId"), envelope.text("orderLineId"),
                                envelope.aggregateId(), envelope.text("reason")));
                default -> {
                    // Product and category facts: not the saga's business.
                }
            }
        } catch (Exception dispatchFailure) {
            // An order that no longer exists (abandoned by the timeout sweep) legitimately
            // rejects these. Logging and acknowledging keeps a stale reply from looping.
            log.warn("Could not apply inventory reply {} for order {}: {}",
                    envelope.eventType(), envelope.text("orderId"), dispatchFailure.getMessage());
        } finally {
            ack.acknowledge();
        }
    }
}
