package ma.enset.distributedorders.customer.command.events;

import java.time.Instant;
import java.util.Map;

/**
 * Events appended to the Customer stream. These are facts, so they carry no behaviour and
 * are never mutated: an event whose meaning changes breaks every aggregate already replayed
 * from the log.
 *
 * {@link CustomerEvent#asPublicPayload()} is what reaches the public Kafka topic, keeping the
 * mapping from aggregate event to integration event next to the event itself.
 */
public interface CustomerEvent {

    String aggregateId();

    /** Name used on the public topic; must match a constant in EventTypes. */
    String publicType();

    Map<String, Object> publicPayload();

    default Instant occurredAt() {
        return Instant.now();
    }

    record CustomerCreatedEvent(
            String aggregateId, String fullName, String address,
            String email, String phone) implements CustomerEvent {

        @Override public String publicType() { return "CustomerCreated"; }
        @Override public Map<String, Object> publicPayload() {
            return Map.of("customerId", aggregateId, "fullName", nz(fullName),
                    "address", nz(address), "email", nz(email), "phone", nz(phone),
                    "active", true);
        }
    }

    record CustomerEmailUpdatedEvent(String aggregateId, String email) implements CustomerEvent {
        @Override public String publicType() { return "CustomerEmailUpdated"; }
        @Override public Map<String, Object> publicPayload() {
            return Map.of("customerId", aggregateId, "email", nz(email));
        }
    }

    record CustomerAddressUpdatedEvent(String aggregateId, String address) implements CustomerEvent {
        @Override public String publicType() { return "CustomerAddressUpdated"; }
        @Override public Map<String, Object> publicPayload() {
            return Map.of("customerId", aggregateId, "address", nz(address));
        }
    }

    record CustomerPhoneUpdatedEvent(String aggregateId, String phone) implements CustomerEvent {
        @Override public String publicType() { return "CustomerPhoneUpdated"; }
        @Override public Map<String, Object> publicPayload() {
            return Map.of("customerId", aggregateId, "phone", nz(phone));
        }
    }

    record CustomerDeactivatedEvent(String aggregateId, String reason) implements CustomerEvent {
        @Override public String publicType() { return "CustomerDeactivated"; }
        @Override public Map<String, Object> publicPayload() {
            return Map.of("customerId", aggregateId, "active", false, "reason", nz(reason));
        }
    }

    record CustomerReactivatedEvent(String aggregateId) implements CustomerEvent {
        @Override public String publicType() { return "CustomerReactivated"; }
        @Override public Map<String, Object> publicPayload() {
            return Map.of("customerId", aggregateId, "active", true);
        }
    }

    private static String nz(String v) {
        return v == null ? "" : v;
    }
}
