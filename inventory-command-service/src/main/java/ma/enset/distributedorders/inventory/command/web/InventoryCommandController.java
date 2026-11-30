package ma.enset.distributedorders.inventory.command.web;

import jakarta.validation.Valid;
import ma.enset.distributedorders.common.domain.ProductState;
import ma.enset.distributedorders.inventory.command.commands.InventoryCommands;
import org.axonframework.commandhandling.gateway.CommandGateway;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@RestController
@RequestMapping("/api/commands/inventory")
public class InventoryCommandController {

    private final CommandGateway commands;

    public InventoryCommandController(CommandGateway commands) {
        this.commands = commands;
    }

    // ------------------------------------------------------------- categories

    @PostMapping("/categories")
    public ResponseEntity<Map<String, Object>> createCategory(
            @Valid @RequestBody InventoryCommands.CreateCategoryCommand body) {
        String id = blank(body.categoryId()) ? UUID.randomUUID().toString() : body.categoryId();
        return accepted("categoryId", id, commands.send(
                new InventoryCommands.CreateCategoryCommand(id, body.name(), body.description())));
    }

    @PutMapping("/categories/{id}")
    public ResponseEntity<Map<String, Object>> updateCategory(@PathVariable String id,
                                                              @RequestBody Map<String, String> body) {
        return accepted("categoryId", id, commands.send(
                new InventoryCommands.UpdateCategoryCommand(
                        id, body.get("name"), body.get("description"))));
    }

    // ---------------------------------------------------------------- products

    @PostMapping("/products")
    public ResponseEntity<Map<String, Object>> createProduct(
            @Valid @RequestBody CreateProductRequest request) {

        String id = blank(request.productId()) ? UUID.randomUUID().toString() : request.productId();
        return accepted("productId", id, commands.send(new InventoryCommands.CreateProductCommand(
                id, request.name(), request.price(), request.quantityInStock(),
                request.state(), request.categoryId())));
    }

    @PutMapping("/products/{id}/price")
    public ResponseEntity<Map<String, Object>> changePrice(@PathVariable String id,
                                                           @RequestBody Map<String, Object> body) {
        BigDecimal price = new BigDecimal(String.valueOf(body.get("price")));
        return accepted("productId", id, commands.send(
                new InventoryCommands.ChangeProductPriceCommand(id, price)));
    }

    @PutMapping("/products/{id}/stock")
    public ResponseEntity<Map<String, Object>> restock(@PathVariable String id,
                                                       @RequestBody Map<String, Object> body) {
        int added = Integer.parseInt(String.valueOf(body.get("addedQuantity")));
        return accepted("productId", id, commands.send(
                new InventoryCommands.RestockProductCommand(id, added)));
    }

    @PutMapping("/products/{id}/state")
    public ResponseEntity<Map<String, Object>> changeState(@PathVariable String id,
                                                           @RequestBody Map<String, String> body) {
        return accepted("productId", id, commands.send(new InventoryCommands.ChangeProductStateCommand(
                id, ProductState.from(body.get("state")), body.get("reason"))));
    }

    /**
     * Manual reservation entry point. The saga uses the Kafka path; this exists so the
     * behaviour can be shown and tested on its own during the demonstration.
     */
    @PostMapping("/products/{id}/reserve")
    public ResponseEntity<Map<String, Object>> reserve(@PathVariable String id,
                                                       @RequestBody Map<String, String> body) {
        int qty = Integer.parseInt(body.getOrDefault("quantity", "0"));
        return accepted("productId", id, commands.send(new InventoryCommands.ReserveStockCommand(
                id, body.get("orderId"), body.getOrDefault("orderLineId", body.get("orderId")),
                qty, "manual")));
    }

    @PostMapping("/products/{id}/release")
    public ResponseEntity<Map<String, Object>> release(@PathVariable String id,
                                                       @RequestBody Map<String, String> body) {
        return accepted("productId", id, commands.send(new InventoryCommands.ReleaseStockCommand(
                id, body.get("orderId"), body.get("reason"))));
    }

    // ----------------------------------------------------------------- plumbing

    private record CreateProductRequest(String productId, String name, BigDecimal price,
                                        int quantityInStock, ProductState state, String categoryId) {}

    private ResponseEntity<Map<String, Object>> accepted(String key, String id, CompletableFuture<?> future) {
        try {
            future.get();
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(key, id, "status", "ACCEPTED"));
        } catch (Exception e) {
            Throwable root = e.getCause() == null ? e : e.getCause();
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
