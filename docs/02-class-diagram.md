# 2. Global class diagram

Two levels are given: the **domain model** (what the exam actually asks to be shared
between contexts) and the **CQRS packaging** of one representative service, since the
command/query split is structurally identical in all three.

## 2.1 Domain model — global

```mermaid
classDiagram
    direction LR

    class Customer {
        <<AggregateRoot / EventSourced>>
        String id
        String fullName
        String address
        String email
        String phone
        boolean active
        +create(CreateCustomerCmd)
        +updateEmail(UpdateCustomerEmailCmd)
        +deactivate(DeactivateCustomerCmd)
    }

    class Category {
        <<AggregateRoot / EventSourced>>
        String id
        String name
        String description
    }

    class Product {
        <<AggregateRoot / EventSourced>>
        String id
        String name
        BigDecimal price
        int quantityInStock
        int reservedQuantity
        ProductState state
        String categoryId
        +reserve(ReserveStockCmd)
        +release(ReleaseStockCmd)
        +confirm(ConfirmStockDeductionCmd)
    }

    class ProductState {
        <<enumeration>>
        AVAILABLE
        OUT_OF_STOCK
        IN_PRODUCTION
        DISCONTINUED
    }

    class Order {
        <<AggregateRoot / EventSourced>>
        String id
        String customerId
        LocalDateTime orderDate
        LocalDateTime deliveryDate
        String deliveryAddress
        OrderStatus status
        BigDecimal totalAmount
        List~OrderLine~ lines
        +place(PlaceOrderCmd)
        +activate(ActivateOrderCmd)
        +abandon(AbandonOrderCmd)
        +startPreparation()
        +ship()
        +deliver()
    }

    class OrderLine {
        <<ValueObject / Entity>>
        String id
        String productId
        int quantity
        BigDecimal unitPrice
        BigDecimal discount
        +lineTotal() BigDecimal
    }

    class OrderStatus {
        <<enumeration>>
        CREATED
        ACTIVATED
        ABANDONED
        IN_PREPARATION
        SHIPPED
        DELIVERED
    }

    Order "1" *-- "0..*" OrderLine : contains
    Order ..> Customer : customerId (reference only)
    OrderLine ..> Product : productId (reference only)
    Product "*" --> "1" Category : belongs to
    Product --> ProductState
    Order --> OrderStatus
    Customer "1" --> "0..*" Order : places

    note for Order "Cross-context links are held as IDs, never as\nobject references. No FK spans a database."
```

## 2.2 Read models (query side of each context)

```mermaid
classDiagram
    direction LR
    class CustomerView {
        <<JPA read model>>
        String id
        String fullName
        String email
        String phone
        String address
        boolean active
    }
    class ProductView {
        <<JPA read model>>
        String id, name, categoryId
        BigDecimal price
        int quantityInStock
        ProductState state
    }
    class CategoryView {
        <<JPA read model>>
        String id, name, description
    }
    class OrderView {
        <<JPA read model>>
        String id, customerId
        LocalDateTime orderDate, deliveryDate
        String deliveryAddress
        OrderStatus status
        BigDecimal totalAmount
    }
    class OrderLineView {
        <<JPA read model>>
        String id, orderId, productId
        int quantity
        BigDecimal unitPrice, discount
    }
    class OrderWindowMetric {
        <<Kafka Streams POJO>>
        long windowStart, windowEnd
        long orderCount
        BigDecimal totalAmount
    }
    OrderView "1" *-- "0..*" OrderLineView
    CategoryView "1" --> "0..*" ProductView
```

## 2.3 CQRS skeleton, applied identically to every service

```mermaid
classDiagram
    direction TB

    class Command {
        <<interface>>
        +aggregateId() String
    }
    class AbstractCustomerCommand {
        <<abstract>>
        String aggregateId
    }
    class CreateCustomerCommand
    class UpdateCustomerEmailCommand
    class DeactivateCustomerCommand

    class DomainEvent {
        <<interface>>
        +aggregateId() String
        +occurredAt() Instant
    }
    class CustomerCreatedEvent
    class CustomerEmailUpdatedEvent
    class CustomerDeactivatedEvent

    class CustomerAggregate {
        @Aggregate
        String id
        @CommandHandler  create()
        @CommandHandler  updateEmail()
        @CommandHandler  deactivate()
        @EventSourcingHandler apply(evt)
    }

    class EventEnvelope {
        String eventType
        String aggregateId
        Instant occurredAt
        int schemaVersion
        String correlationId
        Map~String,Object~ payload
    }

    class PublicEventPublisher {
        @EventListener  onDomainEvent()
        -KafkaTemplate~String,String~
    }
    class CustomerEventConsumer {
        @KafkaListener  onPublicEvent()
    }
    class CustomerProjectionService {
        +upsert(evt)
    }
    class CustomerViewRepository {
        <<Spring Data JPA>>
    }
    class CustomerQueryController {
        GET /api/customers
        GET /api/customers/{id}
    }

    Command <|.. AbstractCustomerCommand
    AbstractCustomerCommand <|-- CreateCustomerCommand
    AbstractCustomerCommand <|-- UpdateCustomerEmailCommand
    AbstractCustomerCommand <|-- DeactivateCustomerCommand

    CustomerAggregate ..> CreateCustomerCommand : @CommandHandler
    CustomerAggregate ..> CustomerCreatedEvent : emits
    DomainEvent <|.. CustomerCreatedEvent
    CustomerAggregate ..|> DomainEvent : applies

    PublicEventPublisher --> EventEnvelope : builds
    PublicEventPublisher ..> CustomerAggregate : observes
    CustomerEventConsumer --> CustomerProjectionService
    CustomerProjectionService --> CustomerViewRepository

    note for CustomerAggregate "COMMAND SIDE — state lives in the Kafka\nevent stream, not in a table"
    note for CustomerQueryController "QUERY SIDE — MySQL is a disposable cache,\nrebuilt by replaying the topic"
```

## 2.4 Order saga state machine

```mermaid
stateDiagram-v2
    [*] --> CREATED : PlaceOrder
    CREATED --> ACTIVATED : all StockReserved\n(order still within stock)
    CREATED --> ABANDONED : any StockReservationRejected\n→ release already-held lines
    ACTIVATED --> IN_PREPARATION : Prepare
    IN_PREPARATION --> SHIPPED : Ship (confirms stock deduction)
    SHIPPED --> DELIVERED : Deliver
    ABANDONED --> [*]
    DELIVERED --> [*]

    CREATED --> CREATED : StockReserved (partial)
    ACTIVATED --> ABANDONED : Cancel before SHIPPED
```
