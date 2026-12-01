package com.livematch.aggregator.api;

import java.util.Comparator;
import java.util.List;

import com.livematch.aggregator.ingest.UnknownProviderMatchException;
import com.livematch.aggregator.ingest.push.InvalidEventException;
import com.livematch.aggregator.query.MatchNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every error into an RFC 9457 problem document ({@code application/problem+json}), so
 * clients and providers see one error format.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** One entry of the {@code errors} list in a validation problem document. */
    public record FieldProblem(String field, String message) {
    }

    /** Read API: the match id is not known. */
    @ExceptionHandler(MatchNotFoundException.class)
    public ProblemDetail handleUnknownMatch(MatchNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
        problem.setTitle("Unknown match");
        return problem;
    }

    /** Webhook: the event is valid, but its provider match id is not mapped to any match. */
    @ExceptionHandler(UnknownProviderMatchException.class)
    public ProblemDetail handleUnknownProviderMatch(UnknownProviderMatchException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, exception.getMessage());
        problem.setTitle("Unknown provider match");
        return problem;
    }

    /** Webhook: the event carries nothing to store. */
    @ExceptionHandler(InvalidEventException.class)
    public ProblemDetail handleInvalidEvent(InvalidEventException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
        problem.setTitle("Invalid event");
        return problem;
    }

    /** Webhook: a field is missing or has an invalid value. Lists every offending field. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        List<FieldProblem> errors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldProblem(error.getField(), String.valueOf(error.getDefaultMessage())))
                .sorted(Comparator.comparing(FieldProblem::field).thenComparing(FieldProblem::message))
                .toList();

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "The request body failed validation.");
        problem.setTitle("Invalid event");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(exception, problem, headers, status, request);
    }

    /** Webhook: the body is missing, is not JSON, or has a value of the wrong type. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                status, "The request body is missing, is not valid JSON, or contains a value of the wrong type.");
        problem.setTitle("Malformed request body");
        return handleExceptionInternal(exception, problem, headers, status, request);
    }

    /**
     * Anything unexpected, such as the database being unavailable. Nothing was committed, so a
     * provider can safely retry the same delivery.
     */
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception exception) {
        log.error("Unexpected error while handling a request", exception);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error. The request can be retried.");
        problem.setTitle("Internal error");
        return problem;
    }
}
