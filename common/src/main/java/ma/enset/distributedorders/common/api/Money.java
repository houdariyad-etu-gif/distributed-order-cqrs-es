package ma.enset.distributedorders.common.api;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Money arithmetic that never silently rounds half-up into a different total. */
public final class Money {

    public static final int SCALE = 2;

    private Money() {}

    public static BigDecimal of(double value) {
        return BigDecimal.valueOf(value).setScale(SCALE, RoundingMode.HALF_UP);
    }

    public static BigDecimal normalize(BigDecimal value) {
        return value == null
                ? BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP)
                : value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    /** lineTotal = quantity * unitPrice * (1 - discountPercent/100) */
    public static BigDecimal lineTotal(int quantity, BigDecimal unitPrice, BigDecimal discountPercent) {
        BigDecimal qty = BigDecimal.valueOf(quantity);
        BigDecimal price = unitPrice == null ? BigDecimal.ZERO : unitPrice;
        BigDecimal discount = discountPercent == null ? BigDecimal.ZERO : discountPercent;
        BigDecimal factor = BigDecimal.ONE.subtract(
                discount.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
        return qty.multiply(price).multiply(factor).setScale(SCALE, RoundingMode.HALF_UP);
    }
}
