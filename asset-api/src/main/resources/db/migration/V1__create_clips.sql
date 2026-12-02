-- Programmer: Michael Soto
-- Date: 2026-12-02
-- Version: 0.2.0
-- Intent: Creates the clips table and the status history that records every move.
-- Decision: The database enforces the same limits as the API (allowed statuses,
--           duration range, a reason on every failed clip), so bad data cannot get in
--           even if a future service writes here directly. History rows are deleted
--           with their clip (ON DELETE CASCADE) because a deleted clip has no history
--           worth keeping in this project.

CREATE TABLE clips (
    id               UUID         PRIMARY KEY,
    title            VARCHAR(200) NOT NULL,
    sport            VARCHAR(50)  NOT NULL,
    event            VARCHAR(200),
    duration_seconds INTEGER      NOT NULL CHECK (duration_seconds BETWEEN 1 AND 36000),
    source           VARCHAR(100) NOT NULL,
    status           VARCHAR(20)  NOT NULL
        CHECK (status IN ('RECEIVED', 'PROCESSING', 'READY', 'PUBLISHED', 'FAILED')),
    failure_reason   VARCHAR(500),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    version          BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT failed_clips_have_reason
        CHECK (status <> 'FAILED' OR failure_reason IS NOT NULL)
);

CREATE INDEX clips_status_sport_idx ON clips (status, lower(sport));
CREATE INDEX clips_created_at_idx ON clips (created_at DESC);

CREATE TABLE clip_status_changes (
    id          BIGSERIAL    PRIMARY KEY,
    clip_id     UUID         NOT NULL REFERENCES clips (id) ON DELETE CASCADE,
    from_status VARCHAR(20),
    to_status   VARCHAR(20)  NOT NULL,
    reason      VARCHAR(500),
    changed_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX clip_status_changes_clip_idx ON clip_status_changes (clip_id, changed_at, id);
