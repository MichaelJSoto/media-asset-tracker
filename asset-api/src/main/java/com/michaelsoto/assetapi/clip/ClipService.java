/*
 * Programmer: Michael Soto
 * Date: 2026-12-03
 * Version: 0.4.0
 * Intent: The clip use cases: create, read, list, edit, move, read history, delete.
 * Decision: Each public method is one transaction, so a status change, its history
 *           row and its outbox event are saved together or not at all. The service
 *           never talks to Kafka itself; the outbox relay sends events after the
 *           commit, so a Kafka outage never blocks or rolls back an API call. The
 *           controller stays thin and only translates HTTP to these calls.
 */
package com.michaelsoto.assetapi.clip;

import java.util.List;
import java.util.UUID;

import com.michaelsoto.assetapi.clip.ClipDtos.CreateClipRequest;
import com.michaelsoto.assetapi.clip.ClipDtos.TransitionRequest;
import com.michaelsoto.assetapi.clip.ClipDtos.UpdateClipRequest;
import com.michaelsoto.assetapi.events.ClipEventRecorder;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClipService {

    /** Largest page a client may ask for, so one request cannot read the whole table. */
    static final int MAX_PAGE_SIZE = 100;

    private final ClipRepository clips;
    private final StatusChangeRepository history;
    private final ClipEventRecorder events;

    /**
     * Creates the service with its repositories and event recorder.
     *
     * @param clips   clip storage
     * @param history status history storage
     * @param events  records a status event for every move, in the same transaction
     */
    public ClipService(ClipRepository clips, StatusChangeRepository history, ClipEventRecorder events) {
        this.clips = clips;
        this.history = history;
        this.events = events;
    }

    /**
     * Saves a new clip in the RECEIVED status and records its arrival in the history
     * and as a status event.
     *
     * @param request the validated create request
     * @return the saved clip
     */
    @Transactional
    public Clip create(CreateClipRequest request) {
        Clip clip = new Clip(
                request.title().trim(),
                request.sport().trim(),
                trimToNull(request.event()),
                request.durationSeconds(),
                request.source().trim());
        clips.save(clip);
        history.save(new StatusChange(clip.getId(), null, clip.getStatus(), null, clip.getCreatedAt()));
        events.statusChanged(clip, null, clip.getStatus(), null, clip.getCreatedAt());
        return clip;
    }

    /**
     * Reads one clip.
     *
     * @param id the clip's id
     * @return the clip
     * @throws ClipNotFoundException if there is none
     */
    @Transactional(readOnly = true)
    public Clip get(UUID id) {
        return clips.findById(id).orElseThrow(() -> new ClipNotFoundException(id));
    }

    /**
     * Lists clips, newest first, optionally filtered by status and sport.
     *
     * @param status   status filter as text, or null for all
     * @param sport    sport filter, or null for all
     * @param page     page number from 0
     * @param size     clips per page, 1 to MAX_PAGE_SIZE
     * @return one page of clips
     * @throws FieldValidationException if a filter or paging value is invalid
     */
    @Transactional(readOnly = true)
    public Page<Clip> list(String status, String sport, int page, int size) {
        ClipStatus wanted = null;
        if (status != null && !status.isBlank()) {
            wanted = ClipStatus.parse(status).orElseThrow(() -> new FieldValidationException(
                    "1 field failed validation.", "status", "must be one of " + ClipStatus.NAMES));
        }
        if (page < 0) {
            throw new FieldValidationException("1 field failed validation.", "page", "must be 0 or more");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new FieldValidationException(
                    "1 field failed validation.", "size", "must be between 1 and " + MAX_PAGE_SIZE);
        }
        Specification<Clip> filter = Specification.allOf(
                ClipRepository.hasStatus(wanted), ClipRepository.hasSport(sport));
        PageRequest request = PageRequest.of(page, size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        return clips.findAll(filter, request);
    }

    /**
     * Edits a clip's details. Status is never changed here.
     *
     * @param id      the clip's id
     * @param request the fields to change; null fields stay as they are
     * @return the updated clip
     */
    @Transactional
    public Clip update(UUID id, UpdateClipRequest request) {
        Clip clip = get(id);
        clip.updateDetails(
                trimToNull(request.title()),
                trimToNull(request.sport()),
                trimToNull(request.event()),
                request.durationSeconds(),
                trimToNull(request.source()));
        return clips.saveAndFlush(clip);
    }

    /**
     * Moves a clip to a new status and records the move in its history and as a
     * status event.
     *
     * @param id      the clip's id
     * @param request the target status and an optional reason
     * @return the moved clip
     * @throws FieldValidationException    if a move to failed has no reason
     * @throws IllegalTransitionException  if the rules forbid the move
     */
    @Transactional
    public Clip transition(UUID id, TransitionRequest request) {
        ClipStatus next = ClipStatus.parse(request.to()).orElseThrow();
        String reason = trimToNull(request.reason());
        if (next == ClipStatus.FAILED && reason == null) {
            throw new FieldValidationException(
                    "A move to failed needs a reason.", "reason", "is required when moving to failed");
        }
        Clip clip = get(id);
        ClipStatus previous = clip.getStatus();
        clip.moveTo(next, reason);
        clips.saveAndFlush(clip);
        history.save(new StatusChange(clip.getId(), previous, next, reason, clip.getUpdatedAt()));
        events.statusChanged(clip, previous, next, reason, clip.getUpdatedAt());
        return clip;
    }

    /**
     * Reads a clip's history, oldest move first.
     *
     * @param id the clip's id
     * @return every recorded move
     */
    @Transactional(readOnly = true)
    public List<StatusChange> history(UUID id) {
        get(id);
        return history.findByClipIdOrderByChangedAtAscIdAsc(id);
    }

    /**
     * Deletes a clip that has not started processing or has failed.
     *
     * @param id the clip's id
     * @throws ClipNotDeletableException if the clip is in progress or published
     */
    @Transactional
    public void delete(UUID id) {
        Clip clip = get(id);
        if (!clip.isDeletable()) {
            throw new ClipNotDeletableException(clip.getStatus());
        }
        clips.delete(clip);
    }

    /**
     * Trims text and turns an empty result into null.
     *
     * @param text the text, may be null
     * @return the trimmed text, or null if nothing is left
     */
    private static String trimToNull(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
