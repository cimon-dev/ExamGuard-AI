package com.examguard.modules.audit.service;

import com.examguard.common.dto.PageResponse;
import com.examguard.common.web.TraceIdFilter;
import com.examguard.modules.audit.dto.AuditLogResponse;
import com.examguard.modules.audit.entity.AuditLogEntity;
import com.examguard.modules.audit.repository.AuditLogRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    public AuditService(AuditLogRepository auditLogRepository, ObjectMapper objectMapper) {
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void record(
            String actionCode,
            String entityType,
            String entityId,
            String reason,
            Object beforeState,
            Object afterState
    ) {
        ExamGuardPrincipal principal = SecurityUtils.currentPrincipalOptional().orElse(null);
        recordAs(
                principal != null ? principal.userId() : null,
                principal != null ? principal.primaryRole() : "SYSTEM",
                actionCode,
                entityType,
                entityId,
                reason,
                beforeState,
                afterState
        );
    }

    @Transactional
    public void recordAs(
            UUID actorId,
            String actorRole,
            String actionCode,
            String entityType,
            String entityId,
            String reason,
            Object beforeState,
            Object afterState
    ) {
        AuditLogEntity entity = new AuditLogEntity();
        entity.setId(UUID.randomUUID());
        entity.setActorId(actorId);
        entity.setActorRole(actorRole);
        entity.setActionCode(actionCode);
        entity.setEntityType(entityType);
        entity.setEntityId(entityId);
        entity.setReason(reason);
        entity.setBeforeJson(toJson(beforeState));
        entity.setAfterJson(toJson(afterState));
        entity.setIpAddress(extractClientIp());
        entity.setTraceId(MDC.get(TraceIdFilter.MDC_KEY));
        entity.setCreatedAt(Instant.now());
        auditLogRepository.save(entity);
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> search(
            UUID actorId,
            String actionCode,
            String entityType,
            Instant fromTime,
            Instant toTime,
            int page,
            int size
    ) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        String cleanAction = (actionCode != null && !actionCode.isBlank()) ? actionCode.trim() : null;
        String cleanEntity = (entityType != null && !entityType.isBlank()) ? entityType.trim() : null;

        Specification<AuditLogEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (actorId != null) predicates.add(cb.equal(root.get("actorId"), actorId));
            if (cleanAction != null) predicates.add(cb.equal(root.get("actionCode"), cleanAction));
            if (cleanEntity != null) predicates.add(cb.equal(root.get("entityType"), cleanEntity));
            if (fromTime != null) predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromTime));
            if (toTime != null) predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), toTime));
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return PageResponse.from(
                auditLogRepository.findAll(spec, PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"))),
                AuditLogResponse::from
        );
    }

    private String toJson(Object value) {
        if (value == null) return null;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize audit payload: {}", ex.getMessage());
            return null;
        }
    }

    private String extractClientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest req = attrs.getRequest();
            String forwarded = req.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
            return req.getRemoteAddr();
        }
        return null;
    }
}
