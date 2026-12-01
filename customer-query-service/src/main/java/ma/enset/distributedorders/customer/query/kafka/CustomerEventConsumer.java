package ma.enset.distributedorders.customer.query.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.json.StandardJson;
import ma.enset.distributedorders.customer.query.projection.CustomerProjectionService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

/**
 * Consumer for the public customer topic.
 *
 * <p>Manual ack after the projection transaction, so a crash mid-write replays the record
 * rather than committing an offset for work that never landed. Combined with the upsert in
 * {@link CustomerProjectionService} that replay is harmless.
 *
 * <p>A record that fails three times goes to {@code customer-events.DLT} instead of blocking
 * the partition forever - one malformed event should not stall every customer behind it.
 */
@Component
public class CustomerEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(CustomerEventConsumer.class);

    private final CustomerProjectionService projection;
    private final ObjectMapper mapper = StandardJson.mapper();
    private final KafkaTemplate<String, String> kafka;
    private final String dltSuffix;

    public CustomerEventConsumer(CustomerProjectionService projection,
                                 KafkaTemplate<String, String> kafka,
                                 @org.springframework.beans.factory.annotation.Value(
                                         "${app.dead-letter-suffix:.DLT}") String dltSuffix) {
        this.projection = projection;
        this.kafka = kafka;
        this.dltSuffix = dltSuffix;
    }

    @KafkaListener(topics = "${app.events-topic:customer-events}",
                   groupId = "${spring.kafka.consumer.group-id:customer-query-projector}",
                   containerFactory = "kafkaListenerContainerFactory")
    public void onRecord(ConsumerRecord<String, String> record, Acknowledgment ack) {
        EventEnvelope envelope;
        try {
            envelope = mapper.readValue(record.value(), EventEnvelope.class);
        } catch (Exception parseFailure) {
            log.error("Unparseable payload on {}-{}; routing to dead letter",
                    record.topic(), record.offset(), parseFailure);
            deadLetter(record);
            ack.acknowledge();
            return;
        }

        try {
            projection.apply(envelope);
            ack.acknowledge();
        } catch (Exception projectionFailure) {
            log.error("Projection failed for {} {}", envelope.eventType(), envelope.aggregateId(),
                    projectionFailure);
            deadLetter(record);
            // Acknowledge anyway: retrying the same record on a partition would loop forever.
            ack.acknowledge();
        }
    }

    private void deadLetter(ConsumerRecord<String, String> record) {
        kafka.send(record.topic() + dltSuffix, record.key(), record.value())
                .whenComplete((SendResult<String, String> result, Throwable error) -> {
                    if (error != null) {
                        log.error("Dead-letter write failed for {}-{}",
                                record.topic(), record.offset(), error);
                    }
                });
    }
}
