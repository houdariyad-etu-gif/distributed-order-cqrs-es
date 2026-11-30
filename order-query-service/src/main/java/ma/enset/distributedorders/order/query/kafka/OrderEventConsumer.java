package ma.enset.distributedorders.order.query.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.json.StandardJson;
import ma.enset.distributedorders.order.query.projection.OrderProjectionService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
public class OrderEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventConsumer.class);

    private final OrderProjectionService projection;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper = StandardJson.mapper();

    public OrderEventConsumer(OrderProjectionService projection, KafkaTemplate<String, String> kafka) {
        this.projection = projection;
        this.kafka = kafka;
    }

    @KafkaListener(topics = "${app.events-topic:order-events}",
                   groupId = "${spring.kafka.consumer.group-id:order-query-projector}")
    public void onRecord(ConsumerRecord<String, String> record, Acknowledgment ack) {
        try {
            EventEnvelope envelope = mapper.readValue(record.value(), EventEnvelope.class);
            projection.apply(envelope);
        } catch (Exception failure) {
            log.error("Failed to project order record {}-{}", record.topic(), record.offset(), failure);
            kafka.send(record.topic() + ".DLT", record.key(), record.value());
        } finally {
            // Always acked: a poison message must not pin the partition and stall every
            // later order. The copy on the dead-letter topic is what gets investigated.
            ack.acknowledge();
        }
    }
}
