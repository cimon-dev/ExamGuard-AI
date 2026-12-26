package com.examguard.common.error;

public class AppException extends RuntimeException {

    private final ErrorCode errorCode;

    public AppException(ErrorCode errorCode, String internalLogMessage) {
        super(internalLogMessage);
        this.errorCode = errorCode;
    }

    public AppException(ErrorCode errorCode, String internalLogMessage, Throwable cause) {
        super(internalLogMessage, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}

