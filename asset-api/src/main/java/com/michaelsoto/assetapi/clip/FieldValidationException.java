/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: Signals a bad value that annotations cannot catch, such as a failed
 *         move with no reason; the API answers 400 in the same shape as other
 *         validation errors.
 * Decision: Rules that depend on two fields together (the target status and the
 *           reason) are checked in code, then reported exactly like annotation
 *           errors, so clients handle one error format.
 */
package com.michaelsoto.assetapi.clip;

public class FieldValidationException extends RuntimeException {

    private final String field;
    private final String fieldMessage;

    /**
     * Creates the exception for one bad field.
     *
     * @param detail       the sentence shown as the problem's detail
     * @param field        the field at fault
     * @param fieldMessage what is wrong with it
     */
    public FieldValidationException(String detail, String field, String fieldMessage) {
        super(detail);
        this.field = field;
        this.fieldMessage = fieldMessage;
    }

    /** @return the field at fault */
    public String getField() {
        return field;
    }

    /** @return what is wrong with the field */
    public String getFieldMessage() {
        return fieldMessage;
    }
}
