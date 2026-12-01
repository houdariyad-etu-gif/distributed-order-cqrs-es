package ma.enset.distributedorders.order.command.domain;

import ma.enset.distributedorders.common.domain.OrderStatus;
import ma.enset.distributedorders.order.command.commands.OrderCommands;
import ma.enset.distributedorders.order.command.events.OrderEvent;
import org.axonframework.commandhandling.CommandHandler;
import org.axonframework.eventsourcing.EventSourcingHandler;
import org.axonframework.modelling.command.AggregateIdentifier;
import org.axonframework.spring.stereotype.Aggregate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.axonframework.modelling.command.AggregateLifecycle.apply;

/**
 * Event-sourced Order, and the state machine the saga drives.
 *
 * <p>The order does not call the inventory service. It records its lines, and the saga
 * component turns each {@code OrderPlaced} into per-line stock reservation commands on Kafka.
 * Inventory answers arrive back as {@code RecordStockReserved} / {@code RecordStockRejected}
 * commands issued by the saga consumer, never by a remote call. So the aggregate's only view
 * of the outside world is "how many of my lines are confirmed" - exactly enough to decide
 * ACTIVATED versus ABANDONED, and it keeps the aggregate testable without a broker.
 *
 * <p>Transitions are guarded by {@link #requireStatus}, so shipping an already-delivered order
 * fails loudly instead of producing a nonsense status.
 */
@Aggregate
public class OrderAggregate {

    @AggregateIdentifier
    private String orderId;

    private String customerId;
    private LocalDateTime orderDate;
    private LocalDateTime deliveryDate;
    private String deliveryAddress;
    private OrderStatus status;
    private BigDecimal totalAmount;
    private final List<OrderLine> lines = new ArrayList<>();

    protected OrderAggregate() {
    }

    @CommandHandler
    public OrderAggregate(OrderCommands.PlaceOrderCommand cmd) {
        if (cmd.lines() == null || cmd.lines().isEmpty()) {
            throw new IllegalArgumentException("An order needs at least one line");
        }
        if (blank(cmd.customerId())) {
            throw new IllegalArgumentException("An order needs a customerId");
        }

        List<OrderEvent.LineSnapshot> snapshots = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (OrderCommands.NewOrderLine line : cmd.lines()) {
            if (line.quantity() <= 0) {
                throw new IllegalArgumentException("Line quantity must be positive");
            }
            String lineId = blank(line.orderLineId()) ? UUID.randomUUID().toString() : line.orderLineId();
            OrderLine candidate = new OrderLine(lineId, line.productId(), line.quantity(),
                    line.unitPrice(), line.discount());
            snapshots.add(toSnapshot(candidate));
            total = total.add(candidate.lineTotal());
        }

        apply(new OrderEvent.OrderPlacedEvent(
                cmd.orderId(), cmd.customerId(), cmd.deliveryAddress(),
                LocalDateTime.now(), cmd.deliveryDate(), snapshots,
                total.setScale(2, RoundingMode.HALF_UP)));
    }

    @CommandHandler
    public void handle(OrderCommands.AddOrderLineCommand cmd) {
        requireStatus(OrderStatus.CREATED, "lines can only be added before activation");
        OrderLine extra = new OrderLine(
                blank(cmd.orderLineId()) ? UUID.randomUUID().toString() : cmd.orderLineId(),
                cmd.productId(), cmd.quantity(), cmd.unitPrice(), cmd.discount());

        // Re-emitting the whole line set rather than a delta keeps the query-side projection
        // a plain upsert of the entire order.
        apply(new OrderEvent.OrderPlacedEvent(orderId, customerId, deliveryAddress,
                orderDate, deliveryDate, allSnapshotsPlus(extra), recomputedTotal()));
    }

    @CommandHandler
    public void handle(OrderCommands.RecordStockReservedCommand cmd) {
        if (status != OrderStatus.CREATED) {
            // A late reply for an order the timeout sweep already abandoned must not
            // resurrect it. Ignoring is right; throwing would poison the partition.
            return;
        }

        Optional<OrderLine> line = findLine(cmd.orderLineId());
        if (line.isEmpty()) {
            // Inventory holds stock for a line we never had. Abandon so the compensation
            // path releases it; otherwise those units are held by nothing.
            apply(new OrderEvent.OrderAbandonedEvent(orderId, customerId,
                    "UNKNOWN_ORDER_LINE:" + cmd.orderLineId(), List.of()));
            return;
        }

        if (!line.get().isReserved()) {
            apply(new OrderEvent.OrderLineReservedEvent(orderId, line.get().getId(),
                    line.get().getProductId()));
        }

        if (allLinesReserved()) {
            apply(new OrderEvent.OrderActivatedEvent(orderId, customerId, totalAmount, lines.size()));
        }
    }

    @CommandHandler
    public void handle(OrderCommands.RecordStockRejectedCommand cmd) {
        if (status != OrderStatus.CREATED) {
            return;
        }
        apply(new OrderEvent.OrderAbandonedEvent(orderId, customerId,
                cmd.reason() == null ? "STOCK_UNAVAILABLE" : cmd.reason(), reservedSnapshots()));
    }

    @CommandHandler
    public void handle(OrderCommands.StartPreparationCommand cmd) {
        requireStatus(OrderStatus.ACTIVATED, "only an ACTIVATED order can be prepared");
        apply(new OrderEvent.OrderInPreparationEvent(orderId, customerId));
    }

    @CommandHandler
    public void handle(OrderCommands.ShipOrderCommand cmd) {
        requireStatus(OrderStatus.IN_PREPARATION, "only an order in preparation can be shipped");
        apply(new OrderEvent.OrderShippedEvent(orderId, customerId, allSnapshots()));
    }

    @CommandHandler
    public void handle(OrderCommands.DeliverOrderCommand cmd) {
        requireStatus(OrderStatus.SHIPPED, "only a shipped order can be delivered");
        apply(new OrderEvent.OrderDeliveredEvent(orderId, customerId, LocalDateTime.now()));
    }

    @CommandHandler
    public void handle(OrderCommands.AbandonOrderCommand cmd) {
        if (status == OrderStatus.DELIVERED || status == OrderStatus.ABANDONED) {
            return;
        }
        apply(new OrderEvent.OrderAbandonedEvent(orderId, customerId,
                cmd.reason() == null ? "CANCELLED_BY_USER" : cmd.reason(), reservedSnapshots()));
    }

    // ------------------------------------------------------------- validation

    private void requireStatus(OrderStatus expected, String why) {
        if (this.status != expected) {
            throw new IllegalStateException(
                    "Cannot process order " + orderId + " in status " + status + ": " + why);
        }
    }

    private Optional<OrderLine> findLine(String lineId) {
        return lines.stream().filter(l -> l.getId().equals(lineId)).findFirst();
    }

    private boolean allLinesReserved() {
        return !lines.isEmpty() && lines.stream().allMatch(OrderLine::isReserved);
    }

    // ------------------------------------------------------------ projections

    private List<OrderEvent.LineSnapshot> allSnapshots() {
        List<OrderEvent.LineSnapshot> out = new ArrayList<>();
        lines.forEach(l -> out.add(toSnapshot(l)));
        return out;
    }

    private List<OrderEvent.LineSnapshot> allSnapshotsPlus(OrderLine extra) {
        List<OrderEvent.LineSnapshot> out = allSnapshots();
        out.add(toSnapshot(extra));
        return out;
    }

    /** Only the lines actually held need releasing; a never-reserved line has nothing to free. */
    private List<OrderEvent.LineSnapshot> reservedSnapshots() {
        List<OrderEvent.LineSnapshot> out = new ArrayList<>();
        lines.stream().filter(OrderLine::isReserved).forEach(l -> out.add(toSnapshot(l)));
        return out;
    }

    private BigDecimal recomputedTotal() {
        BigDecimal total = BigDecimal.ZERO;
        for (OrderLine line : lines) {
            total = total.add(line.lineTotal());
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private static OrderEvent.LineSnapshot toSnapshot(OrderLine line) {
        return new OrderEvent.LineSnapshot(line.getId(), line.getProductId(), line.getQuantity(),
                line.getUnitPrice(), line.getDiscount(), line.lineTotal());
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    // ---------------------------------------------------------------- replay

    @EventSourcingHandler
    public void on(OrderEvent.OrderPlacedEvent evt) {
        this.orderId = evt.aggregateId();
        this.customerId = evt.customerId();
        this.deliveryAddress = evt.deliveryAddress();
        this.orderDate = evt.orderDate();
        this.deliveryDate = evt.deliveryDate();
        this.totalAmount = evt.totalAmount();
        this.status = OrderStatus.CREATED;
        this.lines.clear();
        for (OrderEvent.LineSnapshot snapshot : evt.lines()) {
            lines.add(new OrderLine(snapshot.orderLineId(), snapshot.productId(),
                    snapshot.quantity(), snapshot.unitPrice(), snapshot.discount()));
        }
    }

    @EventSourcingHandler
    public void on(OrderEvent.OrderLineReservedEvent evt) {
        findLine(evt.orderLineId()).ifPresent(OrderLine::markReserved);
    }

    @EventSourcingHandler
    public void on(OrderEvent.OrderActivatedEvent evt) {
        this.status = OrderStatus.ACTIVATED;
    }

    @EventSourcingHandler
    public void on(OrderEvent.OrderAbandonedEvent evt) {
        this.status = OrderStatus.ABANDONED;
        lines.forEach(OrderLine::markReleased);
    }

    @EventSourcingHandler
    public void on(OrderEvent.OrderInPreparationEvent evt) {
        this.status = OrderStatus.IN_PREPARATION;
    }

    @EventSourcingHandler
    public void on(OrderEvent.OrderShippedEvent evt) {
        this.status = OrderStatus.SHIPPED;
        lines.forEach(OrderLine::markStockConfirmed);
    }

    @EventSourcingHandler
    public void on(OrderEvent.OrderDeliveredEvent evt) {
        this.status = OrderStatus.DELIVERED;
    }
}
