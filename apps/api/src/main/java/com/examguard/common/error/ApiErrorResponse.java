package com.examguard.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorResponse(
        String code,
        String traceId,
        Instant timestamp,
        List<FieldErrorItem> fieldErrors
) {
    public record FieldErrorItem(String field, String code) {}
}

