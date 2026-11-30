package ma.enset.distributedorders.customer.command.commands;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.axonframework.modelling.command.TargetAggregateIdentifier;

/**
 * Commands accepted by the Customer aggregate.
 *
 * <p>Grouped in one file because each is a plain data carrier: what matters for the design
 * is the set of intents, not that each sits in its own compilation unit.
 *
 * <p>{@code @TargetAggregateIdentifier} is what lets Axon route a command to the right
 * aggregate instance without a database lookup by the caller.
 */
public final class CustomerCommands {

    private CustomerCommands() {}

    public record CreateCustomerCommand(
            @TargetAggregateIdentifier String customerId,
            @NotBlank String fullName,
            String address,
            @Email String email,
            String phone
    ) {}

    public record UpdateCustomerEmailCommand(
            @TargetAggregateIdentifier String customerId,
            @Email @NotBlank String newEmail
    ) {}

    public record UpdateCustomerAddressCommand(
            @TargetAggregateIdentifier String customerId,
            @NotBlank String newAddress
    ) {}

    public record UpdateCustomerPhoneCommand(
            @TargetAggregateIdentifier String customerId,
            @NotBlank String newPhone
    ) {}

    public record DeactivateCustomerCommand(
            @TargetAggregateIdentifier String customerId,
            String reason
    ) {}

    public record ReactivateCustomerCommand(
            @TargetAggregateIdentifier String customerId
    ) {}
}
