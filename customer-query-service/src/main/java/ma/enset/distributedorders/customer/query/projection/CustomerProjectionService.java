package ma.enset.distributedorders.customer.query.projection;

import ma.enset.distributedorders.common.event.EventEnvelope;
import ma.enset.distributedorders.common.event.EventTypes;
import ma.enset.distributedorders.customer.query.readmodel.CustomerView;
import ma.enset.distributedorders.customer.query.readmodel.CustomerViewRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Turns public events into rows.
 *
 * <p>Every branch is an UPSERT keyed by the aggregate id, never an INSERT. Kafka gives
 * at-least-once delivery, so the same event legitimately arrives twice after a rebalance;
 * an INSERT would throw a constraint violation and poison the partition. Idempotency is not
 * an optimisation here, it is what makes the consumer survivable.
 */
@Service
public class CustomerProjectionService {

    private static final Logger log = LoggerFactory.getLogger(CustomerProjectionService.class);

    private final CustomerViewRepository repository;

    public CustomerProjectionService(CustomerViewRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void apply(EventEnvelope envelope) {
        switch (envelope.eventType()) {
            case EventTypes.CUSTOMER_CREATED -> create(envelope);
            case EventTypes.CUSTOMER_EMAIL_UPDATED -> update(envelope, "email");
            case EventTypes.CUSTOMER_ADDRESS_UPDATED -> update(envelope, "address");
            case EventTypes.CUSTOMER_PHONE_UPDATED -> update(envelope, "phone");
            case EventTypes.CUSTOMER_DEACTIVATED -> setActive(envelope, false);
            case EventTypes.CUSTOMER_REACTIVATED -> setActive(envelope, true);
            default -> log.debug("Ignoring unknown customer event type '{}'", envelope.eventType());
        }
    }

    private void create(EventEnvelope envelope) {
        CustomerView view = repository.findById(envelope.aggregateId()).orElseGet(CustomerView::new);
        view.setId(envelope.aggregateId());
        view.setFullName(envelope.text("fullName"));
        view.setAddress(envelope.text("address"));
        view.setEmail(envelope.text("email"));
        view.setPhone(envelope.text("phone"));
        view.setActive(envelope.bool("active", true));
        touch(view, envelope);
        repository.save(view);
        log.info("Projected CustomerCreated for {}", envelope.aggregateId());
    }

    private void update(EventEnvelope envelope, String field) {
        repository.findById(envelope.aggregateId()).ifPresentOrElse(view -> {
            switch (field) {
                case "email" -> view.setEmail(envelope.text("email"));
                case "address" -> view.setAddress(envelope.text("address"));
                case "phone" -> view.setPhone(envelope.text("phone"));
                default -> log.warn("Unknown customer field '{}'", field);
            }
            touch(view, envelope);
            repository.save(view);
            log.info("Projected {} for {}", envelope.eventType(), envelope.aggregateId());
        }, () -> log.warn("Received {} for unknown customer {}; projection may be behind",
                envelope.eventType(), envelope.aggregateId()));
    }

    private void setActive(EventEnvelope envelope, boolean active) {
        repository.findById(envelope.aggregateId()).ifPresentOrElse(view -> {
            view.setActive(active);
            touch(view, envelope);
            repository.save(view);
            log.info("Projected Customer{} for {}", active ? "Reactivated" : "Deactivated",
                    envelope.aggregateId());
        }, () -> log.warn("Received {} for unknown customer {}",
                envelope.eventType(), envelope.aggregateId()));
    }

    private void touch(CustomerView view, EventEnvelope envelope) {
        view.setUpdatedAt(Instant.now());
        view.setLastEventId(envelope.eventId());
    }
}
