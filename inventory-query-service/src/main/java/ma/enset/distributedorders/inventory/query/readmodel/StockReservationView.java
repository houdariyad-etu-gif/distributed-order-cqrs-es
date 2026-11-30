package ma.enset.distributedorders.inventory.query.readmodel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One active stock hold, needed because the events report deltas rather than totals.
 *
 * <p>Without this table the read model cannot answer "how much is reserved right now" after a
 * StockReleased: {@code quantityInStock} arrives but the previous hold does not. The
 * projection therefore keeps the holds and derives {@code reservedQuantity} as their sum.
 */
@Entity
@Table(name = "stock_reservations")
public class StockReservationView {

    @Id
    @Column(name = "id", length = 160)
    private String id;

    @Column(name = "order_id", length = 64)
    private String orderId;

    @Column(name = "product_id", length = 64)
    private String productId;

    @Column(name = "quantity")
    private int quantity;

    public static String key(String orderId, String productId) {
        return orderId + "|" + productId;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getProductId() { return productId; }
    public void setProductId(String productId) { this.productId = productId; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
}
