package comp5348.store.web;

import org.springframework.http.HttpStatus;

public record ApiError(int status, String code, String message) {

    static ApiError of(HttpStatus status, String code, String message) {
        return new ApiError(status.value(), code, message);
    }
}

final class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    HttpStatus status() {
        return status;
    }

    String code() {
        return code;
    }
}
