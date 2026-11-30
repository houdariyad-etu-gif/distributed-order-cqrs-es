package ma.enset.distributedorders.inventory.command.integration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.json.StandardJson;
import ma.enset.distributedorders.inventory.command.events.InventoryEvent;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.axonframework.config.ProcessingGroup;
import org.axonframework.eventhandling.EventMessage;
import org.axonframework.eventhandling.EventHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Republishes aggregate events as JSON on inventory-events.
 *
 * <p>This topic has three consumers with three different appetites, which is exactly why the
 * integration event exists separately from the Axon stream: the inventory query side wants
 * product facts, the order saga only wants StockReserved / StockReservationRejected, and
 * neither should have to parse the other's noise.
 */
@ProcessingGroup("live")
@Component
public class InventoryPublicEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(InventoryPublicEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper = StandardJson.mapper();
    private final String topic;

    public InventoryPublicEventPublisher(KafkaTemplate<String, String> kafka,
                                         @Value("${app.events-topic:inventory-events}") String topic) {
        this.kafka = kafka;
        this.topic = topic;
    }

    @EventHandler
    public void on(EventMessage<?> message) {
        if (!(message.getPayload() instanceof InventoryEvent event)) {
            return;
        }
        Object correlationId = message.getMetaData().get("correlationId");

        EventEnvelope envelope = EventEnvelope.of(
                event.publicType(),
                event.aggregateType(),
                event.aggregateId(),
                correlationId == null ? null : String.valueOf(correlationId),
                "inventory-command-service",
                event.publicPayload());

        try {
            String json = mapper.writeValueAsString(envelope);
            kafka.send(new ProducerRecord<>(topic, envelope.key(), json))
                    .whenComplete((result, error) -> {
                        if (error != null) {
                            log.error("Failed to publish {} for {}",
                                    envelope.eventType(), envelope.aggregateId(), error);
                        }
                    });
        } catch (JsonProcessingException e) {
            log.error("Could not serialise inventory event {}", envelope.eventType(), e);
        }
    }
}
