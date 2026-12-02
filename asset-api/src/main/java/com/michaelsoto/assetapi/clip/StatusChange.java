/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: One row of a clip's history: a move from one status to another.
 * Decision: History rows are only ever inserted, never edited, so the class has
 *           no setters. The first row of every clip has no "from" status, which
 *           records when the clip arrived.
 */
package com.michaelsoto.assetapi.clip;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "clip_status_changes")
public class StatusChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "clip_id", nullable = false)
    private UUID clipId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20)
    private ClipStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private ClipStatus toStatus;

    @Column(length = 500)
    private String reason;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    /** Required by JPA; application code uses the public constructor. */
    protected StatusChange() {
    }

    /**
     * Records one move.
     *
     * @param clipId     the clip that moved
     * @param fromStatus where it was, or null when the clip first arrives
     * @param toStatus   where it is now
     * @param reason     why, or null
     * @param changedAt  when the move happened
     */
    public StatusChange(UUID clipId, ClipStatus fromStatus, ClipStatus toStatus, String reason, Instant changedAt) {
        this.clipId = clipId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.reason = reason;
        this.changedAt = changedAt;
    }

    /** @return the status before the move, or null for the first row */
    public ClipStatus getFromStatus() {
        return fromStatus;
    }

    /** @return the status after the move */
    public ClipStatus getToStatus() {
        return toStatus;
    }

    /** @return why the move happened, or null */
    public String getReason() {
        return reason;
    }

    /** @return when the move happened */
    public Instant getChangedAt() {
        return changedAt;
    }
}
