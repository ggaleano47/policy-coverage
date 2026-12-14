package io.github.ggaleano47.coverage.api;

import io.github.ggaleano47.coverage.application.PolicyAlreadyExistsException;
import io.github.ggaleano47.coverage.application.PolicyNotFoundException;
import io.github.ggaleano47.coverage.domain.CoverageNotFoundException;
import io.github.ggaleano47.coverage.domain.InsufficientCoverageException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps business errors to RFC 9457 problem responses. */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(InsufficientCoverageException.class)
    public ProblemDetail insufficientCoverage(InsufficientCoverageException e) {
        // 422: the request is well-formed, but the business rule (never pay above the limit) rejects it.
        return ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(422), e.getMessage());
    }

    @ExceptionHandler({PolicyNotFoundException.class, CoverageNotFoundException.class})
    public ProblemDetail notFound(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(PolicyAlreadyExistsException.class)
    public ProblemDetail alreadyExists(PolicyAlreadyExistsException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail invalidArgument(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }
}
