package ma.enset.distributedorders.inventory.command.domain;

import ma.enset.distributedorders.common.domain.ProductState;
import ma.enset.distributedorders.inventory.command.commands.InventoryCommands;
import ma.enset.distributedorders.inventory.command.events.InventoryEvent;
import org.axonframework.commandhandling.CommandHandler;
import org.axonframework.eventsourcing.EventSourcingHandler;
import org.axonframework.modelling.command.AggregateIdentifier;
import org.axonframework.spring.stereotype.Aggregate;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.axonframework.modelling.command.AggregateLifecycle.apply;

/**
 * Event-sourced Product. Stock is split into two numbers, and that split is the whole point:
 *
 * <pre>
 *   quantityInStock  physically present in the warehouse
 *   reservations     held by orders that have not shipped yet
 *   available      = quantityInStock - sum(reservations)
 * </pre>
 *
 * <p>Selling from {@code quantityInStock} directly would let two concurrent orders each see
 * the same units. Holding a reservation keeps the physical count honest while preventing
 * overselling.
 *
 * <p>{@code reservations} is keyed by {@code orderId|orderLineId}. That key is also what makes
 * the command idempotent: Kafka re-delivers, and without the guard a replayed ReserveStock
 * would hold the same units twice and quietly shrink available stock.
 */
@Aggregate
public class ProductAggregate {

    @AggregateIdentifier
    private String productId;

    private String name;
    private String categoryId;
    private BigDecimal price;
    private int quantityInStock;
    private ProductState state;
    private final Map<String, Integer> reservations = new HashMap<>();

    protected ProductAggregate() {
    }

    @CommandHandler
    public ProductAggregate(InventoryCommands.CreateProductCommand cmd) {
        if (cmd.name() == null || cmd.name().isBlank()) {
            throw new IllegalArgumentException("Product name is required");
        }
        if (cmd.price() == null || cmd.price().signum() < 0) {
            throw new IllegalArgumentException("Product price must be zero or positive");
        }
        ProductState initial = cmd.state() != null ? cmd.state()
                : (cmd.quantityInStock() > 0 ? ProductState.AVAILABLE : ProductState.OUT_OF_STOCK);

        apply(new InventoryEvent.ProductCreatedEvent(
                cmd.productId(), cmd.name(), cmd.categoryId(),
                cmd.price(), cmd.quantityInStock(), initial.name()));
    }

    @CommandHandler
    public void handle(InventoryCommands.ChangeProductPriceCommand cmd) {
        if (cmd.newPrice() == null || cmd.newPrice().signum() <= 0) {
            throw new IllegalArgumentException("New price must be strictly positive");
        }
        apply(new InventoryEvent.ProductPriceChangedEvent(productId, price, cmd.newPrice()));
    }

    @CommandHandler
    public void handle(InventoryCommands.RestockProductCommand cmd) {
        if (cmd.addedQuantity() <= 0) {
            throw new IllegalArgumentException("Restock quantity must be positive");
        }
        apply(new InventoryEvent.ProductRestockedEvent(
                productId, cmd.addedQuantity(), quantityInStock + cmd.addedQuantity()));
    }

    @CommandHandler
    public void handle(InventoryCommands.ChangeProductStateCommand cmd) {
        if (cmd.newState() == null) {
            throw new IllegalArgumentException("New state is required");
        }
        if (cmd.newState() == state) {
            return;
        }
        apply(new InventoryEvent.ProductStateChangedEvent(
                productId, cmd.newState().name(), cmd.reason()));
    }

    @CommandHandler
    public void handle(InventoryCommands.ReserveStockCommand cmd) {
        String key = reservationKey(cmd.orderId(), cmd.orderLineId());
        int alreadyHeld = reservations.getOrDefault(key, 0);

        if (alreadyHeld >= cmd.quantity()) {
            // Duplicate delivery of a request we already satisfied. Re-applying would be a
            // silent double-hold, so this returns without an event.
            return;
        }

        if (state == ProductState.DISCONTINUED) {
            apply(new InventoryEvent.StockReservationRejectedEvent(
                    productId, cmd.orderId(), cmd.orderLineId(), cmd.quantity(), available(),
                    "PRODUCT_DISCONTINUED"));
            return;
        }

        int toHold = cmd.quantity() - alreadyHeld;
        if (available() < toHold) {
            apply(new InventoryEvent.StockReservationRejectedEvent(
                    productId, cmd.orderId(), cmd.orderLineId(), cmd.quantity(), available(),
                    "INSUFFICIENT_STOCK"));
            return;
        }

        apply(new InventoryEvent.StockReservedEvent(
                productId, cmd.orderId(), cmd.orderLineId(), cmd.quantity(),
                available() - toHold));
    }

    @CommandHandler
    public void handle(InventoryCommands.ReleaseStockCommand cmd) {
        int held = heldByOrder(cmd.orderId());
        if (held == 0) {
            return;
        }
        apply(new InventoryEvent.StockReleasedEvent(
                productId, cmd.orderId(), held, quantityInStock));
    }

    @CommandHandler
    public void handle(InventoryCommands.ConfirmStockDeductionCommand cmd) {
        int held = heldByOrder(cmd.orderId());
        if (held == 0) {
            return;
        }
        apply(new InventoryEvent.StockDeductedEvent(
                productId, cmd.orderId(), held, quantityInStock - held));
    }

    private int available() {
        return quantityInStock - reservations.values().stream().mapToInt(Integer::intValue).sum();
    }

    private int heldByOrder(String orderId) {
        return reservations.entrySet().stream()
                .filter(e -> e.getKey().startsWith(orderId + "|"))
                .mapToInt(Map.Entry::getValue)
                .sum();
    }

    private static String reservationKey(String orderId, String orderLineId) {
        return orderId + "|" + orderLineId;
    }

    // ------------------------------------------------------- replay of history

    @EventSourcingHandler
    public void on(InventoryEvent.ProductCreatedEvent evt) {
        this.productId = evt.aggregateId();
        this.name = evt.name();
        this.categoryId = evt.categoryId();
        this.price = evt.price();
        this.quantityInStock = evt.quantityInStock();
        this.state = ProductState.from(evt.state());
    }

    @EventSourcingHandler
    public void on(InventoryEvent.ProductPriceChangedEvent evt) {
        this.price = evt.newPrice();
    }

    @EventSourcingHandler
    public void on(InventoryEvent.ProductRestockedEvent evt) {
        this.quantityInStock = evt.newQuantity();
        if (this.state == ProductState.OUT_OF_STOCK && evt.newQuantity() > 0) {
            this.state = ProductState.AVAILABLE;
        }
    }

    @EventSourcingHandler
    public void on(InventoryEvent.ProductStateChangedEvent evt) {
        this.state = ProductState.from(evt.newState());
    }

    @EventSourcingHandler
    public void on(InventoryEvent.StockReservedEvent evt) {
        reservations.put(reservationKey(evt.orderId(), evt.orderLineId()), evt.quantity());
    }

    @EventSourcingHandler
    public void on(InventoryEvent.StockReservationRejectedEvent evt) {
        // A rejection changes nothing about stock. The handler exists so replay does not
        // raise "no handler for event type", which would fail the whole aggregate load.
    }

    @EventSourcingHandler
    public void on(InventoryEvent.StockReleasedEvent evt) {
        reservations.keySet().removeIf(k -> k.startsWith(evt.orderId() + "|"));
    }

    @EventSourcingHandler
    public void on(InventoryEvent.StockDeductedEvent evt) {
        reservations.keySet().removeIf(k -> k.startsWith(evt.orderId() + "|"));
        this.quantityInStock = evt.newQuantity();
        if (this.quantityInStock == 0 && this.state == ProductState.AVAILABLE) {
            this.state = ProductState.OUT_OF_STOCK;
        }
    }
}
