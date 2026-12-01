# Design report: Distributed Order System (CQRS + Event Sourcing)

This document records *why* the system is shaped the way it is. The two diagrams the subject
asks for are reproduced here, in §1 and §2; the extended set (read models, the CQRS
packaging of one service, the saga state machine) is in
[`docs/01-architecture.md`](../docs/01-architecture.md) and
[`docs/02-class-diagram.md`](../docs/02-class-diagram.md), and how to start the stack or what
it cannot do is in [`README.md`](../README.md). One section per deliverable, in the order
the subject sets them.

---

## 1. Technical architecture

**Chosen style:** event-driven microservices, one bounded context per business capability,
each context physically split into two deployables - a command application and a query
application - with Kafka as the only shared infrastructure between them.

Two rules do most of the work:

*A fact travels once.* A business event is published by the context that owns it and is
consumed by everyone else. Nothing writes into another context's table, and there is no
synchronous call on the write path except the one the saga needs (a command, not a query).

*Nothing is stored that cannot be recomputed.* Every MySQL table on the query side is a
projection. The authoritative state of each aggregate is its event stream. A read model can
be deleted and rebuilt from its topic; the reverse is impossible, which is exactly what
makes the split safe.

The consequence the design has to live with is that the system is **eventually consistent
by construction**. Placing an order returns 202 with an identifier and nothing else, because
at that instant the order's fate genuinely is undecided - inventory has not answered. The
client is not being spared a synchronous answer, it is being told the truth about a workflow
that takes a round trip.

| Concern | Decision | Rejected alternative |
|---|---|---|
| Context boundary | one Maven module per side, per context | one module per service: would let a query import a command |
| Event store | Kafka topic per aggregate type | shared database: one schema becomes the integration point |
| Inter-context contract | versioned JSON envelope on a public topic | direct Axon event payloads: leaks aggregate internals |
| Coordination | choreography, order events drive inventory commands | orchestrator service: needs a state table and becomes the hub |
| Discovery | Eureka + `lb://` in the gateway | fixed URLs: no independent deployment |

The shape those decisions produce, with the two halves of every context drawn separately
because they are deployed separately:

```mermaid
flowchart TB
    SPA["Angular 18 SPA :4200"]

    subgraph EDGE ["Technical services"]
        GW["api-gateway :8080"]
        AUTH["auth-service :9000"]
        EUR["eureka-server :8761"]
        CFG["config-server :8888"]
    end

    subgraph CMD ["Command side: one deployable per context"]
        CC["customer-command"]
        IC["inventory-command"]
        OC["order-command"]
    end

    subgraph STO ["Authoritative state"]
        EV[("Axon event store per context: domain_event_entry")]
        KAF{{"Kafka: private axon topics plus public events topics"}}
    end

    subgraph QRY ["Query side: one deployable per context"]
        CQ["customer-query"]
        IQ["inventory-query"]
        OQ["order-query"]
    end

    RM[("MySQL read models: disposable, rebuilt from the topics")]
    AN["analytics-service: Kafka Streams, 5-second tumbling window"]

    SPA --> GW
    GW --> AUTH
    GW --> CMD
    GW --> QRY
    CMD --> EV
    EV --> KAF
    OC -->|"reserve and release"| KAF
    KAF -->|"commands"| IC
    KAF --> QRY
    QRY --> RM
    KAF --> AN
    CMD -.-> EUR
    QRY -.-> EUR
    CMD -.-> CFG
```

## 2. Global class diagram

[`docs/02-class-diagram.md`](../docs/02-class-diagram.md) carries the full set: the read
models and the CQRS packaging of one representative service. The global domain model itself is
reproduced here, because it is the deliverable the subject asks for.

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

Two observations about how it was drawn, because they are the reason the code stays small:

The **command half** of every context has the same four shapes - `Aggregate`, `Commands`,
`Events`, and an `EventPublisher` - and the aggregate is the only class with behaviour.
Commands are records, events are records, and validation lives in the aggregate rather than
in the controller, so a command that arrives by Kafka (the saga's) is checked exactly as a
command that arrives by HTTP.

The **query half** has no behaviour either: `View` entities, `Repository` interfaces, one
`ProjectionService` that switches on the event name, and one `KafkaListener`. The projection
services are the only classes in the system that know about two representations at once, and
that duplication is the price of the pattern: it buys the ability to change a read model
without touching the domain.

The shared `common` module holds what must be identical on both sides of a boundary: the
`EventEnvelope`, the event-name catalogue, the JSON mapper configuration, and the two enums
(`OrderStatus`, `ProductState`) whose persisted names cannot change silently.

## 3. Event store deployment: Axon's store on MySQL, Kafka as the replica

The subject allows either Axon Server or Kafka. This deployment runs **no Axon Server**: the
platform already needs MySQL per context and Kafka for integration, so the event store is
Axon's own and Kafka takes the replication role.

| Concern | Mechanism | What it guarantees |
|---|---|---|
| The aggregate's event log | Axon's `JpaEventStorageEngine` writing `domain_event_entry` in the context's own schema | append-only, ordered per aggregate identifier, committed with the command's unit of work |
| Getting that log out of the service | axon-kafka's `KafkaEventPublisher`, auto-configured by `axon-kafka-spring-boot-starter` | every committed event also lands on `<service>-axon-events`, keyed by aggregate identifier |
| Cross-context facts | plain JSON on the public `*-events` topics | the published language other services are allowed to depend on |

Rebuilding an aggregate is therefore a replay of rows in the service's own database, and
rebuilding a *projection* is a replay of the topic - the two operations a distributed design
has to support independently.

Two details that cost more time than their size suggests:

- Axon's JPA entities must be inside the scanned persistence units, or the first append fails
  because nothing created `domain_event_entry`. Hence
  `@EntityScan(basePackageClasses = DomainEventEntry.class)` on each command application.
- `KafkaEventPublisher` registers itself as a listener for its own processing group, so it
  needs the broker to be reachable at the moment events are published; the publisher's
  confirmation mode is what decides whether a failed publish rolls the command back.

The cost of the arrangement is stated in `README.md` §8 and shaped the processing-group
configuration. The `live` handlers - the saga outbox, the timeout sweeper, the reply
consumer - are pinned to a **subscribing** group:

```yaml
axon:
  eventhandling:
    processors:
      live:
        mode: subscribing
```

Subscribing is the choice that makes publication part of the unit of work: the fact reaches
Kafka before the transaction commits, so a broker failure cannot leave a published event
describing a state that was never stored. The trade is that these handlers only see events
published while the process was up. A tracking processor could resume from its stored token - the JPA store is a `StreamingEventStore` - at the price of that atomicity. Two mechanisms
cover the gap: the timeout sweeper abandons orders that never received a reply, and the
projections are replayable from their topics.

## 4. Customer-Service

`customer-command-service` owns the `Customer` aggregate: creation, e-mail / address / phone
updates, deactivation and reactivation. Each command produces one event and the aggregate
rejects what the domain forbids - updating a deactivated customer, or creating a duplicate.

`customer-query-service` maintains a `customers` table from `customer-events`. The
interesting part is what is *not* there: no password, no roles (those belong to the auth
service, which is deliberately a separate context), and no derived balance or order count.
Those would require consuming another context's stream and would then be wrong during a
rebuild.

A customer's name is copied onto every order that references it. That is not a shortcut, it
is the point of the boundary: an order placed under a name must still show that name after
the customer renames themselves, and the order projection can answer "whose order is this"
without reaching into the customer database. The name change *is* still propagated
(`renameCustomer`), for orders that have not been placed yet.

## 5. Inventory-Service

Two aggregates, `Category` and `Product`, in the command side. Stock is expressed as three
numbers rather than one:

- `quantityInStock` - units physically present,
- `reservedQuantity` - units held by orders that have not shipped,
- available = the difference, derived by `ProductView.getAvailableQuantity()` and never
  stored. Two columns that can disagree are a bug waiting to happen.

Merging them into a single "available" column would hide the state that explains a rejected
reservation, and a reservation is exactly the case where an operator needs to see the
difference.

Reservation is a three-step protocol rather than one subtraction, and each step is an event:

```
ReserveStock      → StockReserved / StockReservationRejected   (hold, stock unchanged)
ConfirmStockDeduction → StockDeducted                          (hold consumed, stock down)
ReleaseStock      → StockReleased                              (hold given back)
```

The command side never blocks: a reservation is accepted or rejected against the aggregate's
own view of the product, and the *reply* travels back to the order side over Kafka. Commands
are keyed by `productId` on the inbound topic, so two orders competing for the last unit are
serialised by the partition instead of racing inside the aggregate.

`StockReservationView` is keyed `orderId|productId`, and the projection writes the whole row
instead of incrementing it. That makes at-least-once delivery harmless: replaying a
reservation event lands the same key with the same quantity.

## 6. Order-Service and the saga

The `Order` aggregate is a state machine over
`CREATED → ACTIVATED → IN_PREPARATION → SHIPPED → DELIVERED`, with `ABANDONED` reachable
before shipment. Two invariants are enforced inside the aggregate, not in a controller:

```mermaid
stateDiagram-v2
    [*] --> CREATED : PlaceOrder
    CREATED --> ACTIVATED : all lines StockReserved
    CREATED --> ABANDONED : any StockReservationRejected
    ACTIVATED --> IN_PREPARATION : Prepare
    IN_PREPARATION --> SHIPPED : Ship confirms the stock deduction
    SHIPPED --> DELIVERED : Deliver
    ABANDONED --> [*]
    DELIVERED --> [*]

    CREATED --> CREATED : StockReserved for some lines only
    ACTIVATED --> ABANDONED : Cancel before shipment
```

*Prices are frozen.* A line stores `unitPrice` and `discount` as they were when the order was
placed, so a later catalogue change cannot reprice a committed order. `lineTotal` is derived
once, at creation.

*Nothing ships without a confirmed hold.* `ShipOrderCommand` on an order still in `CREATED`
is a domain error, which is what makes the asynchronous saga safe to expose to a client.

The saga is choreographed. `OrderSagaOutbox` turns three order events into inventory
commands and nothing else:

| Order event | Inventory command | Purpose |
|---|---|---|
| `OrderPlaced` | `ReserveStock` per line | hold the units |
| `OrderAbandoned` | `ReleaseStock` per compensated line | undo the holds |
| `OrderShipped` | `ConfirmStockDeduction` per line | turn holds into a real deduction |

The compensation list is carried inside `OrderAbandoned`'s payload rather than recomputed.
On a replay the handler therefore releases the same set of lines it released the first time,
instead of reading live inventory state that may have moved in between. That is the
difference between a compensating transaction and a guess.

Completeness is the part choreography does not give you for free: nothing knows the whole
flow, so nothing notices an order whose reservation reply never arrives.
`OrderSagaTimeoutSweeper` keeps the set of orders awaiting a reply and abandons the ones that
exceed `app.saga-timeout-seconds`. Its state is in memory - the event-sourced command side
owns no table of "orders in CREATED older than X", and adding one would contradict the split
the rest of the design rests on. The consequence is bounded and documented: a restart loses
pending timers, not orders, and a lost order is still visible in the read model as `CREATED`.

Inventory replies re-enter the order aggregate through the command bus
(`ActivateOrderCommand` / `AbandonOrderCommand`), so a reply is validated by exactly the same
aggregate rules as an HTTP request - including the "already abandoned" case where the timeout
fires just before the reply lands.

## 7. Technical services

**Eureka** is the registry; the gateway addresses every service as `lb://name`, so no
container needs to know another's host or port. Each client registers a random instance id
and prefers its IP, which is what makes several replicas of one service distinguishable.

**Config Server** runs on the `native` profile and serves YAML from its own classpath - filesystem-backed, no Git server in the topology, and the configuration is versioned by the
repository that already contains the code. One shared `application.yml` sets Kafka
serialisation, `acks=all`, idempotent producers, `auto-offset-reset=earliest` and
record-level acknowledgement; per-service files add only what differs. A key detail: record
acknowledgement is what lets a projector commit its offset only after the row is written,
which turns "at-least-once" into "at-least-once with idempotent writes" instead of
"at-most-once with silent losses".

**API Gateway** (Spring Cloud Gateway, reactive) is the single entry point. Routes are
declared explicitly rather than discovered automatically, because a discovery locator would
have exposed every `/actuator` endpoint of every service. It terminates CORS, validates the
JWT, and enforces `ADMIN` on writes. The path prefix is the routing key, which is why
"orders of a customer" is `/api/orders/by-customer/{id}` and not
`/api/customers/{id}/orders` - the latter would have been routed to Customer-Service.

## 8. Real-time analytics: Kafka Streams, 5-second window

`OrderWindowTopology` reads `order-events-analytics`, keeps `OrderPlaced`, and aggregates
`(count, total)` per customer-independent global key inside a
`TimeWindows.ofSizeWithNoGrace(Duration.ofSeconds(5))` tumbling window.

Three decisions carry the weight:

**A dedicated input topic.** The processor reads a copy of `order-events` rather than the
topic the order projector reads. Same messages, but the analytics group can be rewound to
the beginning of the stream without resetting the projector and duplicating write traffic
behind it.

**Event time, not arrival time.** An `EnvelopeTimestampExtractor` reads `occurredAt` from the
payload. This matters the moment the consumer falls behind: with the broker timestamp, a
backlog replayed hours later would fill windows that belong to the past with the clock time
of the replay, and every historical window would close instantly and identically. With event
time, a replay reconstructs the same five-second buckets the live system produced. The
extractor refuses to move the clock backwards past already-closed windows, so a late-arriving
record cannot retroactively change a published result.

**No grace period, and a registry of closed windows.** Results are written to
`analytics-orders-window` for durability, and mirrored into `ClosedWindowRegistry` for the
dashboard, which exposes the still-open window separately from the closed ones. A quiet
system may never advance a window past its end, so showing only closed windows would mean
showing an empty chart while orders are arriving.

Retention on the state store is twice the window size: enough to serve the recent history the
UI plots, small enough that a state-store restore from the changelog stays cheap.
`at_least_once` processing guarantee is the correct - and only available - setting here, since
the output is a plain topic rather than a transactional producer.

## 9. Frontend: Angular 18

Standalone components, signals for local state, functional guards and interceptors, lazy
`loadComponent` routes. All traffic goes through the gateway; no component knows a service's
port, so security cannot be avoided by choosing a different URL.

Two behaviours exist because of the CQRS split rather than for decoration:

The **orders list and dashboard poll**, and the detail page polls while an order sits in
`CREATED`. The UI shows the projection lag instead of hiding it, which is the only honest way
to demonstrate an eventually consistent system.

The **interceptor replays a request after a token refresh only for `GET`**. A `POST` that
returned 401 may already have reached its aggregate - the failure was in the reply, not
necessarily the request - and replaying it would place the order twice. Refresh is
single-flight, so six parallel 401s produce one token exchange.

The session is held in memory rather than `localStorage`. A refresh is required after a page
reload, which is annoying in a demo and deliberate otherwise: a token in web storage is
readable by any script that gets onto the page.

The analytics page draws one bar per window and fills empty windows with zero-height bars.
Omitting them would make a quiet minute look like a gap in the pipeline.

## 10. Security: OAuth2 / JWT

`auth-service` issues RS256 tokens. Asymmetric signing is the core decision: the gateway
fetches the public half from `/oauth2/jwks` and can verify tokens but cannot mint them. With
an HMAC secret, every component that checks a token could also forge one.

Access and refresh tokens share the key and differ by a `token_type` claim, and `/refresh`
rejects anything that is not a refresh token. Without that check a leaked 30-minute access
token can be exchanged forever, which is the usual way hand-rolled JWT systems end up with
long-lived credentials in the browser.

Passwords are BCrypt(12). An unknown e-mail still costs a full hash comparison against a
throwaway digest, so response time does not reveal which accounts exist, and the failure
body is identical for a wrong address and a wrong password.

Roles are claimed as `roles: ["ADMIN"]` and converted to `ROLE_ADMIN` authorities by a
`JwtAuthenticationConverter` in the gateway - the claim name and the authority prefix have to
agree in two different applications, which is precisely the kind of rule mismatch that
silently makes an authorisation check unreachable.

| Endpoint group | Required |
|---|---|
| `/api/auth/login`, `/refresh`, `/introspect`, JWKS | anonymous |
| `GET /api/orders/**`, `/api/products/**`, `/api/customers/**`, `/api/analytics/**` | authenticated |
| `POST|PUT|PATCH /api/commands/**` | `ROLE_ADMIN` |

The key pair is generated at boot unless a PEM is supplied, which is correct for a demo and
wrong everywhere else; the service logs a warning about it on startup.

## 11. docker-compose

Nineteen containers, and the interesting content is in the ordering and the addresses. The
last two are the Kafka UI and a database browser: a demonstration goes better when the person
watching can see the topics and the projection tables instead of trusting a log.

Kafka exposes **two client listeners** - `kafka:9092` for containers, `localhost:9092` for a
service started from an IDE. One advertised address cannot serve both, because `kafka` does
not resolve outside the compose network.

Topics are created by a **one-shot container** with `auto.create.topics.enable=false`. A typo
in a topic name then fails at startup instead of silently forking a second stream nobody
consumes - the easiest way to lose events while every dashboard still looks green.

The **command sides have no MySQL dependency**. They persist only their event stream; giving
them a database `depends_on` would make the compose file state something about the
architecture that the code does not do.

Every Spring service receives the same environment anchor (`KAFKA_BOOTSTRAP_SERVERS`,
`EUREKA_SERVER`, `CONFIG_URI`, the JWKS URL) because inside the network nothing is reachable
at `localhost`. A gateway left pointing at `localhost:9000` rejects every token it is handed.

---

## Requirement → implementation

| Deliverable | Where it lives |
|---|---|
| 1. Technical architecture | `docs/01-architecture.md`, this report §1 |
| 2. Global class diagram | `docs/02-class-diagram.md`, report §2 |
| 3. Axon Server **or** Kafka | `docker-compose.yml` (KRaft broker + topic init), Axon's JPA event store per command side (`@EntityScan` on `DomainEventEntry`, datasource in `config-server/src/main/resources/config/`), `axon.kafka` replication |
| 4. Customer-Service | `customer-command-service/`, `customer-query-service/` |
| 5. Inventory-Service | `inventory-command-service/`, `inventory-query-service/` |
| 6. Order-Service | `order-command-service/` (aggregate + `saga/`), `order-query-service/` |
| 7. Technical services | `eureka-server/`, `config-server/`, `api-gateway/`, `config-server/src/main/resources/config/` |
| 8. Kafka Streams analytics | `analytics-service/` (`streams/OrderWindowTopology`, 5 s window) |
| 9. Frontend | `frontend/` (Angular 18, nginx) |
| 10. OAuth2 / JWT security | `auth-service/`, `api-gateway/…/security/GatewaySecurityConfig.java` |
| 11. docker-compose | `docker-compose.yml`, `.env`, `docker/service.Dockerfile`, `.dockerignore` |

## What would change first, if this were not an exam

An outbox row written in the same transaction as the append and drained by a tracking
processor: that keeps the atomic publication the subscribing group has today *and* gains the
restart-safety a stored token brings. The same table would hold the saga's pending set, so an
order mid-flight survives a crash instead of depending on an in-memory timer. Testcontainers
covering the saga's four interleavings - reply-before-timeout, timeout-before-reply, duplicate
reply, and rejected reservation. A refresh-token store in the auth service so a session can
actually be revoked.
