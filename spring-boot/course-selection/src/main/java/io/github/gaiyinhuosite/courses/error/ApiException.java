package io.github.gaiyinhuosite.courses.error;

import org.springframework.http.HttpStatus;

public final class ApiException extends RuntimeException {

    private final ErrorCode code;

    public ApiException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }

    public HttpStatus status() {
        return switch (code) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case VALIDATION -> HttpStatus.BAD_REQUEST;
            case DUPLICATE, ALREADY_ENROLLED, COURSE_FULL, CREDIT_LIMIT, TIME_CONFLICT -> HttpStatus.CONFLICT;
        };
    }
}
