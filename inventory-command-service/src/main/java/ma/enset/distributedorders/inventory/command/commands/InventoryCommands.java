package ma.enset.distributedorders.inventory.command.commands;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import ma.enset.distributedorders.common.domain.ProductState;
import org.axonframework.modelling.command.TargetAggregateIdentifier;

import java.math.BigDecimal;

public final class InventoryCommands {

    private InventoryCommands() {}

    // ---- Category ----

    public record CreateCategoryCommand(
            @TargetAggregateIdentifier String categoryId,
            @NotBlank String name,
            String description
    ) {}

    public record UpdateCategoryCommand(
            @TargetAggregateIdentifier String categoryId,
            String name,
            String description
    ) {}

    // ---- Product ----

    public record CreateProductCommand(
            @TargetAggregateIdentifier String productId,
            @NotBlank String name,
            @PositiveOrZero BigDecimal price,
            @PositiveOrZero int quantityInStock,
            ProductState state,
            @NotBlank String categoryId
    ) {}

    public record ChangeProductPriceCommand(
            @TargetAggregateIdentifier String productId,
            @Positive BigDecimal newPrice
    ) {}

    public record RestockProductCommand(
            @TargetAggregateIdentifier String productId,
            @Positive int addedQuantity
    ) {}

    public record ChangeProductStateCommand(
            @TargetAggregateIdentifier String productId,
            ProductState newState,
            String reason
    ) {}

    /**
     * Asks to hold stock for one line of one order.
     *
     * <p>Answered by an event, never by an exception: the order service learns the outcome
     * by consuming {@code StockReserved} or {@code StockReservationRejected} from Kafka. A
     * rejected reservation is a normal business outcome, so modelling it as a failure would
     * give the saga nothing to react to.
     */
    public record ReserveStockCommand(
            @TargetAggregateIdentifier String productId,
            @NotBlank String orderId,
            @NotBlank String orderLineId,
            @Positive int quantity,
            @NotBlank String requestedBy
    ) {}

    /** Compensation: called when another line of the same order could not be reserved. */
    public record ReleaseStockCommand(
            @TargetAggregateIdentifier String productId,
            @NotBlank String orderId,
            String reason
    ) {}

    /** Called on shipment: converts the hold into a real deduction. */
    public record ConfirmStockDeductionCommand(
            @TargetAggregateIdentifier String productId,
            @NotBlank String orderId
    ) {}
}
