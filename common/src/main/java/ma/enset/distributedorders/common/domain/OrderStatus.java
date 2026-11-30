package ma.enset.distributedorders.common.domain;

/** Lifecycle of an order. Names are part of the event stream, so they are frozen. */
public enum OrderStatus {
    CREATED,
    ACTIVATED,
    ABANDONED,
    IN_PREPARATION,
    SHIPPED,
    DELIVERED;

    public static OrderStatus from(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim().toUpperCase();
        for (OrderStatus st : values()) {
            if (st.name().equals(s)) return st;
        }
        return null;
    }

    /** Stock is physically held from ACTIVATED until SHIPPED confirms the deduction. */
    public boolean holdsReservedStock() {
        return this == ACTIVATED || this == IN_PREPARATION;
    }
}
