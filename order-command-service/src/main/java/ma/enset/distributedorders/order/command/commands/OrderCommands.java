package ma.enset.distributedorders.order.command.commands;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import org.axonframework.modelling.command.TargetAggregateIdentifier;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class OrderCommands {

    private OrderCommands() {}

    /**
     * One order line as submitted by the client.
     *
     * <p>The unit price is sent with the line rather than read from the catalogue at command
     * time, because a quote is part of the order's history: if the price moves between the
     * client loading the page and the aggregate handling the command, the customer's agreed
     * price must still win.
     */
    public record NewOrderLine(String orderLineId,
                               @NotBlank String productId,
                               @Positive int quantity,
                               BigDecimal unitPrice,
                               BigDecimal discount) {}

    public record PlaceOrderCommand(
            @TargetAggregateIdentifier String orderId,
            @NotBlank String customerId,
            String deliveryAddress,
            LocalDateTime deliveryDate,
            @NotEmpty List<NewOrderLine> lines
    ) {}

    public record AddOrderLineCommand(
            @TargetAggregateIdentifier String orderId,
            String orderLineId,
            @NotBlank String productId,
            @Positive int quantity,
            BigDecimal unitPrice,
            BigDecimal discount
    ) {}

    /** Internal: written by the saga when inventory answers, never called by the UI. */
    public record RecordStockReservedCommand(
            @TargetAggregateIdentifier String orderId,
            @NotBlank String orderLineId,
            @NotBlank String productId,
            int quantity
    ) {}

    /** Internal: written by the saga; forces the compensation path. */
    public record RecordStockRejectedCommand(
            @TargetAggregateIdentifier String orderId,
            @NotBlank String orderLineId,
            @NotBlank String productId,
            String reason
    ) {}

    public record StartPreparationCommand(@TargetAggregateIdentifier String orderId) {}

    public record ShipOrderCommand(@TargetAggregateIdentifier String orderId) {}

    public record DeliverOrderCommand(@TargetAggregateIdentifier String orderId) {}

    public record AbandonOrderCommand(@TargetAggregateIdentifier String orderId, String reason) {}
}
