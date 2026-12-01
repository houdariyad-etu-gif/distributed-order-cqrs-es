package ma.enset.distributedorders.order.command.saga;

import ma.enset.distributedorders.order.command.commands.OrderCommands;
import ma.enset.distributedorders.order.command.events.OrderEvent;
import org.axonframework.commandhandling.CommandMessage;
import org.axonframework.commandhandling.GenericCommandMessage;
import org.axonframework.commandhandling.gateway.CommandGateway;
import org.axonframework.config.ProcessingGroup;
import org.axonframework.eventhandling.EventMessage;
import org.axonframework.eventhandling.EventHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Closes the saga when inventory never answers.
 *
 * <p>Without this, an order whose reservation reply is lost - broker restart, consumer crash,
 * a product id nobody holds stock for - sits in CREATED forever and its partial holds are never
 * released. Every tracked order older than the timeout is abandoned through the normal command
 * path, so the compensation in {@link OrderSagaOutbox} runs exactly as it would for a rejection.
 *
 * <p>The pending set is in memory. That is a real limitation, not a shortcut: the command side
 * is event-sourced with no relational table, so there is nothing to query for "orders in CREATED
 * older than X" after a restart. On restart the in-flight set is empty and those orders fall back
 * to manual abandonment; a production fix is a scheduled Axon dispatching interceptor or a tiny
 * saga-state table written by the same unit of work.
 *
 * <p>{@code @EventHandler} here observes the aggregate reaching a terminal step. It runs in the
 * "live" subscribed group, so it only ever sees orders this instance actually published -
 * consistent with the in-memory tracking above.
 */
@ProcessingGroup("live")
@Component
public class OrderSagaTimeoutSweeper {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaTimeoutSweeper.class);

    private final Map<String, Instant> awaitingReply = new ConcurrentHashMap<>();
    private final CommandGateway commands;
    private final Duration timeout;

    public OrderSagaTimeoutSweeper(CommandGateway commands,
                                   @Value("${app.saga-timeout-seconds:120}") long timeoutSeconds) {
        this.commands = commands;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
    }

    @EventHandler
    public void on(EventMessage<?> message) {
        switch (message.getPayload()) {
            case OrderEvent.OrderPlacedEvent placed ->
                    awaitingReply.put(placed.aggregateId(), Instant.now());
            case OrderEvent.OrderActivatedEvent activated -> awaitingReply.remove(activated.aggregateId());
            case OrderEvent.OrderAbandonedEvent abandoned -> awaitingReply.remove(abandoned.aggregateId());
            default -> { /* later transitions are past the point where a hold can still time out */ }
        }
    }

    @Scheduled(fixedDelayString = "${app.saga-sweep-ms:30000}")
    public void sweep() {
        Instant deadline = Instant.now().minus(timeout);
        List<String> expired = new ArrayList<>();
        awaitingReply.forEach((orderId, placedAt) -> {
            if (placedAt.isBefore(deadline)) expired.add(orderId);
        });

        for (String orderId : expired) {
            log.warn("Order {} timed out waiting for stock confirmation after {}s - abandoning",
                    orderId, timeout.toSeconds());
            CommandMessage<?> cmd = GenericCommandMessage.asCommandMessage(
                    new OrderCommands.AbandonOrderCommand(orderId, "STOCK_CONFIRMATION_TIMEOUT"));
            commands.send(cmd).whenComplete((result, failure) -> {
                if (failure != null) {
                    // Kept in the map, so the next sweep retries; an aggregate that already
                    // reached a terminal status returns without applying anything.
                    log.warn("Timeout abandon for {} failed, will retry: {}",
                            orderId, failure.getMessage());
                } else {
                    awaitingReply.remove(orderId);
                }
            });
        }
    }

    public int pending() {
        return awaitingReply.size();
    }
}
