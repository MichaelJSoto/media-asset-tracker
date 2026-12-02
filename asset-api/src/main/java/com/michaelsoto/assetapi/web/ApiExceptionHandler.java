/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: Turns every error into an RFC 9457 problem detail with a stable type URI.
 * Decision: One handler for the whole API means every error has the same shape
 *           (type, title, status, detail, instance, plus extra fields), so a client
 *           needs one error parser. Validation errors list each bad field in the
 *           order the request declares them, so the output is the same on every run.
 *           Database error text never reaches the client; it could name tables.
 */
package com.michaelsoto.assetapi.web;

import java.net.URI;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.michaelsoto.assetapi.clip.ClipNotDeletableException;
import com.michaelsoto.assetapi.clip.ClipNotFoundException;
import com.michaelsoto.assetapi.clip.FieldValidationException;
import com.michaelsoto.assetapi.clip.IllegalTransitionException;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    /** Base of every problem type URI. */
    static final String TYPE_BASE = "https://media-asset-tracker.example/problems/";

    /**
     * Answers 404 for an unknown clip id.
     *
     * @param ex      the exception
     * @param request the HTTP request, for the instance field
     * @return the problem detail
     */
    @ExceptionHandler(ClipNotFoundException.class)
    public ProblemDetail handleNotFound(ClipNotFoundException ex, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "clip-not-found", "Clip not found", ex.getMessage(), request);
    }

    /**
     * Answers 409 for a forbidden status move, with the moves that are allowed.
     *
     * @param ex      the exception
     * @param request the HTTP request
     * @return the problem detail
     */
    @ExceptionHandler(IllegalTransitionException.class)
    public ProblemDetail handleIllegalTransition(IllegalTransitionException ex, HttpServletRequest request) {
        ProblemDetail problem = problem(
                HttpStatus.CONFLICT, "illegal-transition", "Illegal status change", ex.getMessage(), request);
        problem.setProperty("currentStatus", ex.getCurrent().value());
        problem.setProperty("requestedStatus", ex.getRequested().value());
        problem.setProperty("allowedTransitions", ex.getCurrent().allowedTransitionNames());
        return problem;
    }

    /**
     * Answers 409 for a delete of a clip that is in progress or published.
     *
     * @param ex      the exception
     * @param request the HTTP request
     * @return the problem detail
     */
    @ExceptionHandler(ClipNotDeletableException.class)
    public ProblemDetail handleNotDeletable(ClipNotDeletableException ex, HttpServletRequest request) {
        ProblemDetail problem = problem(
                HttpStatus.CONFLICT, "delete-not-allowed", "Clip cannot be deleted", ex.getMessage(), request);
        problem.setProperty("currentStatus", ex.getCurrent().value());
        return problem;
    }

    /**
     * Answers 409 when two requests changed the same clip at once.
     *
     * @param ex      the exception
     * @param request the HTTP request
     * @return the problem detail
     */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ProblemDetail handleConcurrentEdit(ObjectOptimisticLockingFailureException ex, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "concurrent-update", "Clip changed meanwhile",
                "Someone else changed this clip at the same time. Read it again and retry.", request);
    }

    /**
     * Answers 400 for a rule checked in code, in the same shape as annotation errors.
     *
     * @param ex      the exception
     * @param request the HTTP request
     * @return the problem detail
     */
    @ExceptionHandler(FieldValidationException.class)
    public ProblemDetail handleFieldValidation(FieldValidationException ex, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "validation", "Invalid clip", ex.getMessage(), request);
        problem.setProperty("errors", List.of(Map.of("field", ex.getField(), "message", ex.getFieldMessage())));
        return problem;
    }

    /**
     * Answers 400 when a path value has the wrong type, such as an id that is not a UUID.
     *
     * @param ex      the exception
     * @param request the HTTP request
     * @return the problem detail
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "validation", "Invalid clip",
                "1 field failed validation.", request);
        String expected = ex.getRequiredType() == null ? "value" : ex.getRequiredType().getSimpleName();
        problem.setProperty("errors", List.of(Map.of("field", ex.getName(), "message", "must be a valid " + expected)));
        return problem;
    }

    /**
     * Answers 400 for annotation errors on a request body, one entry per bad field.
     *
     * @param ex      the exception with every field error
     * @param headers response headers
     * @param status  the status Spring chose (400)
     * @param request the web request
     * @return the problem detail as a response
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<String> order = declaredOrder(ex.getBindingResult().getTarget());
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparingInt((FieldError error) -> position(order, error.getField()))
                        .thenComparing(error -> String.valueOf(error.getDefaultMessage())))
                .map(error -> Map.of("field", error.getField(), "message", String.valueOf(error.getDefaultMessage())))
                .toList();
        long fields = errors.stream().map(error -> error.get("field")).distinct().count();
        String detail = fields + (fields == 1 ? " field failed validation." : " fields failed validation.");
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "validation", "Invalid clip", detail,
                ((ServletWebRequest) request).getRequest());
        problem.setProperty("errors", errors);
        return ResponseEntity.badRequest().headers(headers).body(problem);
    }

    /**
     * Builds a problem detail with this API's type URI and the request path.
     *
     * @param status  the HTTP status
     * @param type    the last part of the type URI
     * @param title   a short, fixed summary
     * @param detail  what went wrong in this case
     * @param request the HTTP request
     * @return the problem detail
     */
    private static ProblemDetail problem(
            HttpStatus status, String type, String title, String detail, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_BASE + type));
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    /**
     * Lists a request record's field names in the order they are declared.
     *
     * @param target the request body object, may be null
     * @return the field names, or an empty list if the body is not a record
     */
    private static List<String> declaredOrder(Object target) {
        if (target == null || !target.getClass().isRecord()) {
            return List.of();
        }
        return Arrays.stream(target.getClass().getRecordComponents()).map(component -> component.getName()).toList();
    }

    /**
     * Finds a field's position in the declared order, putting unknown fields last.
     *
     * @param order the declared order
     * @param field the field name
     * @return its index, or the list size if it is not listed
     */
    private static int position(List<String> order, String field) {
        int index = order.indexOf(field);
        return index < 0 ? order.size() : index;
    }
}
