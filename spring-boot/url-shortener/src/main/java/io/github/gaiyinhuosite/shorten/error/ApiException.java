package io.github.gaiyinhuosite.shorten.error;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;

public final class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final ErrorCode code;
    private final LinkedHashMap<String, String> fields;
    private final Duration retryAfter;

    public ApiException(ErrorCode code, String message) {
        this(code, message, null, null);
    }

    public ApiException(ErrorCode code, String message, Map<String, String> fields, Duration retryAfter) {
        super(Objects.requireNonNull(message, "message"));
        this.code = Objects.requireNonNull(code, "code");
        this.fields = fields == null || fields.isEmpty() ? null : new LinkedHashMap<>(fields);
        this.retryAfter = retryAfter;
    }

    public static ApiException validation(String message) {
        return new ApiException(ErrorCode.VALIDATION, message);
    }

    public static ApiException taken() {
        return new ApiException(ErrorCode.CODE_TAKEN, "custom code is already taken");
    }

    public static ApiException notFound(String code) {
        return new ApiException(ErrorCode.NOT_FOUND, "short link " + code + " not found");
    }

    public static ApiException gone() {
        return new ApiException(ErrorCode.GONE, "short link has expired");
    }

    public static ApiException rateLimited(Duration retryAfter) {
        return new ApiException(ErrorCode.RATE_LIMITED, "too many link creations", null, retryAfter);
    }

    public ErrorCode code() {
        return code;
    }

    public Map<String, String> fields() {
        return fields == null ? null : Map.copyOf(fields);
    }

    public Duration retryAfter() {
        return retryAfter;
    }

    public HttpStatus status() {
        return switch (code) {
            case VALIDATION -> HttpStatus.BAD_REQUEST;
            case CODE_TAKEN -> HttpStatus.CONFLICT;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case GONE -> HttpStatus.GONE;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
        };
    }
}
