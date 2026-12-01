package ma.enset.distributedorders.order.command.web;

import jakarta.validation.Valid;
import ma.enset.distributedorders.order.command.commands.OrderCommands;
import org.axonframework.commandhandling.gateway.CommandGateway;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Order write endpoints.
 *
 * <p>Placement returns ACCEPTED with the id rather than the finished order. The stock
 * reservation is asynchronous, so a synchronous "here is your ACTIVATED order" reply would
 * either have to block on inventory - coupling the two services - or lie about a status that
 * has not been decided yet. The client polls the read model instead.
 */
@RestController
@RequestMapping("/api/commands/orders")
public class OrderCommandController {

    private final CommandGateway commands;

    public OrderCommandController(CommandGateway commands) {
        this.commands = commands;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> place(@Valid @RequestBody PlaceOrderRequest request) {
        String orderId = blank(request.orderId()) ? UUID.randomUUID().toString() : request.orderId();

        var command = new OrderCommands.PlaceOrderCommand(
                orderId, request.customerId(), request.deliveryAddress(), request.deliveryDate(),
                request.lines() == null ? java.util.List.of() : request.lines());

        return await("orderId", orderId, commands.send(command));
    }

    @PostMapping("/{id}/preparation")
    public ResponseEntity<Map<String, Object>> startPreparation(@PathVariable String id) {
        return await("orderId", id,
                commands.send(new OrderCommands.StartPreparationCommand(id)));
    }

    @PostMapping("/{id}/shipment")
    public ResponseEntity<Map<String, Object>> ship(@PathVariable String id) {
        return await("orderId", id,
                commands.send(new OrderCommands.ShipOrderCommand(id)));
    }

    @PostMapping("/{id}/delivery")
    public ResponseEntity<Map<String, Object>> deliver(@PathVariable String id) {
        return await("orderId", id,
                commands.send(new OrderCommands.DeliverOrderCommand(id)));
    }

    @PostMapping("/{id}/abandon")
    public ResponseEntity<Map<String, Object>> abandon(@PathVariable String id,
                                                       @RequestBody(required = false) Map<String, String> body) {
        String reason = body == null ? null : body.get("reason");
        return await("orderId", id,
                commands.send(new OrderCommands.AbandonOrderCommand(id, reason)));
    }

    public record PlaceOrderRequest(String orderId, String customerId, String deliveryAddress,
                                    java.time.LocalDateTime deliveryDate,
                                    java.util.List<OrderCommands.NewOrderLine> lines) {}

    /**
     * Waits briefly for the aggregate to accept the command. The timeout is not a
     * request/response round trip with inventory - it only bounds the local command dispatch,
     * so a broker outage surfaces as 504 rather than a hung request.
     */
    private ResponseEntity<Map<String, Object>> await(String key, String id,
                                                      CompletableFuture<?> future) {
        try {
            future.get(10, TimeUnit.SECONDS);
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                    key, id,
                    "status", "ACCEPTED",
                    "note", "Stock reservation is asynchronous; poll the order until it leaves CREATED"));
        } catch (java.util.concurrent.TimeoutException timeout) {
            return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(Map.of(
                    key, id, "status", "PENDING", "error", "command_not_confirmed"));
        } catch (Exception failure) {
            Throwable root = failure.getCause() == null ? failure : failure.getCause();
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(Map.of(
                    key, id, "status", "REJECTED",
                    "error", root.getClass().getSimpleName(),
                    "message", String.valueOf(root.getMessage())));
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
