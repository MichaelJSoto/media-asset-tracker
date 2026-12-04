# Media Asset Tracker

A small backend that tracks sports highlight clips from the moment they arrive to the moment they're published. Every clip moves through a fixed set of states (received, processing, ready, published, failed), and the API refuses moves that make no sense, like publishing a clip that never finished processing. Each status change goes out as a Kafka event, and a second service (coming next) will pick those events up that records where the clip was sent and retries when a send fails. It's a scaled-down version of the work behind a media platform: get the asset in, prove it's ready, send it out, and know when something is stuck.

All clips are made-up sample data. There's no live sports feed and no API keys.

**Status:** Milestones 1 to 4 of 6 done (set-up, clip API, containers, Kafka events), December 2026.

## How it fits together

```text
client --REST--> asset-api (Java) -------> PostgreSQL
                     |                    (clips, history, outbox)
                     | outbox relay sends
                     | clip-status-changed events
                     v
                   Kafka --> distribution-service (Kotlin)
                             records each send, retries,
                             parks bad events in a dead-letter topic
```

asset-api, PostgreSQL and Kafka run today, together in Docker Compose. distribution-service arrives in Milestone 5.

## Tech

- Java 21, Spring Boot 4, Maven
- PostgreSQL 17, run in Docker Compose, with the schema managed by Flyway migrations
- OpenAPI docs generated from the code by springdoc
- Docker: a two-stage image for asset-api (JDK to build, JRE only to run) that runs as a non-root user, with a health check
- Kafka 4 in KRaft mode, with a status event for every clip move, sent through a transactional outbox so no event is lost or sent for a change that rolled back
- Testcontainers: the tests start a real Kafka broker in Docker
- GitHub Actions on every push: tests against real PostgreSQL and Kafka, then builds the image, starts the full stack, moves a clip and reads its events off the topic
- Planned: Kotlin

## Run it locally

### The whole stack, one command

You only need Docker Desktop.

```bash
docker compose up --build
```

This builds the asset-api image, starts PostgreSQL and Kafka, and starts asset-api once both are healthy. Then open http://localhost:8080/actuator/health. It should return `"status":"UP"` with the database listed as UP.

The API docs are at http://localhost:8080/swagger-ui.html, where you can try every endpoint from the browser.

Stop it with `docker compose down`. Clip data stays in a Docker volume; `docker compose down -v` clears it.

### While coding

You need JDK 21 and Docker Desktop. Start only PostgreSQL and Kafka and run the app from Maven, so changes show up without rebuilding the image:

```bash
docker compose up -d postgres kafka   # starts the database and Kafka only
cd asset-api
./mvnw spring-boot:run                # on Windows: .\mvnw.cmd spring-boot:run
```

To run the tests, keep PostgreSQL running and Docker Desktop open, then use `./mvnw verify` (on Windows: `.\mvnw.cmd verify`). The tests start their own Kafka broker in Docker with Testcontainers.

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

## Project layout

```text
media-asset-tracker/
  asset-api/              Java, Spring Boot, with its Dockerfile
  distribution-service/   Kotlin, Spring Boot (Milestone 5)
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
| 5 | Feb 1 to Feb 14 | distribution-service in Kotlin with retries and a dead-letter topic | Planned |
| 6 | Feb 15 to Feb 28 | Health checks, metrics, structured logs, on-call runbook | Planned |

Stretch for March: a small React status page and a cloud deploy.

## Author

Michael Soto, [github.com/MichaelJSoto](https://github.com/MichaelJSoto)
