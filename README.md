# Media Asset Tracker

A small backend that tracks sports highlight clips from the moment they arrive to the moment they're published. Every clip moves through a fixed set of states (received, processing, ready, published, failed), and the API refuses moves that make no sense, like publishing a clip that never finished processing. Each status change will go out as a Kafka event to a second service that records where the clip was sent and retries when a send fails. It's a scaled-down version of the work behind a media platform: get the asset in, prove it's ready, send it out, and know when something is stuck.

All clips are made-up sample data. There's no live sports feed and no API keys.

**Status:** Milestones 1 (set-up) and 2 (clip API) of 6 in progress, December 2026.

## How it fits together

```text
client --REST--> asset-api (Java) -------> PostgreSQL
                     |
                     | clip-status-changed event
                     v
                   Kafka --> distribution-service (Kotlin)
                             records each send, retries,
                             parks bad events in a dead-letter topic
```

asset-api and PostgreSQL are being built now. Kafka and distribution-service arrive in Milestones 4 and 5.

## Tech

- Java 21, Spring Boot 4, Maven
- PostgreSQL 17, run in Docker Compose, with the schema managed by Flyway migrations
- OpenAPI docs generated from the code by springdoc
- GitHub Actions builds and tests asset-api on every push, against a real PostgreSQL
- Planned: Kafka, Kotlin, Testcontainers, Docker images for both services

## Run it locally

You need JDK 21 and Docker Desktop.

```bash
docker compose up -d          # starts PostgreSQL
cd asset-api
./mvnw spring-boot:run        # on Windows: .\mvnw.cmd spring-boot:run
```

Then open http://localhost:8080/actuator/health. It should return `"status":"UP"` with the database listed as UP.

The API docs are at http://localhost:8080/swagger-ui.html, where you can try every endpoint from the browser.

To run the tests, keep PostgreSQL running and use `./mvnw verify` (on Windows: `.\mvnw.cmd verify`).

From Milestone 3 on, `docker compose up` will start the whole stack with one command.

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

## Project layout

```text
media-asset-tracker/
  asset-api/              Java, Spring Boot
  distribution-service/   Kotlin, Spring Boot (Milestone 5)
  docker-compose.yml
  README.md
```

## Roadmap

| # | Dates | Milestone | State |
| --- | --- | --- | --- |
| 1 | Dec 1 to Dec 20 | Set-up: Spring Boot project, PostgreSQL in Compose, this README | In progress |
| 2 | Dec 21 to Jan 3 | asset-api: endpoints, status rules, validation, API docs, tests, Postman collection | In progress |
| 3 | Jan 4 to Jan 17 | Dockerfile, full stack in Compose, GitHub Actions CI | Planned |
| 4 | Jan 18 to Jan 31 | Kafka status-changed events | Planned |
| 5 | Feb 1 to Feb 14 | distribution-service in Kotlin with retries and a dead-letter topic | Planned |
| 6 | Feb 15 to Feb 28 | Health checks, metrics, structured logs, on-call runbook | Planned |

Stretch for March: a small React status page and a cloud deploy.

## Author

Michael Soto, [github.com/MichaelJSoto](https://github.com/MichaelJSoto)
