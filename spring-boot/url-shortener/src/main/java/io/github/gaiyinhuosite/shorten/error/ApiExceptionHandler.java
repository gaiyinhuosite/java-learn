package io.github.gaiyinhuosite.shorten.error;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> handleApi(ApiException exception, HttpServletRequest request) {
        ProblemDetail problem = problem(exception.status(), exception.getMessage(), exception.code(), request);
        if (exception.fields() != null) {
            problem.setProperty("fields", exception.fields());
        }
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(exception.status());
        if (exception.retryAfter() != null) {
            long millis = Math.max(1L, exception.retryAfter().toMillis());
            long seconds = Math.max(1L, (millis + 999L) / 1000L);
            builder.header(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
            problem.setProperty("retryAfter", seconds);
        }
        return builder.body(problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> handleValidation(
            MethodArgumentNotValidException exception, HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(field -> fields.putIfAbsent(
                field.getField(), field.getDefaultMessage() == null ? "invalid" : field.getDefaultMessage()));
        ApiException api = new ApiException(ErrorCode.VALIDATION, "request is invalid", fields, null);
        return handleApi(api, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> handleUnreadable(
            HttpMessageNotReadableException exception, HttpServletRequest request) {
        return handleApi(ApiException.validation("request body is not valid JSON"), request);
    }

    private static ProblemDetail problem(
            HttpStatus status, String detail, ErrorCode code, HttpServletRequest request) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setTitle(status.getReasonPhrase());
        body.setType(URI.create("urn:shortener:" + code.name().toLowerCase(Locale.ROOT)));
        body.setInstance(URI.create(request.getRequestURI()));
        body.setProperty("code", code.name());
        return body;
    }
}
