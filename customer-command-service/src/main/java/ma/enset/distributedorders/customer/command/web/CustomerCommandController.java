package ma.enset.distributedorders.customer.command.web;

import jakarta.validation.Valid;
import ma.enset.distributedorders.customer.command.commands.CustomerCommands;
import org.axonframework.commandhandling.gateway.CommandGateway;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Command endpoints only. Every call is translated into an Axon command and returns the
 * aggregate id; reading back the result is the query side's job and may lag by milliseconds.
 */
@RestController
@RequestMapping("/api/commands/customers")
public class CustomerCommandController {

    private final CommandGateway commands;

    public CustomerCommandController(CommandGateway commands) {
        this.commands = commands;
    }

    @PostMapping
    public CompletableFuture<ResponseEntity<Map<String, Object>>> create(
            @Valid @RequestBody CustomerCommands.CreateCustomerCommand body) {

        String id = body.customerId() == null || body.customerId().isBlank()
                ? UUID.randomUUID().toString() : body.customerId();

        // Typed explicitly: left to inference the map literal becomes Map<String, String> and
        // the chain no longer matches the declared ResponseEntity<Map<String, Object>>.
        Map<String, Object> accepted = Map.of("customerId", id, "status", "ACCEPTED");

        return commands.send(new CustomerCommands.CreateCustomerCommand(
                        id, body.fullName(), body.address(), body.email(), body.phone()))
                .thenApply(ack -> ResponseEntity.status(HttpStatus.ACCEPTED).body(accepted))
                .exceptionally(this::toError);
    }

    @PutMapping("/{id}/email")
    public ResponseEntity<Map<String, Object>> updateEmail(@PathVariable String id,
                                                           @RequestBody Map<String, String> body) {
        return await(commands.send(new CustomerCommands.UpdateCustomerEmailCommand(
                id, body.get("email"))), id);
    }

    @PutMapping("/{id}/address")
    public ResponseEntity<Map<String, Object>> updateAddress(@PathVariable String id,
                                                             @RequestBody Map<String, String> body) {
        return await(commands.send(new CustomerCommands.UpdateCustomerAddressCommand(
                id, body.get("address"))), id);
    }

    @PutMapping("/{id}/phone")
    public ResponseEntity<Map<String, Object>> updatePhone(@PathVariable String id,
                                                           @RequestBody Map<String, String> body) {
        return await(commands.send(new CustomerCommands.UpdateCustomerPhoneCommand(
                id, body.get("phone"))), id);
    }

    @PostMapping("/{id}/deactivate")
    public ResponseEntity<Map<String, Object>> deactivate(@PathVariable String id,
                                                          @RequestBody(required = false) Map<String, String> body) {
        String reason = body == null ? null : body.get("reason");
        return await(commands.send(new CustomerCommands.DeactivateCustomerCommand(id, reason)), id);
    }

    @PostMapping("/{id}/reactivate")
    public ResponseEntity<Map<String, Object>> reactivate(@PathVariable String id) {
        return await(commands.send(new CustomerCommands.ReactivateCustomerCommand(id)), id);
    }

    private ResponseEntity<Map<String, Object>> await(CompletableFuture<?> future, String id) {
        try {
            future.get();
            return ResponseEntity.accepted().body(Map.of("customerId", id, "status", "ACCEPTED"));
        } catch (Exception e) {
            return toError(e);
        }
    }

    /** An aggregate invariant failure is a client error, not a server fault. */
    private ResponseEntity<Map<String, Object>> toError(Throwable error) {
        Throwable root = error.getCause() == null ? error : error.getCause();
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(Map.of(
                "status", "REJECTED",
                "error", root.getClass().getSimpleName(),
                "message", String.valueOf(root.getMessage())));
    }
}
