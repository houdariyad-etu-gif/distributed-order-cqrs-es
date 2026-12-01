package ma.enset.distributedorders.order.command.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A line of an order, held inside the Order aggregate.
 *
 * <p>Deliberately not an {@code @Entity} and not backed by a table on the command side: it is
 * reconstructed from the event stream like every other field. The {@code reserved} flag is the
 * saga's progress marker, and it lives in the event history rather than in a workflow table -
 * which is what allows a restart to resume from the last event instead of a stale row.
 */
public class OrderLine {

    private final String id;
    private final String productId;
    private final int quantity;
    private final BigDecimal unitPrice;
    private final BigDecimal discount;

    private boolean reserved;
    private boolean released;
    private boolean stockConfirmed;

    public OrderLine(String id, String productId, int quantity,
                     BigDecimal unitPrice, BigDecimal discount) {
        this.id = id;
        this.productId = productId;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.discount = discount;
    }

    public String getId() { return id; }
    public String getProductId() { return productId; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getDiscount() { return discount; }
    public boolean isReserved() { return reserved; }
    public boolean isReleased() { return released; }
    public boolean isStockConfirmed() { return stockConfirmed; }

    public void markReserved() { this.reserved = true; }
    public void markReleased() { this.released = true; }
    public void markStockConfirmed() { this.stockConfirmed = true; }

    /** quantity * unitPrice * (1 - discount/100), the only place a line total is computed. */
    public BigDecimal lineTotal() {
        BigDecimal price = unitPrice == null ? BigDecimal.ZERO : unitPrice;
        BigDecimal disc = discount == null ? BigDecimal.ZERO : discount;
        return BigDecimal.valueOf(quantity)
                .multiply(price)
                .multiply(BigDecimal.ONE.subtract(
                        disc.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)))
                .setScale(2, RoundingMode.HALF_UP);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof OrderLine other)) return false;
        return Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
