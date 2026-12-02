/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: The HTTP endpoints for clips under /api/v1/clips.
 * Decision: The controller only maps HTTP to service calls and shapes responses;
 *           rules live in ClipStatus and ClipService. The /v1 prefix leaves room
 *           for a v2 without breaking callers. Status changes are their own POST
 *           (/transitions) instead of a PATCH field, so every move is checked
 *           against the rules and written to the history.
 */
package com.michaelsoto.assetapi.clip;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import com.michaelsoto.assetapi.clip.ClipDtos.ClipPage;
import com.michaelsoto.assetapi.clip.ClipDtos.ClipResponse;
import com.michaelsoto.assetapi.clip.ClipDtos.CreateClipRequest;
import com.michaelsoto.assetapi.clip.ClipDtos.StatusChangeResponse;
import com.michaelsoto.assetapi.clip.ClipDtos.TransitionRequest;
import com.michaelsoto.assetapi.clip.ClipDtos.UpdateClipRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/clips")
@Tag(name = "Clips", description = "Highlight clips and their status")
public class ClipController {

    private final ClipService service;

    /**
     * Creates the controller.
     *
     * @param service the clip use cases
     */
    public ClipController(ClipService service) {
        this.service = service;
    }

    /**
     * Creates a clip in the received status.
     *
     * @param request the clip's details
     * @return 201 with the clip and a Location header pointing to it
     */
    @PostMapping
    @Operation(summary = "Create a clip", description = "New clips start in the received status.")
    public ResponseEntity<ClipResponse> create(@Valid @RequestBody CreateClipRequest request) {
        Clip clip = service.create(request);
        return ResponseEntity.created(URI.create("/api/v1/clips/" + clip.getId()))
                .body(ClipResponse.from(clip));
    }

    /**
     * Reads one clip.
     *
     * @param id the clip's id
     * @return the clip
     */
    @GetMapping("/{id}")
    @Operation(summary = "Get one clip")
    public ClipResponse get(@PathVariable UUID id) {
        return ClipResponse.from(service.get(id));
    }

    /**
     * Lists clips, newest first.
     *
     * @param status only clips in this status (optional)
     * @param sport  only clips of this sport, any case (optional)
     * @param page   page number from 0
     * @param size   clips per page, 1 to 100
     * @return one page of clips with paging details
     */
    @GetMapping
    @Operation(summary = "List clips", description = "Newest first. Filter by status and sport; page with page and size.")
    public ClipPage list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String sport,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ClipPage.from(service.list(status, sport, page, size));
    }

    /**
     * Edits a clip's details. Fields left out stay as they are.
     *
     * @param id      the clip's id
     * @param request the fields to change
     * @return the updated clip
     */
    @PatchMapping("/{id}")
    @Operation(summary = "Update a clip's details", description = "Status cannot be changed here; use transitions.")
    public ClipResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateClipRequest request) {
        return ClipResponse.from(service.update(id, request));
    }

    /**
     * Moves a clip to a new status.
     *
     * @param id      the clip's id
     * @param request the target status and, for failed, a reason
     * @return the moved clip
     */
    @PostMapping("/{id}/transitions")
    @Operation(summary = "Move a clip to a new status",
            description = "Allowed moves: received to processing or failed; processing to ready or failed; "
                    + "ready to published or failed; failed to received. Failed needs a reason.")
    public ClipResponse transition(@PathVariable UUID id, @Valid @RequestBody TransitionRequest request) {
        return ClipResponse.from(service.transition(id, request));
    }

    /**
     * Lists every status change of a clip, oldest first.
     *
     * @param id the clip's id
     * @return the history
     */
    @GetMapping("/{id}/history")
    @Operation(summary = "See every status change")
    public List<StatusChangeResponse> history(@PathVariable UUID id) {
        return service.history(id).stream().map(StatusChangeResponse::from).toList();
    }

    /**
     * Deletes a clip that is received or failed.
     *
     * @param id the clip's id
     * @return 204 with no body
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a clip", description = "Only received or failed clips can be deleted.")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
