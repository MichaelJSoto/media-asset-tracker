<!--
Programmer: Michael Soto
Date: 2026-12-04
Version: 0.6.0
Intent: The on-call runbook for the media asset tracker: what each alert means, how to
        check it and how to fix it.
Decision: One section per alert, named exactly like the alert in monitoring/alerts.yml,
          so the link in every alert lands on the right section. Every section follows the
          same order (what it means, check, fix), because the reader is usually in a hurry.
          The commands assume the Docker Compose stack; in another deployment the same
          endpoints and Kafka tools apply. scripts/game-day.sh tests the two most important
          procedures on every CI run.
-->

# On-call runbook

How the media asset tracker tells you something is wrong, and what to do about it.

## How the system fits together

1. **asset-api** saves a clip's status change and its event in one database transaction (the outbox).
2. A background relay in asset-api sends each event to the Kafka topic `clip-status-changed`.
3. **distribution-service** reads the topic and sends every published clip to `web`, `mobile-app` and `social`.
4. A send that keeps failing is retried four times in total, then the event moves to `clip-status-changed.DLT` (the dead-letter topic).

Most failures heal on their own: events wait in the outbox while Kafka is down, and sends are retried while a destination is down. You only get paged when waiting or retrying is no longer enough.

## Where to look

| What | asset-api | distribution-service |
| --- | --- | --- |
| Overall health, with details | `localhost:8080/actuator/health` | `localhost:8081/actuator/health` |
| Readiness (can it do its work?) | `/actuator/health/readiness` | `/actuator/health/readiness` |
| Liveness (is the process alive?) | `/actuator/health/liveness` | `/actuator/health/liveness` |
| Prometheus metrics | `/actuator/prometheus` | `/actuator/prometheus` |
| Logs | `docker compose logs asset-api` | `docker compose logs distribution-service` |

Prometheus, with these alerts loaded, runs at `localhost:9090` when the stack is started with `docker compose --profile monitoring up -d`.

Readiness only covers what a service needs to work: the database for both, plus running Kafka listeners for distribution-service. Overall health also includes the outbox check, so it can be DOWN (an alert) while readiness is UP (keep serving). That is on purpose: restarting asset-api does not fix a Kafka outage.

### Finding everything about one clip

Logs are JSON lines, and lines about a clip carry its `clipId` and `eventId`:

```bash
docker compose logs --no-log-prefix asset-api distribution-service \
  | jq -R 'fromjson? | select(.clipId == "CLIP_ID")'
```

Its deliveries, with attempts and the last error:

```bash
curl -s "localhost:8081/api/v1/deliveries?clipId=CLIP_ID" | jq
```

## Alerts

### ServiceDown

**What it means:** Prometheus has not been able to scrape asset-api or distribution-service for a minute. The service is stopped, crashing or unreachable.

**Check:**

```bash
docker compose ps
docker compose logs --tail 100 SERVICE
```

Look for a failed database connection, a Flyway migration error or an out-of-memory error near the end of the log.

**Fix:**

- If the container stopped, start it: `docker compose up -d --wait SERVICE`.
- If its database is down, start that first (`postgres` for asset-api, `distribution-db` for distribution-service).
- If a migration failed, do not edit the migration that already ran; fix it with a new migration and redeploy.
- Nothing is lost while it is down. asset-api events wait in the outbox, and distribution-service picks up where its consumer group left off.

### OutboxStuck

**What it means:** the oldest clip event that asset-api has not sent to Kafka is more than two minutes old. Clips are still being saved and the API still works, but nothing downstream hears about them. asset-api's overall health shows the `outbox` check as DOWN.

**Check:**

```bash
curl -s localhost:8080/actuator/health | jq .components.outbox
docker compose ps kafka
docker compose logs --no-log-prefix asset-api | jq -R 'fromjson? | select(.log.logger | endswith("OutboxRelay"))' | tail -n 5
```

`pending` is how many events are waiting and `oldestPendingSeconds` is how long the first one has waited. The relay logs the error for each failed send.

**Fix:**

- **Kafka is down:** bring it back with `docker compose up -d --wait kafka`. The relay sends the waiting events in order within seconds. Watch `pending` drop to 0.
- **Kafka is up but sends fail:** check the error in the relay's log. A missing topic means asset-api could not create it on startup; restart asset-api so it declares the topic again.
- **`pending` keeps growing:** every send is failing, not just one. The relay stops at the first failure on purpose, so a clip's events never arrive out of order.
- Do not delete rows from `outbox_events`. A row with `sent_at` empty is an event a consumer has not seen yet.

### DeadLettersGrowing

**What it means:** at least one event moved to the dead-letter topic in the last 15 minutes. Either a destination stayed down through every retry, or a message could not be read at all. That clip will not reach that destination until someone replays the event.

**Check:**

```bash
curl -s localhost:8081/actuator/prometheus | grep distribution_dead_lettered_total
```

The `reason` label says which kind:

- `DeliveryFailedException`: a destination kept failing. The clip's deliveries show it as `DEAD_LETTERED`, with the error.
- `InvalidEventException`: the message is not a valid event (bad JSON, missing fields or a newer schema version). This needs a code or data fix, not a replay.

To read the dead-letter topic with the error in each message's headers:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:19092 --topic clip-status-changed.DLT --from-beginning \
  --timeout-ms 10000 --formatter-property print.key=true --formatter-property print.headers=true
```

**Fix:**

1. Fix the cause first: bring the destination back, or deploy a version that reads the event.
2. Replay the clip's dead-lettered events (see [Replaying dead letters](#replaying-dead-letters)).
3. Check its deliveries are all `SENT`.

### DeliveryFailures

**What it means:** sends to one destination have been failing for five minutes. Retries may still be saving some of them, but this is the warning before dead letters start.

**Check:**

```bash
curl -s localhost:8081/actuator/prometheus | grep -E 'distribution_deliveries_total|distribution_send_seconds'
docker compose logs --no-log-prefix distribution-service | jq -R 'fromjson? | select(.log.level == "WARN")' | tail -n 5
```

The `destination` label names the destination, and the WARN log lines give its error.

**Fix:** this is usually the destination's own outage. Contact its owner. Once it recovers, the retries take care of new events; replay anything that was dead-lettered in the meantime. If a deploy set `SIMULATED_FAILURES`, remove it and restart distribution-service.

### ConsumerLagHigh

**What it means:** distribution-service is more than 100 events behind the topic for five minutes. Published clips are reaching destinations late.

**Check:**

```bash
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:19092 --describe --group distribution-service
curl -s localhost:8081/actuator/health/readiness | jq .components.kafkaListeners
```

`LAG` per partition shows where it is behind. The health check shows whether each listener is running and how many partitions it holds.

**Fix:**

- **A listener is stopped** (readiness DOWN): restart distribution-service.
- **Sends are slow:** look at `distribution_send_seconds` by destination. One slow destination holds up everything behind it on that partition.
- **There is simply more work:** run another copy of distribution-service. Copies share the work through the consumer group, up to one copy per partition (3).

## Replaying dead letters

Use this once the cause of a dead letter is fixed. It copies the clip's messages from the dead-letter topic back to the main topic, with the same keys:

```bash
./scripts/replay-dead-letters.sh CLIP_ID
```

Leave out `CLIP_ID` to replay every dead-lettered message.

Replaying is always safe:

- An event that was already finished is skipped (`processed_events`).
- Destinations that already have the clip are not sent it again; only the failed one is retried.
- The dead-letter topic is only read, so its messages stay as the record of what happened.

Then confirm with `curl -s "localhost:8081/api/v1/deliveries?clipId=CLIP_ID" | jq`.

## Game-day drills

`scripts/game-day.sh` breaks the running stack on purpose and checks it recovers as this runbook says. CI runs it on every push.

1. **Kafka outage:** stops Kafka, checks the API keeps working, events wait in the outbox and the failed sends are counted, then starts Kafka and checks every event and delivery goes through.
2. **Destination outage:** makes `social` fail, checks the clip still reaches the other destinations, that `social` ends dead-lettered and the counter moves, then fixes `social`, runs the replay script and checks the clip reaches every destination.

Run them locally against a running stack:

```bash
docker compose up -d --wait
./scripts/game-day.sh
```
