package ma.enset.distributedorders.customer.query.readmodel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Denormalised projection of the Customer stream.
 *
 * <p>Wide on purpose: a single row answers every read without joins, and the columns here
 * are chosen by what the UI asks, not by what the aggregate owns. It can be dropped at any
 * time and rebuilt by replaying the topic from offset zero.
 */
@Entity
@Table(name = "customers", indexes = {
        @Index(name = "idx_customers_email", columnList = "email", unique = true),
        @Index(name = "idx_customers_active", columnList = "active")
})
public class CustomerView {

    @Id
    @Column(name = "id", length = 64)
    private String id;

    @Column(name = "full_name", nullable = false, length = 200)
    private String fullName;

    @Column(name = "address", length = 400)
    private String address;

    @Column(name = "email", nullable = false, length = 190)
    private String email;

    @Column(name = "phone", length = 40)
    private String phone;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    /** Denormalised for sorting/pagination; not a foreign key into another database. */
    @Column(name = "created_at")
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    private Instant updatedAt = Instant.now();

    @Column(name = "last_event_id", length = 64)
    private String lastEventId;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public String getLastEventId() { return lastEventId; }
    public void setLastEventId(String lastEventId) { this.lastEventId = lastEventId; }
}
