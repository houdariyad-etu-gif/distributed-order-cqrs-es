package ma.enset.distributedorders.inventory.command.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.json.StandardJson;
import ma.enset.distributedorders.inventory.command.commands.InventoryCommands;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.axonframework.commandhandling.gateway.CommandGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Receives stock commands that the order saga publishes on Kafka instead of calling us over
 * HTTP. That is what keeps the two services decoupled: inventory does not know the order
 * service exists, and a restart on either side does not strand an in-flight request.
 *
 * <p>The wire form is a command, but delivery is at-least-once, so the aggregate's
 * reservation key - not this class - is what guarantees a redelivered request holds stock once.
 */
@Component
public class StockCommandConsumer {

    private static final Logger log = LoggerFactory.getLogger(StockCommandConsumer.class);

    private final CommandGateway commands;
    private final ObjectMapper mapper = StandardJson.mapper();

    public StockCommandConsumer(CommandGateway commands) {
        this.commands = commands;
    }

    @KafkaListener(topics = "${app.command-topic:inventory-commands}",
                   groupId = "${spring.kafka.consumer.group-id:inventory-command-side}")
    public void onCommand(ConsumerRecord<String, String> record, Acknowledgment ack) {
        Map<String, Object> body;
        try {
            body = mapper.readValue(record.value(), Map.class);
        } catch (Exception parseFailure) {
            log.error("Unparseable stock command on {}-{}, dropping",
                    record.topic(), record.offset(), parseFailure);
            ack.acknowledge();
            return;
        }

        String type = String.valueOf(body.getOrDefault("command", ""));
        try {
            switch (type) {
                case "ReserveStock" -> commands.send(new InventoryCommands.ReserveStockCommand(
                        str(body, "productId"), str(body, "orderId"), str(body, "orderLineId"),
                        intOf(body.get("quantity")), str(body, "requestedBy")));
                case "ReleaseStock" -> commands.send(new InventoryCommands.ReleaseStockCommand(
                        str(body, "productId"), str(body, "orderId"), str(body, "reason")));
                case "ConfirmStockDeduction" -> commands.send(
                        new InventoryCommands.ConfirmStockDeductionCommand(
                                str(body, "productId"), str(body, "orderId")));
                default -> log.warn("Unknown stock command '{}' ignored", type);
            }
        } catch (Exception dispatchFailure) {
            log.error("Failed to dispatch stock command '{}' for product {}",
                    type, body.get("productId"), dispatchFailure);
        } finally {
            // Acknowledged even on failure: the aggregate is idempotent, and re-throwing
            // would stall the partition on a command that will fail identically forever.
            ack.acknowledge();
        }
    }

    private static String str(Map<String, Object> map, String key) {
        Object v = map.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    private static int intOf(Object v) {
        if (v instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
