/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: Signals a delete of a clip that is in progress or published; the API answers 409.
 * Decision: Deleting a clip mid-processing or after publishing would leave other
 *           systems pointing at nothing, so only RECEIVED and FAILED clips can go.
 */
package com.michaelsoto.assetapi.clip;

public class ClipNotDeletableException extends RuntimeException {

    private final ClipStatus current;

    /**
     * Creates the exception for one clip that cannot be deleted.
     *
     * @param current the clip's status
     */
    public ClipNotDeletableException(ClipStatus current) {
        super("Only received or failed clips can be deleted; this one is " + current.value() + ".");
        this.current = current;
    }

    /** @return the clip's status when the delete was refused */
    public ClipStatus getCurrent() {
        return current;
    }
}
