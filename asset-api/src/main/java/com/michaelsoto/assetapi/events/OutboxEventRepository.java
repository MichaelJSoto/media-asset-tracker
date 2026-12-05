/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Database access for the outbox table.
 * Decision: The relay claims unsent rows with FOR UPDATE SKIP LOCKED, so if more than
 *           one copy of asset-api runs, each row is claimed by one relay at a time and
 *           none of them wait on the others.
 */
package com.michaelsoto.assetapi.events;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    /**
     * Claims the oldest unsent events for this transaction.
     *
     * @param limit the most rows to claim
     * @return unsent events, oldest first
     */
    @Query(value = """
            SELECT * FROM outbox_events
            WHERE sent_at IS NULL
            ORDER BY id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> claimUnsent(@Param("limit") int limit);

    /**
     * Lists every event recorded for one clip, oldest first.
     *
     * @param clipId the clip's id
     * @return the clip's events
     */
    List<OutboxEvent> findByClipIdOrderByIdAsc(UUID clipId);

    /** @return how many events are still waiting to be sent */
    long countBySentAtIsNull();

    /** @return the oldest event still waiting to be sent, if any */
    Optional<OutboxEvent> findFirstBySentAtIsNullOrderByIdAsc();
}
