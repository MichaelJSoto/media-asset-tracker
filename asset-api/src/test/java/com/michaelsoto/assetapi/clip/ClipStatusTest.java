/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: Unit tests for the status rules, with no Spring and no database.
 * Decision: Every one of the 25 from/to pairs is listed with its expected answer,
 *           so a change to the rules has to change this table on purpose. Plain
 *           JUnit keeps these tests fast enough to run on every save.
 */
package com.michaelsoto.assetapi.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ClipStatusTest {

    /**
     * Checks every from/to pair against the rules in the README.
     *
     * @param from    the current status
     * @param to      the requested status
     * @param allowed whether the move is allowed
     */
    @ParameterizedTest(name = "{0} to {1} allowed: {2}")
    @CsvSource({
        "RECEIVED,   RECEIVED,   false",
        "RECEIVED,   PROCESSING, true",
        "RECEIVED,   READY,      false",
        "RECEIVED,   PUBLISHED,  false",
        "RECEIVED,   FAILED,     true",
        "PROCESSING, RECEIVED,   false",
        "PROCESSING, PROCESSING, false",
        "PROCESSING, READY,      true",
        "PROCESSING, PUBLISHED,  false",
        "PROCESSING, FAILED,     true",
        "READY,      RECEIVED,   false",
        "READY,      PROCESSING, false",
        "READY,      READY,      false",
        "READY,      PUBLISHED,  true",
        "READY,      FAILED,     true",
        "PUBLISHED,  RECEIVED,   false",
        "PUBLISHED,  PROCESSING, false",
        "PUBLISHED,  READY,      false",
        "PUBLISHED,  PUBLISHED,  false",
        "PUBLISHED,  FAILED,     false",
        "FAILED,     RECEIVED,   true",
        "FAILED,     PROCESSING, false",
        "FAILED,     READY,      false",
        "FAILED,     PUBLISHED,  false",
        "FAILED,     FAILED,     false"
    })
    void followsTheStatusTable(ClipStatus from, ClipStatus to, boolean allowed) {
        assertThat(from.canMoveTo(to)).isEqualTo(allowed);
    }

    /** Checks that published is final: no moves at all. */
    @Test
    void publishedIsFinal() {
        assertThat(ClipStatus.PUBLISHED.allowedTransitions()).isEmpty();
        assertThat(ClipStatus.PUBLISHED.allowedTransitionNames()).isEmpty();
    }

    /** Checks that the API spells statuses in lowercase. */
    @Test
    void serializesAsLowercase() {
        assertThat(ClipStatus.READY.value()).isEqualTo("ready");
        assertThat(ClipStatus.RECEIVED.allowedTransitionNames()).containsExactly("processing", "failed");
    }

    /** Checks that parsing ignores case and spaces and rejects unknown names. */
    @Test
    void parsesLooselyButRejectsUnknownNames() {
        assertThat(ClipStatus.parse(" Ready ")).contains(ClipStatus.READY);
        assertThat(ClipStatus.parse("archived")).isEqualTo(Optional.empty());
        assertThat(ClipStatus.parse(null)).isEqualTo(Optional.empty());
    }

    /** Checks that a clip refuses a forbidden move and keeps its status. */
    @Test
    void clipRefusesForbiddenMove() {
        Clip clip = new Clip("Walk-off homer", "baseball", null, 42, "camera-3");
        assertThatThrownBy(() -> clip.moveTo(ClipStatus.PUBLISHED, null))
                .isInstanceOf(IllegalTransitionException.class)
                .hasMessage("A received clip cannot move to published.");
        assertThat(clip.getStatus()).isEqualTo(ClipStatus.RECEIVED);
    }

    /** Checks that a failure reason is kept on failed and cleared on retry. */
    @Test
    void failureReasonIsClearedOnRetry() {
        Clip clip = new Clip("Buzzer beater", "basketball", null, 15, "feed-a");
        clip.moveTo(ClipStatus.FAILED, "Corrupt file");
        assertThat(clip.getFailureReason()).isEqualTo("Corrupt file");
        clip.moveTo(ClipStatus.RECEIVED, null);
        assertThat(clip.getFailureReason()).isNull();
    }

    /** Checks which statuses allow a delete. */
    @Test
    void onlyReceivedAndFailedClipsAreDeletable() {
        Clip clip = new Clip("Penalty save", "soccer", null, 20, "feed-b");
        assertThat(clip.isDeletable()).isTrue();
        clip.moveTo(ClipStatus.PROCESSING, null);
        assertThat(clip.isDeletable()).isFalse();
        clip.moveTo(ClipStatus.FAILED, "Encoder crashed");
        assertThat(clip.isDeletable()).isTrue();
    }
}
