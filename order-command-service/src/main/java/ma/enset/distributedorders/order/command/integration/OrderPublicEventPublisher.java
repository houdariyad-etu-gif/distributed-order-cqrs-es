package ma.enset.distributedorders.order.command.integration;

import com.fasterxml.jackson.core.JsonProcessingException;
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

/**
 * Publishes order facts to the two topics that consume them: order-events for the query
 * projection, order-events-analytics for Kafka Streams.
 *
 * <p>Two topics, not one, because they have opposite retention needs — the projection wants
 * the full history to be replayable, the analytics window store would grow without bound on
 * a shared topic and can be rebuilt from order-events anyway.
 *
 * <p>{@code OrderLineReserved} is filtered out: it is a saga progress marker and internal
 * state, not a fact the outside world should depend on.
 */
@ProcessingGroup("live")
@Component
public class OrderPublicEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(OrderPublicEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper = StandardJson.mapper();
    private final String orderTopic;
    private final String analyticsTopic;

    public OrderPublicEventPublisher(
            KafkaTemplate<String, String> kafka,
            @Value("${app.events-topic:order-events}") String orderTopic,
            @Value("${app.analytics-topic:order-events-analytics}") String analyticsTopic) {
        this.kafka = kafka;
        this.orderTopic = orderTopic;
        this.analyticsTopic = analyticsTopic;
    }

    @EventHandler
    public void on(EventMessage<?> message) {
        if (!(message.getPayload() instanceof OrderEvent event)) {
            return;
        }
        if (event instanceof OrderEvent.OrderLineReservedEvent) {
            return;
        }

        Object correlationId = message.getMetaData().get("correlationId");
        EventEnvelope envelope = EventEnvelope.of(
                event.publicType(), "Order", event.aggregateId(),
                correlationId == null ? null : String.valueOf(correlationId),
                "order-command-service",
                event.publicPayload());

        String json;
        try {
            json = mapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            log.error("Could not serialise order event {}", envelope.eventType(), e);
            return;
        }

        kafka.send(new ProducerRecord<>(orderTopic, envelope.key(), json));
        kafka.send(new ProducerRecord<>(analyticsTopic, envelope.key(), json));
    }
}
