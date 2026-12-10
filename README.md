# Media Asset Tracker

A small backend that tracks sports highlight clips from the moment they arrive to the moment they're published. Every clip moves through a fixed set of states (received, processing, ready, published, failed), and the API refuses moves that make no sense, like publishing a clip that never finished processing. Each status change goes out as a Kafka event. A second service, written in Kotlin, reads those events, sends every published clip to its destinations, records how each send went, retries when one fails and sets aside events it can't handle. Both services report their health, publish metrics and log in JSON, with an on-call runbook and alerts tested by breaking the system on purpose. A small React page lists every clip with its status, history and deliveries. It's a scaled-down version of the work behind a media platform: get the asset in, prove it's ready, send it out, and know when something is stuck.

All clips are made-up sample data. There's no live sports feed and no API keys.

**Status:** All 6 milestones done (set-up, clip API, containers, Kafka events, distribution service, production readiness), December 2026. The React clips page, the first stretch goal, is done too.

## How it fits together

```text
browser --> web (React page, nginx) --/api-----------> asset-api
                                    --/distribution--> distribution-service

client --REST--> asset-api (Java) -------> PostgreSQL
                     |                    (clips, history, outbox)
                     | outbox relay sends
                     | clip-status-changed events
                     v
                   Kafka --> distribution-service (Kotlin) ---> PostgreSQL
                     ^         sends published clips,    (deliveries,
                     |         retries failed sends       processed events)
                     |              |
                     +-- clip-status-changed.DLT <-- events that still fail
```

All six pieces run together in Docker Compose. The two services never call each other or share a database; Kafka is the only link between them, so either one can be down or redeployed without the other noticing.

## Tech

- Java 21 (asset-api) and Kotlin 2 (distribution-service), both on Spring Boot 4 and Maven
- PostgreSQL 17, one database per service, run in Docker Compose, with each schema managed by Flyway migrations
- OpenAPI docs generated from the code by springdoc
- Docker: a two-stage image per service (JDK to build, JRE only to run) that runs as a non-root user, with a readiness health check
- Kafka 4 in KRaft mode, with a status event for every clip move, sent through a transactional outbox so no event is lost or sent for a change that rolled back
- Spring Kafka retries with exponential backoff and a dead-letter topic for events that can't be delivered
- Testcontainers: the tests start a real Kafka broker (and, for distribution-service, a real PostgreSQL) in Docker
- Spring Boot Actuator health checks with liveness and readiness probes, Micrometer metrics for Prometheus, and structured JSON logs (Elastic Common Schema)
- Prometheus alert rules, unit-tested with promtool, each linked to a section of the [on-call runbook](docs/runbook.md)
- React 19 and TypeScript, built with Vite, tested with Vitest and Testing Library, and served by nginx, which also passes the page's API calls to the two services
- GitHub Actions on every push: tests both services against real PostgreSQL and Kafka, then builds both images, starts the full stack, moves a clip, reads its events off the topic, checks a published clip reached every destination, runs game-day drills that take Kafka and a destination down on purpose, and lints, type-checks, tests and builds the clips page

## Run it locally

### The whole stack, one command

You only need Docker Desktop.

```bash
docker compose up --build
```

This builds both service images, starts both databases and Kafka, and starts each service once what it needs is healthy. Then open http://localhost:8080/actuator/health (asset-api) and http://localhost:8081/actuator/health (distribution-service). Each should return `"status":"UP"` with its database listed as UP.

The clips page is at http://localhost:3000. The API docs are at http://localhost:8080/swagger-ui.html, where you can try every endpoint from the browser.

Stop it with `docker compose down`. Data stays in Docker volumes; `docker compose down -v` clears it.

### While coding

You need JDK 21 and Docker Desktop. Start only PostgreSQL and Kafka and run the app from Maven, so changes show up without rebuilding the image:

```bash
docker compose up -d postgres kafka   # starts the database and Kafka only
cd asset-api
./mvnw spring-boot:run                # on Windows: .\mvnw.cmd spring-boot:run
```

To run the tests, keep PostgreSQL running and Docker Desktop open, then use `./mvnw verify` (on Windows: `.\mvnw.cmd verify`). The tests start their own Kafka broker in Docker with Testcontainers.

distribution-service works the same way from its own folder, against its own database:

```bash
docker compose up -d distribution-db kafka
cd distribution-service
./mvnw spring-boot:run                # runs on port 8081
```

Its tests need only Docker Desktop: they start their own Kafka and PostgreSQL.

The clips page needs Node 22, with both services running (from Compose or Maven):

```bash
cd web
npm install
npm run dev                           # http://localhost:3000, reloads as you edit
npm test                              # the page's tests
```

`npm run build:demo` builds a copy that runs on made-up sample data with no services at all, for showing the page on its own.

## API

| Method | Path | What it does |
| --- | --- | --- |
| POST | /api/v1/clips | Create a clip (title, sport, event, duration, source) |
| GET | /api/v1/clips/{id} | Get one clip |
| GET | /api/v1/clips?status=&sport= | List clips, filtered and paged |
| PATCH | /api/v1/clips/{id} | Update a clip's details (not its status) |
| POST | /api/v1/clips/{id}/transitions | Move a clip to a new status |
| GET | /api/v1/clips/{id}/history | See every status change |
| DELETE | /api/v1/clips/{id} | Delete a clip that is received or failed |

Errors come back as RFC 9457 problem details. An illegal move returns 409 with the clip's current status and the moves it allows.

A Postman collection that exercises every endpoint, with tests for each request, is in [docs/postman](docs/postman/media-asset-tracker.postman_collection.json). Import it into Postman and run the folders in order against a local stack.

### Status rules

| From | Can move to |
| --- | --- |
| received | processing, failed |
| processing | ready, failed |
| ready | published, failed |
| failed | received (retry) |
| published | nothing (final) |

A move to failed must include a reason.

## Events

Every status change, including a clip's arrival, puts one event on the `clip-status-changed` topic. The message key is the clip's id, so all of a clip's events land on the same partition and arrive in order.

```json
{
  "eventId": "745ab273-9129-416b-97ef-eee478ba57e3",
  "eventType": "clip.status-changed",
  "schemaVersion": 1,
  "clipId": "28c660af-54dd-4984-a457-7afe4a1b23f1",
  "fromStatus": "received",
  "toStatus": "processing",
  "reason": null,
  "title": "CI smoke test",
  "sport": "Basketball",
  "occurredAt": "2026-12-03T20:40:43.118Z"
}
```

`fromStatus` is null on a clip's first event. `reason` is filled in on a move to failed.

How an event gets out: the status change, its history row and an `outbox_events` row are saved in one database transaction. A background relay in asset-api then sends unsent rows to Kafka, oldest first, and marks each one sent once Kafka acknowledges it. If Kafka is down, the API keeps working and events wait in the table until it's back. Delivery is at least once, so a consumer should skip an `eventId` it has already seen.

To watch events while the stack runs:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:19092 --topic clip-status-changed --from-beginning \
  --formatter-property print.key=true
```

## Distribution

distribution-service reads every event on `clip-status-changed`. Only a move to `published` matters to it; every other status is noted and skipped. A published clip is sent to each destination (web, mobile-app and social; the sends are simulated, since the real destinations are out of scope) and each try is saved as a delivery.

- **Duplicates:** an event whose `eventId` was already handled is skipped, so Kafka's at-least-once delivery never sends a clip twice.
- **Retries:** if a destination fails, the event is retried after 1, 2 and 4 seconds. Destinations that already have the clip are skipped on a retry.
- **Dead-letter topic:** if a destination still fails after the last retry, the event is copied to `clip-status-changed.DLT` with the error in its headers, its delivery is marked `DEAD_LETTERED`, and the service moves on to the next event. A message that isn't a readable event, or has an event type or schema version this service doesn't know, goes there right away with no retries.

| Method | Path | What it does |
| --- | --- | --- |
| GET | /api/v1/deliveries?clipId= | List a clip's deliveries: destination, status (SENT, FAILED, DEAD_LETTERED), attempts and the last error |

To watch the retries and the dead-letter topic, start the stack with one destination set to fail:

```bash
SIMULATED_FAILURES=social docker compose up --build
```

Publish a clip, and its social delivery ends as `DEAD_LETTERED` after 4 attempts while web and mobile-app show `SENT`. To read the dead-letter topic:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:19092 --topic clip-status-changed.DLT --from-beginning \
  --formatter-property print.key=true
```

Once the cause is fixed, `./scripts/replay-dead-letters.sh CLIP_ID` puts the clip's dead-lettered events back on the main topic, and the delivery finishes. Replaying is safe to repeat: finished events are skipped, and destinations that already have the clip are not sent it again.

## Clips page

`web/` is a small React page for watching clips move through the pipeline.

- **List:** every clip, newest first, with its sport, length, status and when it last changed, 20 to a page.
- **Filters:** a button for each status showing how many clips have it, and a sport search. Both use the API's own filters, so the counts and the list always agree.
- **Details:** clicking a clip opens its facts, which moves it may make next, its full status history and, once it's published, how the send to each destination went, including retries and dead-lettered sends.
- **Live:** the page refreshes every 10 seconds while it's open in a visible tab.
- **Errors:** if asset-api can't be reached, the page says so and offers to try again; if only distribution-service is down, the rest of the details still show.

The page calls `/api/...` and `/distribution/...` on its own address. In development the Vite dev server passes those to ports 8080 and 8081; in Compose the page's nginx passes them to the services by name. Neither service needed CORS changes.

## Operations

Both services are built to be run by someone on call, not only by the person who wrote them.

- **Health:** `/actuator/health` on each service, with liveness (`/actuator/health/liveness`) and readiness (`/actuator/health/readiness`) probes. asset-api adds an `outbox` check that turns DOWN when a status event has waited more than two minutes to reach Kafka. distribution-service adds a `kafkaListeners` check that turns readiness DOWN if it stops reading events. Docker uses the readiness probe.
- **Metrics:** `/actuator/prometheus` on each service, every metric tagged with the service's name. The ones that matter most:

| Metric | Service | What it shows |
| --- | --- | --- |
| `outbox_pending`, `outbox_oldest_age_seconds` | asset-api | Events not yet sent to Kafka, and how long the oldest has waited |
| `outbox_sent_total`, `outbox_send_failures_total` | asset-api | Events the relay sent, and sends that failed and will be retried |
| `clip_status_changes_total` | asset-api | Committed status changes, by the new status |
| `distribution_deliveries_total` | distribution-service | Sends by destination and outcome (sent or failed) |
| `distribution_send_seconds` | distribution-service | How long each send takes, by destination |
| `distribution_dead_lettered_total` | distribution-service | Events moved to the dead-letter topic, by kind of error |
| `kafka_consumer_fetch_manager_records_lag_max` | distribution-service | How far behind the topic the service is |

- **Logs:** in the containers, one JSON object per line. Lines about a clip carry its `clipId` and `eventId`, so `jq` can pull out everything that happened to one clip. Run from Maven, logs stay plain text.
- **Alerts:** `monitoring/alerts.yml` has five alerts (ServiceDown, OutboxStuck, DeadLettersGrowing, DeliveryFailures, ConsumerLagHigh). Each one links to its section of the [on-call runbook](docs/runbook.md), which says what it means, what to check and how to fix it. `monitoring/alerts.test.yml` tests that each one fires when it should and stays quiet when it should.
- **Prometheus:** start the stack with `docker compose --profile monitoring up -d` and open http://localhost:9090 to see both services' metrics and the alerts.
- **Game-day drills:** with the stack running, `./scripts/game-day.sh` stops Kafka and then breaks the social destination, and checks the system recovers the way the runbook says. CI runs it on every push.

## Project layout

```text
media-asset-tracker/
  asset-api/              Java, Spring Boot, with its Dockerfile
  distribution-service/   Kotlin, Spring Boot, with its Dockerfile
  web/                    React clips page, with its Dockerfile and nginx config
  docs/runbook.md         On-call runbook
  monitoring/             Prometheus config, alert rules and their tests
  scripts/                Game-day drills and the dead-letter replay
  docker-compose.yml
  README.md
```

## Roadmap

| # | Dates | Milestone | State |
| --- | --- | --- | --- |
| 1 | Dec 1 to Dec 20 | Set-up: Spring Boot project, PostgreSQL in Compose, this README | Done |
| 2 | Dec 21 to Jan 3 | asset-api: endpoints, status rules, validation, API docs, tests, Postman collection | Done |
| 3 | Jan 4 to Jan 17 | Dockerfile, full stack in Compose, GitHub Actions CI | Done |
| 4 | Jan 18 to Jan 31 | Kafka status-changed events | Done |
| 5 | Feb 1 to Feb 14 | distribution-service in Kotlin with retries and a dead-letter topic | Done |
| 6 | Feb 15 to Feb 28 | Health checks, metrics, structured logs, on-call runbook | Done |

Stretch goals: the React clips page is done; a cloud deploy is the one left.

## Author

Michael Soto, [github.com/MichaelJSoto](https://github.com/MichaelJSoto)
