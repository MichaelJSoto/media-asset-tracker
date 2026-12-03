-- Programmer: Michael Soto
-- Date: 2026-12-03
-- Version: 0.4.0
-- Intent: Creates the outbox table that holds clip status events until they reach Kafka.
-- Decision: A status change and its event are written in the same database transaction,
--           so an event can never be lost or sent for a change that rolled back (the
--           "transactional outbox" pattern). A background relay sends unsent rows to
--           Kafka in id order and stamps sent_at. There is no foreign key to clips: an
--           event that already happened stays true even if the clip is deleted later.
--           The partial index keeps the relay's "what is still unsent?" query fast no
--           matter how many sent rows pile up.

CREATE TABLE outbox_events (
    id          BIGSERIAL    PRIMARY KEY,
    event_id    UUID         NOT NULL UNIQUE,
    clip_id     UUID         NOT NULL,
    topic       VARCHAR(100) NOT NULL,
    event_key   VARCHAR(100) NOT NULL,
    payload     TEXT         NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    sent_at     TIMESTAMP WITH TIME ZONE,
    attempts    INTEGER      NOT NULL DEFAULT 0,
    last_error  VARCHAR(500)
);

CREATE INDEX outbox_events_unsent_idx ON outbox_events (id) WHERE sent_at IS NULL;
CREATE INDEX outbox_events_clip_idx ON outbox_events (clip_id, id);
