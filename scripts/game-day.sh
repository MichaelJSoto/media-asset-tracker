#!/usr/bin/env bash
# Programmer: Michael Soto
# Date: 2026-12-04
# Version: 0.6.0
# Intent: Game-day drills: break the running stack on purpose and prove it recovers the
#         way docs/runbook.md says it will. CI runs both drills on every push.
# Decision: Each drill checks what an on-call engineer would see, through the same health
#         endpoints, metrics and scripts the runbook uses, so the runbook is tested too.
#         Drill 1 stops Kafka: the API must keep working, events must wait in the outbox
#         and show up in health and metrics, and everything must flow once Kafka is back.
#         Drill 2 makes one destination fail: the clip must reach the others, the failed
#         send must end in the dead-letter topic, and replaying it after the fix must
#         finish the delivery. Needs the stack running (docker compose up -d --wait),
#         plus curl and jq.
set -euo pipefail

api="${API_URL:-http://localhost:8080}"
dist="${DIST_URL:-http://localhost:8081}"
script_dir="$(cd "$(dirname "$0")" && pwd)"

# Prints a step heading.
step() { printf '\n== %s\n' "$*"; }

# Stops the drill with a message.
fail() { echo "DRILL FAILED: $*" >&2; exit 1; }

# Retries a check every 2 seconds until it passes or the time runs out.
# Usage: wait_for "what we wait for" seconds command [args...]
wait_for() {
    local what="$1" seconds="$2"
    shift 2
    for ((waited = 0; waited < seconds; waited += 2)); do
        if "$@" > /dev/null 2>&1; then
            echo "ok: $what"
            return 0
        fi
        sleep 2
    done
    fail "timed out after ${seconds}s waiting for: $what"
}

# Creates a clip and prints its id.
new_clip() {
    curl -fsS -X POST "$api/api/v1/clips" -H 'Content-Type: application/json' \
        -d "{\"title\":\"$1\",\"sport\":\"Basketball\",\"event\":\"Game day\",\"durationSeconds\":30,\"source\":\"drill\"}" \
        | jq -r .id
}

# Moves a clip all the way to published.
publish() {
    for status in processing ready published; do
        curl -fsS -o /dev/null -X POST "$api/api/v1/clips/$1/transitions" \
            -H 'Content-Type: application/json' -d "{\"to\":\"$status\"}"
    done
}

# Reads one field of asset-api's outbox health check (health answers 503 when DOWN).
outbox() { curl -sS "$api/actuator/health" | jq -r ".components.outbox.details.$1"; }

# Passes when at least this many events are waiting in the outbox.
pending_at_least() { [[ "$(outbox pending)" -ge "$1" ]]; }

# Passes when the outbox is empty.
outbox_empty() { [[ "$(outbox pending)" -eq 0 ]]; }

# Passes when a Prometheus counter on a service is above zero.
# Usage: counter_above_zero base_url metric_name [label filter]
counter_above_zero() {
    curl -fsS "$1/actuator/prometheus" | grep "^$2{" | grep -- "${3:-}" \
        | awk '{ sum += $NF } END { exit !(sum > 0) }'
}

# Passes when every destination has the clip.
all_sent() {
    curl -fsS "$dist/api/v1/deliveries?clipId=$1" | jq -e 'length == 3 and all(.status == "SENT")'
}

# Passes when one destination's delivery of the clip has this status.
delivery_is() {
    curl -fsS "$dist/api/v1/deliveries?clipId=$1" \
        | jq -e --arg d "$2" --arg s "$3" 'any(.destination == $d and .status == $s)'
}

# Passes when a service's readiness probe answers UP.
ready() { curl -fsS "$1/actuator/health/readiness" | jq -e '.status == "UP"'; }

drill_kafka_outage() {
    step "Drill 1: Kafka goes down"
    docker compose stop kafka

    local clip
    clip="$(new_clip "Kafka outage drill")" || fail "the API stopped accepting clips while Kafka was down"
    publish "$clip" || fail "the API stopped accepting status changes while Kafka was down"
    echo "ok: the API kept working with Kafka down (clip $clip)"

    wait_for "4 events waiting in the outbox" 60 pending_at_least 4
    wait_for "the relay counting failed sends" 60 counter_above_zero "$api" outbox_send_failures_total
    ready "$api" > /dev/null || fail "asset-api left service while Kafka was down"
    echo "ok: asset-api stayed ready"

    step "Drill 1: Kafka comes back"
    docker compose up -d --wait --wait-timeout 120 kafka
    wait_for "the outbox to empty" 120 outbox_empty
    wait_for "clip $clip to reach every destination" 120 all_sent "$clip"
}

drill_destination_outage() {
    step "Drill 2: the social destination goes down"
    SIMULATED_FAILURES=social docker compose up -d --wait --wait-timeout 120 distribution-service

    local clip
    clip="$(new_clip "Destination outage drill")"
    publish "$clip"
    wait_for "social to be dead-lettered" 90 delivery_is "$clip" social DEAD_LETTERED
    wait_for "web to have the clip" 30 delivery_is "$clip" web SENT
    wait_for "mobile-app to have the clip" 30 delivery_is "$clip" mobile-app SENT
    counter_above_zero "$dist" distribution_dead_lettered_total 'reason="DeliveryFailedException"' \
        || fail "the dead-letter counter did not move"
    echo "ok: the dead-letter counter moved"

    step "Drill 2: social is fixed, and the runbook replay finishes the delivery"
    SIMULATED_FAILURES= docker compose up -d --wait --wait-timeout 120 distribution-service
    "$script_dir/replay-dead-letters.sh" "$clip"
    wait_for "clip $clip to reach every destination" 90 all_sent "$clip"
}

ready "$api" > /dev/null || fail "asset-api is not ready; start the stack first"
ready "$dist" > /dev/null || fail "distribution-service is not ready; start the stack first"
drill_kafka_outage
drill_destination_outage
step "All drills passed"
