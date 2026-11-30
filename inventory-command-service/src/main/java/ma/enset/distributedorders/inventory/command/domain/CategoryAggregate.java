package ma.enset.distributedorders.inventory.command.domain;

import ma.enset.distributedorders.inventory.command.commands.InventoryCommands;
import ma.enset.distributedorders.inventory.command.events.InventoryEvent;
import org.axonframework.commandhandling.CommandHandler;
import org.axonframework.eventsourcing.EventSourcingHandler;
import org.axonframework.modelling.command.AggregateIdentifier;
import org.axonframework.spring.stereotype.Aggregate;

import static org.axonframework.modelling.command.AggregateLifecycle.apply;

@Aggregate
public class CategoryAggregate {

    @AggregateIdentifier
    private String categoryId;

    private String name;
    private String description;

    protected CategoryAggregate() {
    }

    @CommandHandler
    public CategoryAggregate(InventoryCommands.CreateCategoryCommand cmd) {
        if (cmd.name() == null || cmd.name().isBlank()) {
            throw new IllegalArgumentException("Category name is required");
        }
        apply(new InventoryEvent.CategoryCreatedEvent(
                cmd.categoryId(), cmd.name(), cmd.description()));
    }

    @CommandHandler
    public void handle(InventoryCommands.UpdateCategoryCommand cmd) {
        String nextName = cmd.name() == null || cmd.name().isBlank() ? this.name : cmd.name();
        String nextDescription = cmd.description() == null ? this.description : cmd.description();
        if (nextName.equals(this.name) && java.util.Objects.equals(nextDescription, this.description)) {
            return;
        }
        apply(new InventoryEvent.CategoryUpdatedEvent(categoryId, nextName, nextDescription));
    }

    @EventSourcingHandler
    public void on(InventoryEvent.CategoryCreatedEvent evt) {
        this.categoryId = evt.aggregateId();
        this.name = evt.name();
        this.description = evt.description();
    }

    @EventSourcingHandler
    public void on(InventoryEvent.CategoryUpdatedEvent evt) {
        this.name = evt.name();
        this.description = evt.description();
    }
}
