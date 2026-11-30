package ma.enset.distributedorders.inventory.command.events;

import java.util.HashMap;
import java.util.Map;

/** Facts produced by the Product and Category aggregates. */
public interface InventoryEvent {

    String aggregateId();

    String aggregateType();

    String publicType();

    Map<String, Object> publicPayload();

    // ---------------------------------------------------------------- Category

    record CategoryCreatedEvent(String aggregateId, String name, String description) implements InventoryEvent {
        @Override public String aggregateType() { return "Category"; }
        @Override public String publicType() { return "CategoryCreated"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("categoryId", aggregateId);
            m.put("name", nz(name));
            m.put("description", nz(description));
            return m;
        }
    }

    record CategoryUpdatedEvent(String aggregateId, String name, String description) implements InventoryEvent {
        @Override public String aggregateType() { return "Category"; }
        @Override public String publicType() { return "CategoryUpdated"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("categoryId", aggregateId);
            m.put("name", nz(name));
            m.put("description", nz(description));
            return m;
        }
    }

    // ----------------------------------------------------------------- Product

    record ProductCreatedEvent(String aggregateId, String name, String categoryId,
                               java.math.BigDecimal price, int quantityInStock,
                               String state) implements InventoryEvent {
        @Override public String aggregateType() { return "Product"; }
        @Override public String publicType() { return "ProductCreated"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("productId", aggregateId);
            m.put("name", nz(name));
            m.put("categoryId", nz(categoryId));
            m.put("price", price);
            m.put("quantityInStock", quantityInStock);
            m.put("reservedQuantity", 0);
            m.put("state", nz(state));
            return m;
        }
    }

    record ProductPriceChangedEvent(String aggregateId, java.math.BigDecimal oldPrice,
                                    java.math.BigDecimal newPrice) implements InventoryEvent {
        @Override public String aggregateType() { return "Product"; }
        @Override public String publicType() { return "ProductPriceChanged"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("productId", aggregateId);
            m.put("price", newPrice);
            return m;
        }
    }

    record ProductRestockedEvent(String aggregateId, int added, int newQuantity) implements InventoryEvent {
        @Override public String aggregateType() { return "Product"; }
        @Override public String publicType() { return "ProductRestocked"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("productId", aggregateId);
            m.put("quantityInStock", newQuantity);
            m.put("state", "AVAILABLE");
            return m;
        }
    }

    record ProductStateChangedEvent(String aggregateId, String newState, String reason) implements InventoryEvent {
        @Override public String aggregateType() { return "Product"; }
        @Override public String publicType() { return "ProductStateChanged"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("productId", aggregateId);
            m.put("state", nz(newState));
            m.put("reason", nz(reason));
            return m;
        }
    }

    // ---------------------------------------------------- Saga-facing outcomes

    record StockReservedEvent(String aggregateId, String orderId, String orderLineId,
                              int quantity, int remainingStock) implements InventoryEvent {
        @Override public String aggregateType() { return "Product"; }
        @Override public String publicType() { return "StockReserved"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("productId", aggregateId);
            m.put("orderId", orderId);
            m.put("orderLineId", orderLineId);
            m.put("quantity", quantity);
            m.put("remainingStock", remainingStock);
            return m;
        }
    }

    record StockReservationRejectedEvent(String aggregateId, String orderId, String orderLineId,
                                         int requested, int available, String reason) implements InventoryEvent {
        @Override public String aggregateType() { return "Product"; }
        @Override public String publicType() { return "StockReservationRejected"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("productId", aggregateId);
            m.put("orderId", orderId);
            m.put("orderLineId", orderLineId);
            m.put("requested", requested);
            m.put("available", available);
            m.put("reason", nz(reason));
            return m;
        }
    }

    record StockReleasedEvent(String aggregateId, String orderId, int quantity,
                              int newAvailable) implements InventoryEvent {
        @Override public String aggregateType() { return "Product"; }
        @Override public String publicType() { return "StockReleased"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("productId", aggregateId);
            m.put("orderId", orderId);
            m.put("quantity", quantity);
            m.put("quantityInStock", newAvailable);
            return m;
        }
    }

    record StockDeductedEvent(String aggregateId, String orderId, int quantity,
                              int newQuantity) implements InventoryEvent {
        @Override public String aggregateType() { return "Product"; }
        @Override public String publicType() { return "StockDeducted"; }
        @Override public Map<String, Object> publicPayload() {
            Map<String, Object> m = new HashMap<>();
            m.put("productId", aggregateId);
            m.put("orderId", orderId);
            m.put("quantity", quantity);
            m.put("quantityInStock", newQuantity);
            return m;
        }
    }

    private static String nz(String v) {
        return v == null ? "" : v;
    }
}
