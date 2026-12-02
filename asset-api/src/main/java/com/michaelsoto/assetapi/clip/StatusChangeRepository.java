/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: Database access for a clip's status history.
 * Decision: Sorting by time and then by id keeps two moves made in the same
 *           millisecond in the order they were saved.
 */
package com.michaelsoto.assetapi.clip;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface StatusChangeRepository extends JpaRepository<StatusChange, Long> {

    /**
     * Reads a clip's history, oldest move first.
     *
     * @param clipId the clip
     * @return every recorded move
     */
    List<StatusChange> findByClipIdOrderByChangedAtAscIdAsc(UUID clipId);
}
