package ma.enset.distributedorders.common.domain;

/** Stock state of a product. Persisted in the event stream as a name, so do not renumber. */
public enum ProductState {
    AVAILABLE,
    OUT_OF_STOCK,
    IN_PRODUCTION,
    DISCONTINUED;

    public static ProductState from(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim().toUpperCase();
        for (ProductState st : values()) {
            if (st.name().equals(s)) return st;
        }
        return null;
    }
}
