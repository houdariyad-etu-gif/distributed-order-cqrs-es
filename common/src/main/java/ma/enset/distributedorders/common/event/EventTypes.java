package ma.enset.distributedorders.common.event;

/** Names of every event published on a public topic. Referenced by both producers and consumers. */
public final class EventTypes {

    private EventTypes() {}

    // customer-events
    public static final String CUSTOMER_CREATED = "CustomerCreated";
    public static final String CUSTOMER_EMAIL_UPDATED = "CustomerEmailUpdated";
    public static final String CUSTOMER_ADDRESS_UPDATED = "CustomerAddressUpdated";
    public static final String CUSTOMER_PHONE_UPDATED = "CustomerPhoneUpdated";
    public static final String CUSTOMER_DEACTIVATED = "CustomerDeactivated";
    public static final String CUSTOMER_REACTIVATED = "CustomerReactivated";

    // inventory-events
    public static final String CATEGORY_CREATED = "CategoryCreated";
    public static final String CATEGORY_UPDATED = "CategoryUpdated";
    public static final String PRODUCT_CREATED = "ProductCreated";
    public static final String PRODUCT_PRICE_CHANGED = "ProductPriceChanged";
    public static final String PRODUCT_STATE_CHANGED = "ProductStateChanged";
    public static final String PRODUCT_RESTOCKED = "ProductRestocked";
    public static final String STOCK_RESERVED = "StockReserved";
    public static final String STOCK_RESERVATION_REJECTED = "StockReservationRejected";
    public static final String STOCK_RELEASED = "StockReleased";
    public static final String STOCK_DEDUCTED = "StockDeducted";

    // order-events
    public static final String ORDER_PLACED = "OrderPlaced";
    public static final String ORDER_ACTIVATED = "OrderActivated";
    public static final String ORDER_ABANDONED = "OrderAbandoned";
    public static final String ORDER_IN_PREPARATION = "OrderInPreparation";
    public static final String ORDER_SHIPPED = "OrderShipped";
    public static final String ORDER_DELIVERED = "OrderDelivered";
    public static final String ORDER_LINE_ADDED = "OrderLineAdded";
}
