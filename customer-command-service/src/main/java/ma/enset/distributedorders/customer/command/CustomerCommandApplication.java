package ma.enset.distributedorders.customer.command;

import org.axonframework.eventsourcing.eventstore.jpa.DomainEventEntry;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * Write half of Customer-Service. Owns the Customer aggregate: Axon appends each event to
 * this service's own MySQL and replays them to rebuild aggregate state, and the Kafka
 * extension replicates the same stream to a topic for the other contexts to consume.
 * It exposes no read endpoint: a GET against this service would be a query, which belongs
 * to customer-query-service.
 *
 * <p>{@link DomainEventEntry} is Axon's JPA entity for the event log; Hibernate only creates
 * and manages that table if it is part of the scanned units, which is what the entity scan
 * below buys. Without it the event store fails on the first append.
 */
@SpringBootApplication(scanBasePackages = {
        "ma.enset.distributedorders.customer.command",
        "ma.enset.distributedorders.common"})
@EntityScan(basePackageClasses = DomainEventEntry.class)
@EnableDiscoveryClient
public class CustomerCommandApplication {
    public static void main(String[] args) {
        SpringApplication.run(CustomerCommandApplication.class, args);
    }
}
