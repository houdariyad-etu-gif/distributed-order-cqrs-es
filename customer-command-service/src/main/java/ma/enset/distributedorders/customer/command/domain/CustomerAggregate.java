package ma.enset.distributedorders.customer.command.domain;

import ma.enset.distributedorders.customer.command.commands.CustomerCommands;
import ma.enset.distributedorders.customer.command.events.CustomerEvent;
import org.axonframework.commandhandling.CommandHandler;
import org.axonframework.eventsourcing.EventSourcingHandler;
import org.axonframework.modelling.command.AggregateIdentifier;
import org.axonframework.spring.stereotype.Aggregate;

import static org.axonframework.modelling.command.AggregateLifecycle.apply;

/**
 * Event-sourced Customer aggregate.
 *
 * <p>There is no Customer row in MySQL on this side and there must not be: the fields below
 * are rebuilt by replaying the Kafka stream, which is exactly the point of event sourcing -
 * state is derived, never authored.
 *
 * <p>Every mutator validates against current state and then only applies an event.
 * {@code @EventSourcingHandler} is the single place a field is assigned, so the replay path
 * and the live path cannot drift apart.
 */
@Aggregate
public class CustomerAggregate {

    @AggregateIdentifier
    private String customerId;

    private String fullName;
    private String address;
    private String email;
    private String phone;
    private boolean active;

    /** No-arg constructor: Axon needs it to instantiate before replaying events onto it. */
    protected CustomerAggregate() {
    }

    @CommandHandler
    public CustomerAggregate(CustomerCommands.CreateCustomerCommand cmd) {
        if (cmd.fullName() == null || cmd.fullName().isBlank()) {
            throw new IllegalArgumentException("Customer fullName is required");
        }
        if (cmd.email() == null || !cmd.email().contains("@")) {
            throw new IllegalArgumentException("Customer email is required and must contain @");
        }
        apply(new CustomerEvent.CustomerCreatedEvent(
                cmd.customerId(), cmd.fullName(), cmd.address(), cmd.email(), cmd.phone()));
    }

    @CommandHandler
    public void handle(CustomerCommands.UpdateCustomerEmailCommand cmd) {
        requireActive();
        if (cmd.newEmail().equalsIgnoreCase(this.email)) {
            // No-op instead of an event: appending an event that changes nothing would
            // grow the stream and re-notify every consumer for no reason.
            return;
        }
        apply(new CustomerEvent.CustomerEmailUpdatedEvent(customerId, cmd.newEmail()));
    }

    @CommandHandler
    public void handle(CustomerCommands.UpdateCustomerAddressCommand cmd) {
        requireActive();
        apply(new CustomerEvent.CustomerAddressUpdatedEvent(customerId, cmd.newAddress()));
    }

    @CommandHandler
    public void handle(CustomerCommands.UpdateCustomerPhoneCommand cmd) {
        requireActive();
        apply(new CustomerEvent.CustomerPhoneUpdatedEvent(customerId, cmd.newPhone()));
    }

    @CommandHandler
    public void handle(CustomerCommands.DeactivateCustomerCommand cmd) {
        if (!active) {
            return;
        }
        apply(new CustomerEvent.CustomerDeactivatedEvent(customerId, cmd.reason()));
    }

    @CommandHandler
    public void handle(CustomerCommands.ReactivateCustomerCommand cmd) {
        if (active) {
            return;
        }
        apply(new CustomerEvent.CustomerReactivatedEvent(customerId));
    }

    private void requireActive() {
        if (!active) {
            throw new IllegalStateException("Customer " + customerId + " is deactivated");
        }
    }

    @EventSourcingHandler
    public void on(CustomerEvent.CustomerCreatedEvent evt) {
        this.customerId = evt.aggregateId();
        this.fullName = evt.fullName();
        this.address = evt.address();
        this.email = evt.email();
        this.phone = evt.phone();
        this.active = true;
    }

    @EventSourcingHandler
    public void on(CustomerEvent.CustomerEmailUpdatedEvent evt) {
        this.email = evt.email();
    }

    @EventSourcingHandler
    public void on(CustomerEvent.CustomerAddressUpdatedEvent evt) {
        this.address = evt.address();
    }

    @EventSourcingHandler
    public void on(CustomerEvent.CustomerPhoneUpdatedEvent evt) {
        this.phone = evt.phone();
    }

    @EventSourcingHandler
    public void on(CustomerEvent.CustomerDeactivatedEvent evt) {
        this.active = false;
    }

    @EventSourcingHandler
    public void on(CustomerEvent.CustomerReactivatedEvent evt) {
        this.active = true;
    }
}
