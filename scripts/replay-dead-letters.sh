#!/usr/bin/env bash
# Programmer: Michael Soto
# Date: 2026-12-04
# Version: 0.6.0
# Intent: Put dead-lettered clip events back on the main topic once the cause is fixed,
#         as described in docs/runbook.md. Pass a clip id to replay only that clip's
#         events; pass nothing to replay every message in the dead-letter topic.
# Decision: It copies messages with their keys, so a replayed event lands on the same
#           partition as the clip's other events. Replaying is safe to repeat: the service
#           skips any event it has already finished (processed_events), and destinations
#           that already have the clip are not sent it again. The dead-letter topic is only
#           read, never emptied, so its messages stay as a record of what went wrong.
#           It runs the Kafka tools inside the Compose kafka container, so nothing needs
#           installing on the machine.
set -euo pipefail

clip_id="${1:-}"
bootstrap="localhost:19092"
dead_letter_topic="clip-status-changed.DLT"
main_topic="clip-status-changed"
messages="$(mktemp)"
trap 'rm -f "$messages"' EXIT

# Read every message in the dead-letter topic as "key|value" lines.
docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh \
    --bootstrap-server "$bootstrap" --topic "$dead_letter_topic" --from-beginning \
    --timeout-ms 10000 --formatter-property print.key=true \
    --formatter-property key.separator='|' > "$messages" 2> /dev/null || true

# Keep only the chosen clip's messages, when a clip id was given.
if [[ -n "$clip_id" ]]; then
    grep "^${clip_id}|" "$messages" > "$messages.filtered" || true
    mv "$messages.filtered" "$messages"
fi

count="$(wc -l < "$messages" | tr -d ' ')"
if [[ "$count" -eq 0 ]]; then
    echo "No dead-lettered messages${clip_id:+ for clip $clip_id}; nothing to replay."
    exit 0
fi

# Send them back to the main topic with the same keys.
docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh \
    --bootstrap-server "$bootstrap" --topic "$main_topic" \
    --reader-property parse.key=true --reader-property key.separator='|' < "$messages"
echo "Replayed $count message(s)${clip_id:+ for clip $clip_id} to $main_topic."
