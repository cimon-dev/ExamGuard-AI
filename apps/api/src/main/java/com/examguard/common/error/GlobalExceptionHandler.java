package com.examguard.common.error;

import com.examguard.common.web.TraceIdFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiErrorResponse> handleAppException(AppException ex) {
        String traceId = currentTraceId();
        log.warn("Application error [code={}, traceId={}]: {}", ex.getErrorCode().name(), traceId, ex.getMessage());
        return ResponseEntity
                .status(ex.getErrorCode().getHttpStatus())
                .body(new ApiErrorResponse(ex.getErrorCode().name(), traceId, Instant.now(), null));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        String traceId = currentTraceId();
        List<ApiErrorResponse.FieldErrorItem> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ApiErrorResponse.FieldErrorItem(fe.getField(), "INVALID_VALUE"))
                .toList();
        return ResponseEntity
                .status(ErrorCode.VALIDATION_FAILED.getHttpStatus())
                .body(new ApiErrorResponse(ErrorCode.VALIDATION_FAILED.name(), traceId, Instant.now(), fieldErrors));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccessDenied(AccessDeniedException ex) {
        String traceId = currentTraceId();
        log.warn("Access denied [traceId={}]", traceId);
        return ResponseEntity
                .status(ErrorCode.ACCESS_DENIED.getHttpStatus())
                .body(new ApiErrorResponse(ErrorCode.ACCESS_DENIED.name(), traceId, Instant.now(), null));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(NoResourceFoundException ex) {
        String traceId = currentTraceId();
        return ResponseEntity
                .status(ErrorCode.RESOURCE_NOT_FOUND.getHttpStatus())
                .body(new ApiErrorResponse(ErrorCode.RESOURCE_NOT_FOUND.name(), traceId, Instant.now(), null));
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ApiErrorResponse> handleOptimisticLock(ObjectOptimisticLockingFailureException ex) {
        String traceId = currentTraceId();
        log.warn("Optimistic lock conflict [traceId={}]: {}", traceId, ex.getMessage());
        return ResponseEntity
                .status(ErrorCode.CONFLICT_CONCURRENT_UPDATE.getHttpStatus())
                .body(new ApiErrorResponse(ErrorCode.CONFLICT_CONCURRENT_UPDATE.name(), traceId, Instant.now(), null));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleDataIntegrity(DataIntegrityViolationException ex) {
        String traceId = currentTraceId();
        log.warn("Data integrity violation [traceId={}]: {}", traceId, ex.getMostSpecificCause().getMessage());
        return ResponseEntity
                .status(ErrorCode.DUPLICATE_RESOURCE.getHttpStatus())
                .body(new ApiErrorResponse(ErrorCode.DUPLICATE_RESOURCE.name(), traceId, Instant.now(), null));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        String traceId = currentTraceId();
        log.warn("Upload size exceeded [traceId={}]: {}", traceId, ex.getMessage());
        return ResponseEntity
                .status(ErrorCode.FILE_TOO_LARGE.getHttpStatus())
                .body(new ApiErrorResponse(ErrorCode.FILE_TOO_LARGE.name(), traceId, Instant.now(), null));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex) {
        String traceId = currentTraceId();
        log.error("Unhandled exception [traceId={}]", traceId, ex);
        return ResponseEntity
                .status(ErrorCode.INTERNAL_ERROR.getHttpStatus())
                .body(new ApiErrorResponse(ErrorCode.INTERNAL_ERROR.name(), traceId, Instant.now(), null));
    }

    private String currentTraceId() {
        String traceId = MDC.get(TraceIdFilter.MDC_KEY);
        return traceId != null ? traceId : "unknown";
    }
}

