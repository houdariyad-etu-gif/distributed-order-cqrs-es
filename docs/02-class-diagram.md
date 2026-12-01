# 2. Global class diagram

Two levels are given: the **domain model** (what the exam actually asks to be shared
between contexts) and the **CQRS packaging** of one representative service, since the
command/query split is structurally identical in all three.

The blocks are Mermaid, so GitHub draws them on the page itself. In an IDE the Markdown
preview needs the Mermaid plugin; opening the file in the browser at
`https://github.com/<owner>/distributed-order-cqrs-es/blob/main/docs/02-class-diagram.md`
always renders.

## 2.1 Domain model: global

```mermaid
classDiagram
    direction LR

    class Customer {
        <<EventSourcedAggregate>>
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
        <<EventSourcedAggregate>>
        String id
        String name
        String description
    }

    class Product {
        <<EventSourcedAggregate>>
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
        <<EventSourcedAggregate>>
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
        <<ValueObject>>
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
        <<ReadModel>>
        String id
        String fullName
        String email
        String phone
        String address
        boolean active
    }
    class ProductView {
        <<ReadModel>>
        String id
        String name
        String categoryId
        BigDecimal price
        int quantityInStock
        ProductState state
    }
    class CategoryView {
        <<ReadModel>>
        String id
        String name
        String description
    }
    class OrderView {
        <<ReadModel>>
        String id
        String customerId
        LocalDateTime orderDate
        LocalDateTime deliveryDate
        String deliveryAddress
        OrderStatus status
        BigDecimal totalAmount
    }
    class OrderLineView {
        <<ReadModel>>
        String id
        String orderId
        String productId
        int quantity
        BigDecimal unitPrice
        BigDecimal discount
    }
    class OrderWindowMetric {
        <<StreamsPOJO>>
        long windowStart
        long windowEnd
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
        String id
        +create(cmd)
        +updateEmail(cmd)
        +deactivate(cmd)
        +apply(evt)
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
        +onDomainEvent(evt)
        -KafkaTemplate kafkaTemplate
    }
    class CustomerEventConsumer {
        +onPublicEvent(envelope)
    }
    class CustomerProjectionService {
        +upsert(evt)
    }
    class CustomerViewRepository {
        <<Repository>>
    }
    class CustomerQueryController {
        +list()
        +getById(id)
    }

    Command <|.. AbstractCustomerCommand
    AbstractCustomerCommand <|-- CreateCustomerCommand
    AbstractCustomerCommand <|-- UpdateCustomerEmailCommand
    AbstractCustomerCommand <|-- DeactivateCustomerCommand

    CustomerAggregate ..> CreateCustomerCommand : handles
    CustomerAggregate ..> CustomerCreatedEvent : emits
    DomainEvent <|.. CustomerCreatedEvent
    CustomerAggregate ..> DomainEvent : applies

    PublicEventPublisher --> EventEnvelope : builds
    PublicEventPublisher ..> CustomerAggregate : observes
    CustomerEventConsumer --> CustomerProjectionService
    CustomerProjectionService --> CustomerViewRepository

    note for CustomerAggregate "COMMAND SIDE - state lives in the Kafka\nevent stream, not in a table"
    note for CustomerQueryController "QUERY SIDE - MySQL is a disposable cache,\nrebuilt by replaying the topic"
```

## 2.4 Order saga state machine

```mermaid
stateDiagram-v2
    [*] --> CREATED : PlaceOrder
    CREATED --> ACTIVATED : all lines StockReserved
    CREATED --> ABANDONED : any StockReservationRejected
    ACTIVATED --> IN_PREPARATION : Prepare
    IN_PREPARATION --> SHIPPED : Ship (confirms stock deduction)
    SHIPPED --> DELIVERED : Deliver
    ABANDONED --> [*]
    DELIVERED --> [*]

    CREATED --> CREATED : StockReserved (partial)
    ACTIVATED --> ABANDONED : Cancel before SHIPPED
```
