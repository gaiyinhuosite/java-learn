package io.github.gaiyinhuosite.library.error;

import org.springframework.http.HttpStatus;

public final class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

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
            case DUPLICATE, NO_COPIES, LOAN_LIMIT, ALREADY_BORROWED, ALREADY_RETURNED -> HttpStatus.CONFLICT;
        };
    }
}
