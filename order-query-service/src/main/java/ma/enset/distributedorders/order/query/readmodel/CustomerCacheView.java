package ma.enset.distributedorders.order.query.readmodel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Local copy of the customer identity, fed by {@code customer-events}.
 *
 * <p>The order read model needs a name to display but must not call Customer-Service: that
 * would re-couple at runtime the two contexts the event bus just decoupled. A stale name here
 * is acceptable, a failed page load is not.
 */
@Entity
@Table(name = "customer_cache")
public class CustomerCacheView {

    @Id
    @Column(name = "id", length = 64)
    private String id;

    @Column(name = "name", length = 200)
    private String name;

    @Column(name = "email", length = 200)
    private String email;

    @Column(name = "phone", length = 40)
    private String phone;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
}
