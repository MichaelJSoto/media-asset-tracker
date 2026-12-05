-- Programmer: Michael Soto
-- Date: 2026-12-04
-- Version: 0.5.0
-- Intent: Creates distribution-service's own tables: the events it has finished and one
--         row per destination a published clip was sent to.
-- Decision: This service has its own database and never reads asset-api's, so the two
--           can change their schemas separately. Kafka delivers at least once, so
--           processed_events lets the service drop an event it already handled. The
--           unique (event_id, destination) key means a retry updates the same delivery
--           row instead of adding another, so attempts counts real tries and a
--           destination that already succeeded is never sent to twice.

CREATE TABLE processed_events (
    event_id      UUID                     PRIMARY KEY,
    clip_id       UUID                     NOT NULL,
    to_status     VARCHAR(40)              NOT NULL,
    processed_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE deliveries (
    id           BIGSERIAL                PRIMARY KEY,
    event_id     UUID                     NOT NULL,
    clip_id      UUID                     NOT NULL,
    destination  VARCHAR(50)              NOT NULL,
    status       VARCHAR(20)              NOT NULL,
    attempts     INTEGER                  NOT NULL,
    last_error   VARCHAR(500),
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT deliveries_event_destination_uq UNIQUE (event_id, destination),
    CONSTRAINT deliveries_status_ck CHECK (status IN ('SENT', 'FAILED', 'DEAD_LETTERED'))
);

CREATE INDEX deliveries_clip_idx ON deliveries (clip_id, id);
