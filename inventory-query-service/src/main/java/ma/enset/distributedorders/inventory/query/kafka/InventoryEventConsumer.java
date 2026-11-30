package ma.enset.distributedorders.inventory.query.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.json.StandardJson;
import ma.enset.distributedorders.inventory.query.projection.InventoryProjectionService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
public class InventoryEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(InventoryEventConsumer.class);

    private final InventoryProjectionService projection;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper = StandardJson.mapper();

    public InventoryEventConsumer(InventoryProjectionService projection, KafkaTemplate<String, String> kafka) {
        this.projection = projection;
        this.kafka = kafka;
    }

    @KafkaListener(topics = "${app.events-topic:inventory-events}",
                   groupId = "${spring.kafka.consumer.group-id:inventory-query-projector}")
    public void onRecord(ConsumerRecord<String, String> record, Acknowledgment ack) {
        try {
            EventEnvelope envelope = mapper.readValue(record.value(), EventEnvelope.class);
            projection.apply(envelope);
        } catch (Exception failure) {
            log.error("Failed to project inventory record {}-{}", record.topic(), record.offset(), failure);
            kafka.send(record.topic() + ".DLT", record.key(), record.value());
        } finally {
            ack.acknowledge();
        }
    }
}
