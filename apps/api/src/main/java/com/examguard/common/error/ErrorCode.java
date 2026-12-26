package com.examguard.common.error;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
    PASSWORD_POLICY_FAILED(HttpStatus.BAD_REQUEST),
    INVALID_RESET_TOKEN(HttpStatus.BAD_REQUEST),
    INVALID_IMPORT_FILE(HttpStatus.BAD_REQUEST),
    CANNOT_DISABLE_SELF(HttpStatus.BAD_REQUEST),
    INVALID_FILE_TYPE(HttpStatus.BAD_REQUEST),
    FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE),
    EXAM_ALREADY_PUBLISHED(HttpStatus.CONFLICT),
    EXAM_DRAFT_ALREADY_EXISTS(HttpStatus.CONFLICT),
    QUESTION_IN_USE(HttpStatus.CONFLICT),
    INSUFFICIENT_QUESTIONS(HttpStatus.BAD_REQUEST),
    AUTH_INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED),
    AUTH_SESSION_EXPIRED(HttpStatus.UNAUTHORIZED),
    AUTH_ACCOUNT_DISABLED(HttpStatus.FORBIDDEN),
    ACCESS_DENIED(HttpStatus.FORBIDDEN),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND),
    DUPLICATE_RESOURCE(HttpStatus.CONFLICT),
    ENTITY_IN_USE(HttpStatus.CONFLICT),
    CONFLICT_CONCURRENT_UPDATE(HttpStatus.CONFLICT),
    AUTH_ACCOUNT_LOCKED(HttpStatus.LOCKED),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS),
    AI_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus httpStatus;

    ErrorCode(HttpStatus httpStatus) {
        this.httpStatus = httpStatus;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
