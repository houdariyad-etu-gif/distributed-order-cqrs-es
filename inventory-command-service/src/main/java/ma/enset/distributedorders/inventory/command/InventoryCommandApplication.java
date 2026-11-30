package ma.enset.distributedorders.inventory.command;

import org.axonframework.eventsourcing.eventstore.jpa.DomainEventEntry;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.kafka.annotation.EnableKafka;

/**
 * Write half of Inventory-Service. Also the actor that actually holds or frees stock, which
 * is why the order saga talks to it through Kafka rather than reading its read model.
 */
@SpringBootApplication(scanBasePackages = {
        "ma.enset.distributedorders.inventory.command",
        "ma.enset.distributedorders.common"})
@EntityScan(basePackageClasses = DomainEventEntry.class)
@EnableDiscoveryClient
@EnableKafka
public class InventoryCommandApplication {
    public static void main(String[] args) {
        SpringApplication.run(InventoryCommandApplication.class, args);
    }
}
