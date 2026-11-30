package ma.enset.distributedorders.order.query.readmodel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/** Local copy of the product label, fed by {@code inventory-events}. See {@link CustomerCacheView}. */
@Entity
@Table(name = "product_cache")
public class ProductCacheView {

    @Id
    @Column(name = "id", length = 64)
    private String id;

    @Column(name = "name", length = 200)
    private String name;

    @Column(name = "price", precision = 12, scale = 2)
    private BigDecimal price = BigDecimal.ZERO;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
}
