package com.examguard.modules.audit.dto;

import com.examguard.modules.audit.entity.AuditLogEntity;

import java.time.Instant;
import java.util.UUID;

public record AuditLogResponse(
        UUID id,
        UUID actorId,
        String actorRole,
        String actionCode,
        String entityType,
        String entityId,
        String reason,
        String beforeJson,
        String afterJson,
        String ipAddress,
        String traceId,
        Instant createdAt
) {
    public static AuditLogResponse from(AuditLogEntity e) {
        return new AuditLogResponse(
                e.getId(),
                e.getActorId(),
                e.getActorRole(),
                e.getActionCode(),
                e.getEntityType(),
                e.getEntityId(),
                e.getReason(),
                e.getBeforeJson(),
                e.getAfterJson(),
                e.getIpAddress(),
                e.getTraceId(),
                e.getCreatedAt()
        );
    }
}

