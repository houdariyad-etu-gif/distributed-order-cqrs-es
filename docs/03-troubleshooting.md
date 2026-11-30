# 3. Troubleshooting runbook

What to look at when a part of the stack does not behave, in the order it is likely to go
wrong. Every command assumes `docker compose up -d` was run from the repository root.

## 3.1 The build fails with `PKIX path building failed`

An antivirus or corporate proxy intercepting TLS presents its own certificate chain. `curl`
and browsers accept it because the Windows certificate store contains its root; the JDK does
not look there by default.

```bash
MAVEN_OPTS="-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT" ./mvnw install -DskipTests
```

or persist it in `%USERPROFILE%\.m2\settings.xml` via `<proxies>`/`JAVA_TOOL_OPTIONS`. The
same applies to IntelliJ: *Settings → Build Tools → Maven → Runner → VM Options*.

Node has the same problem with its own symptom — `npm install` neither errors nor finishes, and
`UNABLE_TO_VERIFY_LEAF_SIGNATURE` appears only when a request times out. Node ships its CA store
rather than reading Windows', so point it there instead of turning verification off:

```bash
NODE_OPTIONS=--use-system-ca npm ci        # not: npm config set strict-ssl false
```

## 3.2 Something is already on a port

The stack publishes 4200, 8080, 8761, 8888, 9000, 8081-8084, 8181-8183, 9092, 9098, 9099 and
3307-3309. XAMPP/WAMP typically owns 3306 and 8080.

```bash
docker compose down
# edit .env — every host port is a variable, nothing has to be edited in a service
docker compose up -d
```

The internal ports never change; only the host side is configurable.

## 3.3 A service is up but not registered

```bash
curl -s localhost:8888/order-query-service/default | head -30   # config served?
open http://localhost:8761                                       # instance listed?
docker compose logs --tail=50 order-query
```

Three distinct failures look the same from outside:

- **Config server unreachable** → the service still starts (`optional:configserver:`) but with
  its built-in defaults, which point at `localhost` databases and brokers. Look for
  `Connection refused` against `localhost:3306` in the log.
- **Eureka unreachable** → the service registers nothing and the gateway answers 503 for its
  routes. The gateway's log says `No instances available for <name>`.
- **Kafka unreachable** → producers throw on send, projections stay silent, and the analytics
  window never advances.

## 3.4 A topic does not exist

`auto.create.topics.enable=false`, so a misspelled topic fails at startup instead of forking a
new stream. If topics are missing (the volume was pruned, or `topic-init` was skipped):

```bash
docker compose up -d --force-recreate topic-init
docker exec dos-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
```

## 3.5 An order stays in `CREATED`

`CREATED` means the aggregate accepted the order and the inventory reply has not come back. In
probability order:

1. **`inventory-command-service` is down or not consuming.** Check
   `docker compose ps inventory-command`, then
   `docker exec dos-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --describe --topic inventory-commands`.
2. **The product does not exist or has insufficient stock** — the reply is
   `StockReservationRejected`, which abandons the order. The order's `failureReason` column in
   `/api/orders/{id}` carries the reason; the analytics of it are in `/api/orders/stats`.
3. **The reply arrived after the timeout sweep had already abandoned it.** Expected behaviour:
   the aggregate rejects the late activation, and the order stays `ABANDONED`. Raise
   `app.saga-timeout-seconds` in `config/order-command-service.yml` only if inventory is
   genuinely slow.

The sweep itself is visible in the command service log as
`Order <id> timed out waiting for stock confirmation after <n>s — abandoning`.

## 3.6 The read model lags or looks wrong

Lag is normal and bounded: a projection is a consumer of a topic.

```bash
docker exec dos-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
  --describe --group order-query-projector
```

`LAG` is the number of events not yet applied. Rebuild a projection by rewinding it
(README §6); every projector writes with a deterministic key and replaces the row instead of
incrementing it, so replaying is safe.

If a message is malformed beyond repair it is copied to `<topic>.DLT` and the group keeps
moving. A non-empty DLT means a producer changed its payload shape:

```bash
docker exec -it dos-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic order-events.DLT --from-beginning --max-messages 5
```

## 3.7 Every request answers 401

The gateway verifies tokens against the auth service's JWKS. Two ways to break it:

- **The auth service restarted.** With no PEM configured it generates a new key pair, so old
  tokens are invalid and the gateway must refetch the JWKS. Restarting the gateway forces it.
- **The issuer does not match.** `app.security.issuer` in `config/api-gateway.yml` must equal
  the `iss` claim, which is `app.jwt.issuer` in `config/auth-service.yml`. Both default to
  `distributed-order-system`, and `APP_JWT_ISSUER` in `.env` sets both — set it on one side
  only and everything is rejected.

```bash
curl -s localhost:9000/oauth2/jwks | head -c 200   # key published?
TOKEN=$(curl -s localhost:8080/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@dos.ma","password":"admin123"}' | jq -r .accessToken)
curl -s -H "Authorization: Bearer $TOKEN" localhost:8080/api/orders/recent
```

## 3.8 A write answers 403

The gateway requires `ROLE_ADMIN` on `/api/commands/**`. The role comes from the `roles` claim
of the token, converted to a `ROLE_`-prefixed authority by the gateway's converter. Sign in as
`admin@dos.ma`, not `customer@dos.ma`, and confirm the claim is there:

```bash
echo "$TOKEN" | cut -d. -f2 | base64 -d 2>/dev/null | jq .roles
```

## 3.9 The analytics page shows nothing

- The 5-second window only closes when a later event pushes the watermark forward.
  `/api/analytics/stream` therefore returns `current` (still open) separately from `closed`.
  Placing one order and waiting may show one open window and zero closed ones until a second
  order arrives.
- The processor reads `order-events-analytics`, not `order-events`. A producer that was
  reconfigured to publish only to `order-events` leaves the topology idle and healthy.
- Windows are keyed on `occurredAt` from the payload. If a producer omits that field, the
  broker timestamp is used and replayed backlogs land in the wrong buckets.

## 3.10 Reaching the Swagger UI

Each business service publishes its own OpenAPI document on its own published port, bypassing
the gateway by design:

```
http://localhost:8083/swagger-ui.html     order command
http://localhost:8183/swagger-ui.html     order query
http://localhost:8082/swagger-ui.html     inventory command
...
```

Nothing behind those URLs is authenticated, which is why they are not routed through the
gateway and why the gateway remains the only entry point a client should use.

## 3.11 Six failures actually hit while bringing the stack up

These are not hypothetical; each one stopped this stack and each was fixed in this repository.

1. **`bitnami/kafka:3.7: not found`.** Bitnami delisted its Kafka images, so every `docker
   compose up` on a fresh machine failed before a container started. The compose file now uses
   `apache/kafka:4.2.2`, whose environment names are `KAFKA_*` rather than Bitnami's
   `KAFKA_CFG_*`, whose data directory is `/var/lib/kafka/data`, and whose scripts are only on
   `PATH` as `/opt/kafka/bin/...`. With a single broker, `KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR`,
   `KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR` and `KAFKA_TRANSACTION_STATE_LOG_MIN_ISR`
   must all be `1`; otherwise the broker cannot create its own group-metadata topic and no
   consumer ever commits an offset.

2. **`syntax error near unexpected token` in `topic-init`.** The command block was a folded
   YAML scalar (`>`). Lines indented deeper than the first keep their newlines under folding, so
   the shell received a `for` loop cut in half. It is a literal block (`|`) now. Symptom: the
   container exits `2` while the broker looks perfectly healthy.

3. **`No enum constant ...Mode.subscribed`.** The Axon event-processing mode is
   `SUBSCRIBING` / `TRACKING` / `POOLED`. Writing `subscribed` fails property binding at startup,
   which is a configuration error, not a framework one — the stack dies before the first command.

4. **`Table 'customer_db.domainevententry' doesn't exist`.** Axon's `DomainEventEntry` is mapped
   through Hibernate's physical naming strategy, so the table is `domain_event_entry`, alongside
   `domain_event_entry_seq` and `snapshot_event_entry`. Inspect the log with
   `select aggregate_identifier, sequence_number, payload_type, type from domain_event_entry;`
   rather than guessing the camel-case name.

5. **`Can't bind to 'routerLink' since it isn't a known property of 'a'`.** A standalone
   component uses `[routerLink]` in its template without `RouterLink` in its `imports` array. Angular
   reports it per binding, so one missing import looks like five unrelated errors.

6. **`Property 'name' comes from an index signature, so it must be accessed with ['name']`.** A
   form draft declared `Record<string, any>` cannot be bound as `draft.name` under strict
   templates. The fix is the type, not the syntax: declare it as the `Partial<Product>` or
   `Partial<Category>` the API service already accepts.

A related trap when running a service from an IDE against the compose broker: the host port is
`${KAFKA_PORT}` — `9092` by default — while `9094` is only the container-side port of the
external listener. Pointing `KAFKA_BOOTSTRAP_SERVERS` at `localhost:9094` connects to nothing and
commands hang until the producer's `max.block.ms` expires.

## 3.12 Prove the write side without the frontend

The whole command path for one aggregate, with only the broker, one MySQL and the jar running:

```bash
docker compose up -d kafka topic-init mysql-customer
java -jar customer-command-service/target/customer-command-service-1.0.0.jar \
  --spring.cloud.config.enabled=false --eureka.client.enabled=false \
  --spring.datasource.url=jdbc:mysql://localhost:3307/customer_db \
  --spring.datasource.username=dos --spring.datasource.password=passwd \
  --axon.kafka.bootstrap-servers=localhost:9092 \
  --axon.kafka.default-topic=customer-axon-events

curl -s -X POST localhost:9081/api/commands/customers -H 'Content-Type: application/json' \
  -d '{"customerId":"smoke-1","fullName":"Houda Test","address":"ENSET Mohammedia",
       "email":"houda.test@example.ma","phone":"+212600000001"}'   # -> 202 ACCEPTED
```

Three artefacts should then exist, one per mechanism the design claims:

| Where | What proves |
|---|---|
| `domain_event_entry` in `customer_db` | Event sourcing: one append per event, keyed by aggregate id and sequence number |
| topic `customer-axon-events` | The Axon replica: the aggregate's own event stream, in Axon's serialisation |
| topic `customer-events` | The published language: the JSON envelope other contexts and the projections consume |

If the HTTP call takes tens of seconds instead of a couple, read the log for
`Bootstrap broker ... disconnected` — the command did succeed, but only after a producer
retried its way to a reachable broker.
