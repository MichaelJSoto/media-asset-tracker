/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: The JSON shapes the clip API reads and writes.
 * Decision: Records keep request and response shapes separate from the database
 *           entity, so a column can change without changing the API, and the
 *           validation rules sit next to the fields they check. The limits match
 *           the CHECK constraints in V1__create_clips.sql.
 */
package com.michaelsoto.assetapi.clip;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Page;

public final class ClipDtos {

    /** Says a present text field must contain something other than spaces. */
    static final String NOT_BLANK_IF_PRESENT = "(?s).*\\S.*";

    /** One message for both duration limits, so a client sees the whole allowed range. */
    static final String DURATION_RANGE = "must be between 1 and 36000";

    /** Holds the shapes only; never created. */
    private ClipDtos() {
    }

    /**
     * Body of POST /api/v1/clips.
     *
     * @param title           what the clip shows
     * @param sport           the sport
     * @param event           the game or event (optional)
     * @param durationSeconds length in seconds, 1 to 36000 (ten hours)
     * @param source          where the clip came from
     */
    public record CreateClipRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 50) String sport,
            @Size(max = 200) String event,
            @NotNull @Min(value = 1, message = DURATION_RANGE) @Max(value = 36000, message = DURATION_RANGE)
            Integer durationSeconds,
            @NotBlank @Size(max = 100) String source) {
    }

    /**
     * Body of PATCH /api/v1/clips/{id}; every field is optional.
     *
     * @param title           new title
     * @param sport           new sport
     * @param event           new event
     * @param durationSeconds new length in seconds
     * @param source          new source
     * @param status          must be absent: status changes go through /transitions
     */
    public record UpdateClipRequest(
            @Size(max = 200) @Pattern(regexp = NOT_BLANK_IF_PRESENT, message = "must not be blank") String title,
            @Size(max = 50) @Pattern(regexp = NOT_BLANK_IF_PRESENT, message = "must not be blank") String sport,
            @Size(max = 200) String event,
            @Min(value = 1, message = DURATION_RANGE) @Max(value = 36000, message = DURATION_RANGE)
            Integer durationSeconds,
            @Size(max = 100) @Pattern(regexp = NOT_BLANK_IF_PRESENT, message = "must not be blank") String source,
            @Null(message = "cannot be changed here; use POST /api/v1/clips/{id}/transitions") String status) {
    }

    /**
     * Body of POST /api/v1/clips/{id}/transitions.
     *
     * @param to     the status to move to
     * @param reason why; required when moving to failed
     */
    public record TransitionRequest(
            @NotBlank
            @Pattern(regexp = "(?i)\\s*(received|processing|ready|published|failed)\\s*",
                    message = "must be one of received, processing, ready, published, failed")
            String to,
            @Size(max = 500) String reason) {
    }

    /**
     * A clip as the API returns it.
     *
     * @param id                 the clip's id
     * @param title              what it shows
     * @param sport              the sport
     * @param event              the game or event, or null
     * @param durationSeconds    length in seconds
     * @param source             where it came from
     * @param status             where it is now
     * @param failureReason      why it failed, or null
     * @param allowedTransitions the moves it can make next
     * @param createdAt          when it arrived
     * @param updatedAt          when it last changed
     */
    public record ClipResponse(
            UUID id,
            String title,
            String sport,
            String event,
            int durationSeconds,
            String source,
            ClipStatus status,
            String failureReason,
            List<String> allowedTransitions,
            Instant createdAt,
            Instant updatedAt) {

        /**
         * Copies a stored clip into the response shape.
         *
         * @param clip the clip
         * @return its JSON shape
         */
        public static ClipResponse from(Clip clip) {
            return new ClipResponse(
                    clip.getId(),
                    clip.getTitle(),
                    clip.getSport(),
                    clip.getEvent(),
                    clip.getDurationSeconds(),
                    clip.getSource(),
                    clip.getStatus(),
                    clip.getFailureReason(),
                    clip.getStatus().allowedTransitionNames(),
                    clip.getCreatedAt(),
                    clip.getUpdatedAt());
        }
    }

    /**
     * One row of GET /api/v1/clips/{id}/history.
     *
     * @param from   the status before, or null for the first row
     * @param to     the status after
     * @param reason why, or null
     * @param at     when
     */
    public record StatusChangeResponse(ClipStatus from, ClipStatus to, String reason, Instant at) {

        /**
         * Copies a stored history row into the response shape.
         *
         * @param change the row
         * @return its JSON shape
         */
        public static StatusChangeResponse from(StatusChange change) {
            return new StatusChangeResponse(
                    change.getFromStatus(), change.getToStatus(), change.getReason(), change.getChangedAt());
        }
    }

    /**
     * One page of GET /api/v1/clips.
     *
     * @param content the clips on this page
     * @param page    where this page sits in the full list
     */
    public record ClipPage(List<ClipResponse> content, PageInfo page) {

        /**
         * Copies a Spring Data page into the response shape. Returning Page itself
         * would expose Spring's internal fields, which can change between versions.
         *
         * @param page the page of clips
         * @return its JSON shape
         */
        public static ClipPage from(Page<Clip> page) {
            return new ClipPage(
                    page.getContent().stream().map(ClipResponse::from).toList(),
                    new PageInfo(page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages()));
        }
    }

    /**
     * Paging details for a list response.
     *
     * @param number        this page's number, from 0
     * @param size          clips per page
     * @param totalElements clips matching the filters
     * @param totalPages    pages available
     */
    public record PageInfo(int number, int size, long totalElements, int totalPages) {
    }
}
