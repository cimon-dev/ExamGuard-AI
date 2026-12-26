package com.examguard.modules.auth.repository;

import com.examguard.modules.auth.entity.LoginEventEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface LoginEventRepository extends JpaRepository<LoginEventEntity, UUID> {
    Page<LoginEventEntity> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);
}

