/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: Database access for clips, including the filtered list.
 * Decision: The list filters are built as Specifications, so a missing filter is
 *           simply left out of the query. A single JPQL query with
 *           "(:status IS NULL OR ...)" was the other option, but PostgreSQL cannot
 *           always tell the type of a null parameter, and that fails at run time.
 */
package com.michaelsoto.assetapi.clip;

import java.util.Locale;
import java.util.UUID;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ClipRepository extends JpaRepository<Clip, UUID>, JpaSpecificationExecutor<Clip> {

    /**
     * Matches clips in one status, or every clip when status is null.
     *
     * @param status the status to keep, or null
     * @return the filter
     */
    static Specification<Clip> hasStatus(ClipStatus status) {
        return (root, query, cb) -> status == null ? null : cb.equal(root.get("status"), status);
    }

    /**
     * Matches clips of one sport, ignoring case, or every clip when sport is blank.
     *
     * @param sport the sport to keep, or null
     * @return the filter
     */
    static Specification<Clip> hasSport(String sport) {
        return (root, query, cb) -> sport == null || sport.isBlank()
                ? null
                : cb.equal(cb.lower(root.get("sport")), sport.trim().toLowerCase(Locale.ROOT));
    }
}
