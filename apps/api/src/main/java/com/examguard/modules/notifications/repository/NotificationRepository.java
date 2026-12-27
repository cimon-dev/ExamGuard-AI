package com.examguard.modules.notifications.repository;

import com.examguard.modules.notifications.entity.NotificationEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<NotificationEntity, UUID> {
    Page<NotificationEntity> findByRecipientIdAndChannelOrderByCreatedAtDesc(UUID recipientId, String channel, Pageable pageable);
    long countByRecipientIdAndChannelAndReadFalse(UUID recipientId, String channel);

    @Modifying
    @Query("UPDATE NotificationEntity n SET n.read = true, n.readAt = :now WHERE n.recipientId = :uid AND n.channel = 'IN_APP' AND n.read = false")
    int markAllRead(@Param("uid") UUID recipientId, @Param("now") Instant now);
}

