package ma.enset.distributedorders.customer.query;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.kafka.annotation.EnableKafka;

/**
 * Read half of Customer-Service. No Axon on the classpath at all — that is the proof the
 * two sides really are independent: this application can be deployed, scaled and restarted
 * without the command side existing.
 */
@SpringBootApplication(scanBasePackages = {
        "ma.enset.distributedorders.customer.query",
        "ma.enset.distributedorders.common"})
@EnableDiscoveryClient
@EnableKafka
public class CustomerQueryApplication {
    public static void main(String[] args) {
        SpringApplication.run(CustomerQueryApplication.class, args);
    }
}
