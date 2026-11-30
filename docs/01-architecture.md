# 1. Technical architecture

## 1.1 Architectural style

Event-driven microservices, each one split into an independent **command side** and
**query side**, with three data roles that are usually conflated into two:

| Role | Mechanism | Guarantee |
|---|---|---|
| **Event store** (event sourcing) | Axon's `JpaEventStorageEngine` appending to `domain_event_entry` inside the context's own MySQL | Append-only source of truth for one aggregate type, committed with the command; replay rebuilds the aggregate's in-memory state |
| **Event log replication** | `axon-kafka`'s `KafkaEventPublisher`, auto-configured, one private `<service>-axon-events` topic per context | The event stream leaves the service's boundary, ordered per aggregate identifier, without any consumer touching that service's tables |
| **Integration bus** (CQRS projection + choreography) | Plain JSON events on public `<service>-events` topics | At-least-once delivery, consumed by query sides, the saga and Kafka Streams |

The private topics are **internal** to a bounded context and their payload is Axon's own
serialised `EventMessage`. The public topics are the **published language** of the context —
stable JSON that other contexts are allowed to depend on. Keeping them apart means the
aggregate internals can be refactored without breaking any consumer. Rebuilding an aggregate
replays the table; rebuilding a projection replays the topic.

## 1.2 Topology

```
                         ┌────────────────┐
                         │   Angular 18   │  :4200
                         └───────┬────────┘
                                 │ HTTP (JWT bearer)
                         ┌───────▼────────┐
                         │  API GATEWAY   │  :8080  Spring Cloud Gateway
                         │  + JWT filter  │         cross-cutting security
                         └───────┬────────┘
             ┌───────────────┬───┴────┬────────────────┐
             ▼               ▼        ▼                ▼
      auth-service   customer/query  inventory/query  order/query   → read models
        :9000              :9181          :9182           :9183
                                                       :9084 analytics

  client ──POST──▶ gateway ──▶ */command ──▶ Axon aggregate ──append──▶ MySQL domain_event_entry
                                   │                    └──replicate──▶ *-axon-events
                                   └──publish JSON──▶ *-events ──▶ query side / saga / Kafka Streams

  Technical plane:  Eureka :8761  (discovery)     Config Server :8888 (native, filesystem)
  Data plane:       Kafka :9092   (KRaft)         MySQL ×3 (one schema per aggregate owner)
```

## 1.3 Service inventory

| Module | Port | Responsibility |
|---|---|---|
| `eureka-server` | 8761 | Service registry |
| `config-server` | 8888 | Externalised config, `native` profile → filesystem |
| `api-gateway` | 8080 | Single entry point, route by path, JWT validation, CORS |
| `auth-service` | 9000 | Login, RSA-signed JWT access + refresh, roles |
| `customer-command-service` | 9081 | `Customer` aggregate lifecycle |
| `customer-query-service` | 9181 | `customers` read model, REST queries |
| `inventory-command-service` | 9082 | `Category`/`Product` aggregates, stock reservation |
| `inventory-query-service` | 9182 | `products`/`categories` read model |
| `order-command-service` | 9083 | `Order` aggregate + choreography **saga** |
| `order-query-service` | 9183 | `orders`/`order_lines` read model |
| `analytics-service` | 9084 | Kafka Streams, 5-second tumbling window |
| `frontend` | 4200→80 | Angular SPA |

## 1.4 Design decisions and their cost

**Why Axon's own event store rather than Axon Server.** The subject allows either. Axon
Server is the better *store* — gap-free tracking tokens, automatic snapshots, a console — but
it is a second event backbone with its own failure mode, and this stack already runs MySQL
per context plus Kafka for projection, choreography and stream processing. So the aggregate
log stays in Axon's JPA store inside the context's own schema, and `axon-kafka` publishes
that same log to Kafka. The price: nothing manages the replication for you, and offset
management becomes our problem — Spring Kafka commits offsets after the projection
transaction, and the topic's `retention.ms` caps how far back a full rebuild can replay.
See §3 of the report.

**Why database-per-service with three MySQL containers.** A shared schema would let a
query side JOIN across contexts and quietly reintroduce the coupling the whole design is
meant to remove. Three containers cost RAM (~450 MB each); `README.md` explains how to
collapse them into one instance with three schemas if the machine is small.

**Why choreography rather than orchestration for the saga.** `order-command` emits
`StockReserved`/`StockReservationRejected` and reacts to them; nobody holds the flow.
This is the natural fit for an event-driven brief and it exercises the compensation path
visibly. The cost is that the workflow is not readable in one class — the state machine the code
deliberately does not carry is written out in §6 of `report/RAPPORT.md`.

**Why JWT at the gateway and not in each service.** Validating the same RSA signature in
nine Spring applications duplicates work and multiplies the key-rotation surface. The
gateway verifies once and forwards `X-User-Id`/`X-User-Roles`; internal ports stay
unpublished in a real deployment. This is a *trust-the-gateway* model, so the honest
caveat is that a client able to reach port 9181 directly bypasses authorisation.

**Sync vs async.** Every cross-context interaction is an event. There is no blocking
call from one service to another, so no cascading timeout, and the query sides keep
serving reads while a command side is down — at the cost of **eventual consistency**,
which is user-visible: an order shows `CREATED` for a few hundred milliseconds before
the saga moves it to `ACTIVATED`.

## 1.5 Consistency, delivery and failure

| Concern | Position taken |
|---|---|
| Read-your-own-write | Not guaranteed across contexts. The SPA polls the order until the projection catches up. |
| Delivery semantics | At-least-once. Consumers must therefore be **idempotent** — every projection uses an upsert keyed by aggregate id, every saga step checks current status first. |
| Ordering | Per-key only. Kafka orders events sharing a message key (the aggregate id); two different orders may interleave, which is fine because they are independent. |
| Poison messages | `DeadLetterPublishingRecoverer`, 3 retries, topic `<name>.DLT`. |
| Event schema drift | Every public event carries `eventType`, `aggregateId`, `occurredAt`, `schemaVersion`. Consumers ignore unknown types instead of crashing. |
| Replay | Drop the read table, reset the consumer group offset to the earliest, restart the query side. |

## 1.6 Cross-cutting

OpenFeign is absent on purpose — it would reintroduce synchronous coupling. `spring-boot-starter-actuator`
exposes health/metrics, Micrometer traces a correlation id (`X-Correlation-Id`, echoed in
every event envelope) so a command can be followed across topics into its projections.
