# Distributed Order System: CQRS + Event Sourcing on Kafka

An order-management platform built as three event-driven microservices - **Customer**,
**Inventory**, **Order** - where every service is split into an independent command
application and query application, each command side keeps its aggregate's event log in
Axon's event store on its own MySQL and replicates that log to Kafka, and a Kafka Streams
processor counts orders over a tumbling 5-second window.

Spring Boot 3.3.4 · Spring Cloud 2023.0.3 · Axon Framework 4.9.4 (+ axon-kafka 4.9.0) ·
Kafka 4.2 (KRaft, apache/kafka image) · MySQL 8.4 · Java 21 · Angular 18

## 1. Architecture at a glance

```mermaid
flowchart LR
    SPA["Angular SPA :4200"]
    GW["API Gateway :8080"]
    AUTH["auth-service :9000"]
    KAF{{"Kafka topics"}}
    RM[("read model tables")]
    AN["analytics-service"]

    subgraph C ["Command side: Axon aggregates"]
        CC["customer-command"]
        IC["inventory-command"]
        OC["order-command"]
    end

    subgraph ES ["Event store: one MySQL per context"]
        EV[("domain_event_entry")]
    end

    subgraph Q ["Query side: JPA projections"]
        CQ["customer-query"]
        IQ["inventory-query"]
        OQ["order-query"]
    end

    SPA -->|"Bearer JWT"| GW
    AUTH -.->|"JWKS"| GW
    GW -->|"commands"| C
    GW -->|"queries"| Q
    C -->|"append"| ES
    C -->|"replicate and publish"| KAF
    OC -->|"reserve and release"| KAF
    KAF -->|"project"| Q
    Q --> RM
    KAF -->|"analytics feed"| AN
```

Writes never touch a read table and reads never touch an aggregate: the only thing the two
sides share is the event stream. `docs/01-architecture.md` gives the same topology with the
reasoning per edge, `docs/02-class-diagram.md` the models inside each box.

## 2. Quick start

```bash
docker compose up -d --build  # 19 containers
```

First build compiles every Maven module inside its own image and takes several minutes.
Startup is ordered: Kafka → topics → registry → config server → services.

```bash
# wait until the gateway is answering
curl -s localhost:8080/actuator/health

open http://localhost:4200      # the SPA
open http://localhost:8761      # Eureka: 10 Spring apps registered
open http://localhost:8084/api/analytics/stream   # live 5-second windows
open http://localhost:9099      # Kafka UI: topics, lag, messages
open http://localhost:9098      # Adminer: the three projection databases
```

Sign in with `admin@dos.ma` / `admin123` (writes allowed) or `customer@dos.ma` /
`customer123` (reads only - the gateway rejects its commands with 403).

Every business service also publishes its own API document, on its own port and outside the
gateway: `http://localhost:8183/swagger-ui.html` for the order read side, for instance.

## 3. Walkthrough without the UI

```bash
TOKEN=$(curl -s localhost:8080/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@dos.ma","password":"admin123"}' | jq -r .accessToken)
AUTH=(-H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json')

# catalogue
curl -s "${AUTH[@]}" localhost:8080/api/commands/inventory/categories \
  -d '{"name":"Laptops","description":"Portable workstations"}' | jq
curl -s localhost:8080/api/categories -H "Authorization: Bearer $TOKEN" | jq '.[0].id'

PRODUCT=$(curl -s "${AUTH[@]}" localhost:8080/api/commands/inventory/products \
  -d '{"name":"ThinkPad T14","price":1200.00,"quantityInStock":5,"state":"AVAILABLE","categoryId":"<id>"}' \
  | jq -r .productId)

# customer
curl -s "${AUTH[@]}" localhost:8080/api/commands/customers \
  -d '{"fullName":"Houda","email":"houda@example.ma","address":"Mohammedia","phone":"0600000000"}' | jq

# order: returns 202 while the stock reservation is still in flight
curl -s "${AUTH[@]}" localhost:8080/api/commands/orders \
  -d "{\"customerId\":\"<id>\",\"deliveryAddress\":\"Mohammedia\",\"deliveryDate\":\"2026-12-20T10:00:00\",
       \"lines\":[{\"productId\":\"$PRODUCT\",\"quantity\":2,\"unitPrice\":1200.00,\"discount\":50.00}]}" | jq
```

Follow it across the two sides:

```bash
curl -s -H "Authorization: Bearer $TOKEN" localhost:8080/api/orders/recent | jq '.[0].status'
# CREATED    → the order exists, inventory has not answered yet
# ACTIVATED  → holds confirmed, the saga is done
```

Then `…/api/commands/orders/{id}/shipment` - the stock is finally deducted, not held:

```bash
curl -s -H "Authorization: Bearer $TOKEN" localhost:8080/api/products/$PRODUCT | jq '{quantityInStock,reservedQuantity}'
```

## 4. Ports

| Host | Container | Service |
|---|---|---|
| 4200 | 80 | Angular SPA (nginx, proxies `/api` to the gateway) |
| 8080 | 8080 | API gateway - the only entry point the client uses |
| 9000 | 9000 | auth-service (JWT, JWKS) |
| 8761 | 8761 | Eureka |
| 8888 | 8888 | Config server (`native` profile, filesystem) |
| 8081 / 8181 | 9081 / 9181 | Customer command / query |
| 8082 / 8182 | 9082 / 9182 | Inventory command / query |
| 8083 / 8183 | 9083 / 9183 | Order command / query |
| 8084 | 9084 | Kafka Streams analytics |
| 9092 | 9094 | Kafka (host listener; containers use `kafka:9092`) |
| 3307 / 3308 / 3309 | 3306 | MySQL customer / inventory / order |
| 9099 | 8080 | Kafka UI - loopback only, no authentication |
| 9098 | 8080 | Adminer - loopback only, connects to any of the three MySQL hosts |

## 5. Topics

| Topic | Written by | Read by | Why it exists |
|---|---|---|---|
| `customer-axon-events` | customer command (Axon's Kafka publisher) | anyone replaying the log | replication of the `Customer` event stream out of MySQL |
| `inventory-axon-events` | inventory command | anyone replaying the log | replication of the `Category`/`Product` event stream |
| `order-axon-events` | order command | anyone replaying the log | replication of the `Order` event stream |
| `customer-events` | customer command | order query | reference data (name changes) |
| `inventory-events` | inventory command | order query | reference data (price/name) |
| `order-events` | order command | order query | the order read model |
| `inventory-commands` | order saga | inventory command | the choreography's write channel |
| `order-events-analytics` | order command | Kafka Streams | so a backfill cannot slow the projector |
| `analytics-orders-window` | Kafka Streams | anyone | durable window results |

## 6. Run one service from an IDE

The compose file publishes a second Kafka listener on `localhost:9092`, so infrastructure
can stay in Docker while a service runs in the IDE:

```bash
./mvnw install -DskipTests      # once; mvnw needs no Maven installation
docker compose up -d kafka topic-init mysql-customer mysql-inventory mysql-order \
                    eureka-server config-server
./mvnw -pl order-command-service spring-boot:run
```

If dependency resolution fails with `PKIX path building failed`, an intercepting antivirus or
proxy certificate is being rejected by the JDK: run with
`MAVEN_OPTS="-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT"` (see
[`docs/03-troubleshooting.md`](docs/03-troubleshooting.md#31-the-build-fails-with-pkix-path-building-failed)).

Every address in `config-server/src/main/resources/config/` keeps a `localhost` default,
so no configuration file needs editing for this.

## 7. Rebuilding a read model

The projections are derived, never authoritative. To rebuild one, reset its consumer
offsets to the beginning of its topic:

```bash
docker compose stop order-query
docker exec dos-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
  --group order-query-projector --reset-offsets --to-earliest --topic order-events --execute
docker compose up -d order-query
```

Every projector writes with a deterministic key (`orderId`, `orderId|orderLineId`) and a
full replacement of the row rather than an increment, so replaying a week of events yields
the same tables it produced the first time.

## 8. Known limits

Written deliberately, in the order they will bite:

- **The command sides use a *subscribing* Axon processing group.** Subscribing means the
  handlers run inside the committing unit of work, so a Kafka failure rolls the command
  back instead of publishing a fact for a state that was never stored. The price is that
  they only see events published while the process was up: a tracking processor could
  resume from its stored token - Axon's JPA event store *is* a `StreamingEventStore` - but
  it would give up that atomicity. The order-timeout sweeper and the replay procedure
  above are the compensations.
- **Delivery is at-least-once, not exactly-once.** Handled by making writes idempotent
  rather than by transactions across topics.
- **The saga has no orchestrator and no state table.** Its pending set lives in memory,
  so a command-service restart abandons no order that was mid-flight - it simply lets the
  timeout sweep miss it until the order is touched again.
- **The JWT key is generated at boot** unless `APP_JWT_PRIVATE_KEY_PEM` is set, so a
  restart invalidates tokens and the gateway refetches the JWKS.
- **No automated tests ship with this repository.** Verification is the walkthrough in §3
  plus the endpoints under `/actuator/health`.
- **Roles are coarse**: `ADMIN` may issue commands, `USER` may read. The gateway is the
  single place that enforces it.

## 9. Repository layout

```
common/                     shared events, envelopes, JSON config, domain enums
eureka-server/  config-server/  api-gateway/  auth-service/
customer-command-service/   customer-query-service/
inventory-command-service/  inventory-query-service/
order-command-service/      order-query-service/
analytics-service/          Kafka Streams topology + dashboard endpoints
frontend/                   Angular 18 standalone components, served by nginx
docs/                       architecture · class diagrams · troubleshooting
report/                     design report, one section per deliverable
config-server/src/main/resources/config/   every service's externalised configuration
docker/service.Dockerfile   one parameterised image definition for all Spring services
.editorconfig .gitattributes .gitignore     indentation, line endings, ignored paths
LICENSE                                     the usual permissive licence, so the repo is
                                            not "all rights reserved" by default
```

`docs/01-architecture.md` explains the topology, `docs/02-class-diagram.md` the domain
model, and `report/RAPPORT.md` the reasoning behind each design decision.
