package ma.enset.distributedorders.order.query.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.json.StandardJson;
import ma.enset.distributedorders.order.query.projection.ReferenceDataProjectionService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consumes two topics that belong to other bounded contexts. Separate listener ids, so one
 * falling behind never delays the order projection itself.
 */
@Component
public class ReferenceDataConsumer {

    private static final Logger log = LoggerFactory.getLogger(ReferenceDataConsumer.class);

    private final ReferenceDataProjectionService projection;
    private final ObjectMapper mapper = StandardJson.mapper();

    public ReferenceDataConsumer(ReferenceDataProjectionService projection) {
        this.projection = projection;
    }

    @KafkaListener(topics = "${app.customer-events-topic:customer-events}",
                   groupId = "${app.reference-data-group:order-query-reference-data}")
    public void onCustomerRecord(ConsumerRecord<String, String> record, Acknowledgment ack) {
        consume(record, ack, true);
    }

    @KafkaListener(topics = "${app.inventory-events-topic:inventory-events}",
                   groupId = "${app.reference-data-group:order-query-reference-data}")
    public void onInventoryRecord(ConsumerRecord<String, String> record, Acknowledgment ack) {
        consume(record, ack, false);
    }

    private void consume(ConsumerRecord<String, String> record, Acknowledgment ack, boolean customer) {
        try {
            EventEnvelope envelope = mapper.readValue(record.value(), EventEnvelope.class);
            if (customer) projection.applyCustomer(envelope);
            else projection.applyInventory(envelope);
        } catch (Exception failure) {
            // Labels are cosmetic: dropping a malformed one is cheaper than a dead-letter loop.
            log.warn("Skipped reference record {}-{}: {}", record.topic(), record.offset(),
                    failure.getMessage());
        } finally {
            ack.acknowledge();
        }
    }
}
