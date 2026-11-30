package ma.enset.distributedorders.order.command;

import org.axonframework.eventsourcing.eventstore.jpa.DomainEventEntry;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Write half of Order-Service, and the home of the saga.
 *
 * <p>Scheduling is enabled for the timeout sweep: an order stuck in CREATED because an
 * inventory reply was lost would otherwise hold its reservations forever.
 */
@SpringBootApplication(scanBasePackages = {
        "ma.enset.distributedorders.order.command",
        "ma.enset.distributedorders.common"})
@EntityScan(basePackageClasses = DomainEventEntry.class)
@EnableDiscoveryClient
@EnableKafka
@EnableScheduling
public class OrderCommandApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrderCommandApplication.class, args);
    }
}
