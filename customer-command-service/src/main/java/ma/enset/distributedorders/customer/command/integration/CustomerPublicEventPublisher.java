package ma.enset.distributedorders.customer.command.integration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.json.StandardJson;
import ma.enset.distributedorders.customer.command.events.CustomerEvent;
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
 * Bridges the private Axon stream to the public integration topic.
 *
 * <p>{@code @EventHandler} rather than {@code @EventSourcingHandler}: this fires on live
 * dispatch only, so replaying an aggregate to rebuild its state does not re-publish stale
 * events downstream. That distinction is the whole reason two handler annotations exist.
 *
 * <p>Known trade-off, stated in the report: the event is written to the Axon topic and to
 * the public topic in one flow, which is a dual write. The production fix is a transactional
 * outbox; for a 4-hour exam the simpler path is chosen and the gap is documented instead of
 * papered over.
 */
@ProcessingGroup("live")
@Component
public class CustomerPublicEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(CustomerPublicEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper = StandardJson.mapper();
    private final String topic;

    public CustomerPublicEventPublisher(KafkaTemplate<String, String> kafka,
                                        @Value("${app.events-topic:customer-events}") String topic) {
        this.kafka = kafka;
        this.topic = topic;
    }

    @EventHandler
    public void on(EventMessage<?> message) {
        Object payload = message.getPayload();
        if (!(payload instanceof CustomerEvent event)) {
            // Aggregate events we do not advertise are ignored, not an error: a new
            // internal event must never stop the command side from committing.
            return;
        }

        EventEnvelope envelope = EventEnvelope.of(
                event.publicType(),
                "Customer",
                event.aggregateId(),
                message.getMetaData().get("correlationId") == null
                        ? null : String.valueOf(message.getMetaData().get("correlationId")),
                "customer-command-service",
                event.publicPayload());

        send(envelope);
    }

    private void send(EventEnvelope envelope) {
        try {
            String json = mapper.writeValueAsString(envelope);
            kafka.send(new ProducerRecord<>(topic, envelope.key(), json))
                    .whenComplete((result, error) -> {
                        if (error != null) {
                            log.error("Failed to publish {} for {}", envelope.eventType(),
                                    envelope.aggregateId(), error);
                        } else {
                            log.debug("Published {} for {} at offset {}", envelope.eventType(),
                                    envelope.aggregateId(),
                                    result.getRecordMetadata().offset());
                        }
                    });
        } catch (JsonProcessingException e) {
            log.error("Could not serialise event {}", envelope.eventType(), e);
        }
    }
}
