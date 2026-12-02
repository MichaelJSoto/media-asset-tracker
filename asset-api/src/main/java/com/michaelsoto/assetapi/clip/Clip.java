/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: A highlight clip as stored in the clips table.
 * Decision: Status can only change through moveTo(), which checks the rules and
 *           keeps failureReason consistent, so no other code can put a clip in a
 *           state the rules forbid. The @Version column makes two people editing
 *           the same clip at once get a 409 instead of silently overwriting each other.
 */
package com.michaelsoto.assetapi.clip;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "clips")
public class Clip {

    @Id
    private UUID id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 50)
    private String sport;

    @Column(length = 200)
    private String event;

    @Column(name = "duration_seconds", nullable = false)
    private int durationSeconds;

    @Column(nullable = false, length = 100)
    private String source;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ClipStatus status;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    /** Required by JPA; application code uses the public constructor. */
    protected Clip() {
    }

    /**
     * Creates a new clip in the RECEIVED status with a fresh id.
     *
     * @param title           what the clip shows
     * @param sport           the sport, for example "soccer"
     * @param event           the game or event, may be null
     * @param durationSeconds length in seconds
     * @param source          where the clip came from, for example "upload"
     */
    public Clip(String title, String sport, String event, int durationSeconds, String source) {
        this.id = UUID.randomUUID();
        this.title = title;
        this.sport = sport;
        this.event = event;
        this.durationSeconds = durationSeconds;
        this.source = source;
        this.status = ClipStatus.RECEIVED;
        this.createdAt = now();
        this.updatedAt = this.createdAt;
    }

    /**
     * Moves the clip to a new status if the rules allow it.
     *
     * @param next   the status to move to
     * @param reason why; required for FAILED and stored as the failure reason
     * @throws IllegalTransitionException if the rules forbid the move
     */
    public void moveTo(ClipStatus next, String reason) {
        if (!status.canMoveTo(next)) {
            throw new IllegalTransitionException(id, status, next);
        }
        this.status = next;
        this.failureReason = next == ClipStatus.FAILED ? reason : null;
        touch();
    }

    /**
     * Applies the fields a PATCH request sent; null means "leave as is".
     *
     * @param title           new title or null
     * @param sport           new sport or null
     * @param event           new event or null
     * @param durationSeconds new duration or null
     * @param source          new source or null
     */
    public void updateDetails(String title, String sport, String event, Integer durationSeconds, String source) {
        if (title != null) {
            this.title = title;
        }
        if (sport != null) {
            this.sport = sport;
        }
        if (event != null) {
            this.event = event;
        }
        if (durationSeconds != null) {
            this.durationSeconds = durationSeconds;
        }
        if (source != null) {
            this.source = source;
        }
        touch();
    }

    /**
     * Tells whether the clip may be deleted: only before processing starts or after it fails.
     *
     * @return true for RECEIVED or FAILED clips
     */
    public boolean isDeletable() {
        return status == ClipStatus.RECEIVED || status == ClipStatus.FAILED;
    }

    /** Records that the clip changed just now. */
    private void touch() {
        this.updatedAt = now();
    }

    /**
     * Returns the current time cut to milliseconds, so values read back from
     * PostgreSQL compare equal to the ones written.
     *
     * @return the current instant in milliseconds
     */
    static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    /** @return the clip's id */
    public UUID getId() {
        return id;
    }

    /** @return the title */
    public String getTitle() {
        return title;
    }

    /** @return the sport */
    public String getSport() {
        return sport;
    }

    /** @return the event, or null */
    public String getEvent() {
        return event;
    }

    /** @return the length in seconds */
    public int getDurationSeconds() {
        return durationSeconds;
    }

    /** @return where the clip came from */
    public String getSource() {
        return source;
    }

    /** @return the current status */
    public ClipStatus getStatus() {
        return status;
    }

    /** @return why the clip failed, or null unless it is FAILED */
    public String getFailureReason() {
        return failureReason;
    }

    /** @return when the clip was created */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /** @return when the clip last changed */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
