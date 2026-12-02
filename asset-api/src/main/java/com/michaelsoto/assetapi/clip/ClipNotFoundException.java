/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: Signals that no clip has the requested id; the API answers 404.
 * Decision: A dedicated exception keeps the 404 wording in one handler instead
 *           of repeating it in every endpoint.
 */
package com.michaelsoto.assetapi.clip;

import java.util.UUID;

public class ClipNotFoundException extends RuntimeException {

    /**
     * Creates the exception for one missing clip.
     *
     * @param id the id that was not found
     */
    public ClipNotFoundException(UUID id) {
        super("No clip with id " + id + ".");
    }
}
