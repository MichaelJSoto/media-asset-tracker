/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: Signals a status move the rules forbid; the API answers 409.
 * Decision: The exception carries the current status and the allowed moves, so
 *           the error response can tell the caller what they can do instead.
 */
package com.michaelsoto.assetapi.clip;

import java.util.UUID;

public class IllegalTransitionException extends RuntimeException {

    private final ClipStatus current;
    private final ClipStatus requested;

    /**
     * Creates the exception for one forbidden move.
     *
     * @param clipId    the clip
     * @param current   its status now
     * @param requested the status asked for
     */
    public IllegalTransitionException(UUID clipId, ClipStatus current, ClipStatus requested) {
        super(article(current) + " " + current.value() + " clip cannot move to " + requested.value() + ".");
        this.current = current;
        this.requested = requested;
    }

    /**
     * Picks "A" or "An" for a status name, so messages read naturally.
     *
     * @param status the status that starts the sentence
     * @return "An" before a vowel sound, otherwise "A"
     */
    private static String article(ClipStatus status) {
        return "aeiou".indexOf(status.value().charAt(0)) >= 0 ? "An" : "A";
    }

    /** @return the clip's status when the move was refused */
    public ClipStatus getCurrent() {
        return current;
    }

    /** @return the status the caller asked for */
    public ClipStatus getRequested() {
        return requested;
    }
}
