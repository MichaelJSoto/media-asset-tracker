/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: The five stages a clip moves through and the moves allowed from each.
 * Decision: The rules live in the enum itself, next to the states they describe,
 *           so there is one place to read or change them and the service cannot
 *           drift from them. JSON uses lowercase names ("received") to match the
 *           README and the Postman collection; the database stores the enum names.
 */
package com.michaelsoto.assetapi.clip;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonValue;

public enum ClipStatus {
    RECEIVED,
    PROCESSING,
    READY,
    PUBLISHED,
    FAILED;

    /** Lowercase names joined for error messages, for example "received, processing". */
    public static final String NAMES = Arrays.stream(values())
            .map(ClipStatus::value)
            .collect(Collectors.joining(", "));

    /**
     * Lists the statuses this one may move to, in a fixed order.
     *
     * @return the allowed next statuses; empty for PUBLISHED, which is final
     */
    public Set<ClipStatus> allowedTransitions() {
        return switch (this) {
            case RECEIVED -> EnumSet.of(PROCESSING, FAILED);
            case PROCESSING -> EnumSet.of(READY, FAILED);
            case READY -> EnumSet.of(PUBLISHED, FAILED);
            case FAILED -> EnumSet.of(RECEIVED);
            case PUBLISHED -> EnumSet.noneOf(ClipStatus.class);
        };
    }

    /**
     * Checks one move against the rules.
     *
     * @param next the status the caller wants
     * @return true if the move is allowed
     */
    public boolean canMoveTo(ClipStatus next) {
        return allowedTransitions().contains(next);
    }

    /**
     * Lists the allowed next statuses as lowercase names, for API responses.
     *
     * @return names such as ["processing", "failed"]
     */
    public List<String> allowedTransitionNames() {
        return allowedTransitions().stream().map(ClipStatus::value).toList();
    }

    /**
     * Gives the lowercase name used in JSON and in error messages.
     *
     * @return the name, for example "received"
     */
    @JsonValue
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Reads a status from its lowercase name, ignoring case and surrounding spaces.
     *
     * @param text the name sent by a client, may be null
     * @return the status, or empty if the text names none
     */
    public static Optional<ClipStatus> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String wanted = text.trim();
        return Arrays.stream(values())
                .filter(status -> status.value().equalsIgnoreCase(wanted))
                .findFirst();
    }
}
