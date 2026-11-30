package ma.enset.distributedorders.inventory.query;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.kafka.annotation.EnableKafka;

@SpringBootApplication(scanBasePackages = {
        "ma.enset.distributedorders.inventory.query",
        "ma.enset.distributedorders.common"})
@EnableDiscoveryClient
@EnableKafka
public class InventoryQueryApplication {
    public static void main(String[] args) {
        SpringApplication.run(InventoryQueryApplication.class, args);
    }
}
