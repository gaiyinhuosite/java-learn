package io.github.gaiyinhuosite.queue.error;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> handleApi(ApiException exception, HttpServletRequest request) {
        ProblemDetail problem = problem(exception.status(), exception.getMessage(), exception.code(), request);
        if (exception.fields() != null) {
            problem.setProperty("fields", exception.fields());
        }
        return ResponseEntity.status(exception.status()).body(problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> handleValidation(
            MethodArgumentNotValidException exception, HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(field -> fields.putIfAbsent(
                field.getField(), field.getDefaultMessage() == null ? "invalid" : field.getDefaultMessage()));
        return handleApi(new ApiException(ErrorCode.VALIDATION, "request is invalid", fields), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> handleUnreadable(
            HttpMessageNotReadableException exception, HttpServletRequest request) {
        return handleApi(ApiException.validation("request body is not readable"), request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> handleTypeMismatch(
            MethodArgumentTypeMismatchException exception, HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(exception.getName(), "invalid value");
        return handleApi(new ApiException(ErrorCode.VALIDATION, "request is invalid", fields), request);
    }

    private static ProblemDetail problem(
            HttpStatus status, String detail, ErrorCode code, HttpServletRequest request) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setTitle(status.getReasonPhrase());
        body.setType(URI.create("urn:queue:" + code.name().toLowerCase(Locale.ROOT)));
        body.setInstance(URI.create(request.getRequestURI()));
        body.setProperty("code", code.name());
        return body;
    }
}
