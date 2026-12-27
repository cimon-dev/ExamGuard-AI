package com.examguard.modules.notifications.service;

import com.examguard.common.dto.PageResponse;
import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.notifications.entity.NotificationEntity;
import com.examguard.modules.notifications.repository.NotificationRepository;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final JavaMailSender mailSender;

    @Value("${app.smtp.enabled:false}")
    private boolean smtpEnabled;

    @Value("${app.smtp.from:no-reply@examguard.local}")
    private String smtpFrom;

    public NotificationService(
            NotificationRepository notificationRepository,
            UserRepository userRepository,
            SimpMessagingTemplate messagingTemplate,
            ObjectProvider<JavaMailSender> mailSenderProvider
    ) {
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
        this.messagingTemplate = messagingTemplate;
        this.mailSender = mailSenderProvider.getIfAvailable();
    }

    public record NotificationView(
            UUID id,
            String notificationType,
            String title,
            String body,
            String actionUrl,
            boolean read,
            Instant readAt,
            Instant createdAt
    ) {
        public static NotificationView from(NotificationEntity e) {
            return new NotificationView(
                    e.getId(), e.getNotificationType(), e.getTitle(), e.getBody(),
                    e.getActionUrl(), e.isRead(), e.getReadAt(), e.getCreatedAt()
            );
        }
    }

    @Transactional
    public NotificationView sendInApp(UUID recipientId, String type, String title, String body, String actionUrl) {
        return sendInApp(recipientId, type, title, body, actionUrl, false);
    }

    @Transactional
    public NotificationView sendInApp(
            UUID recipientId,
            String type,
            String title,
            String body,
            String actionUrl,
            boolean alsoEmailIfEnabled
    ) {
        Instant now = Instant.now();
        NotificationEntity entity = new NotificationEntity();
        entity.setId(UUID.randomUUID());
        entity.setRecipientId(recipientId);
        entity.setChannel("IN_APP");
        entity.setNotificationType(type);
        entity.setTitle(title);
        entity.setBody(body);
        entity.setActionUrl(actionUrl);
        entity.setRead(false);
        entity.setSentAt(now);
        entity.setDeliveryStatus("DELIVERED");
        entity.setCreatedAt(now);
        notificationRepository.save(entity);

        NotificationView view = NotificationView.from(entity);
        try {
            messagingTemplate.convertAndSend("/topic/users/" + recipientId + "/notifications", view);
            messagingTemplate.convertAndSendToUser(recipientId.toString(), "/queue/notifications", view);
        } catch (Exception ex) {
            log.warn("WS notification push failed [recipientId={}]: {}", recipientId, ex.getMessage());
        }

        if (alsoEmailIfEnabled && smtpEnabled && mailSender != null) {
            sendEmailQuietly(recipientId, type, title, body, actionUrl, now);
        }
        return view;
    }

    private void sendEmailQuietly(UUID recipientId, String type, String title, String body, String actionUrl, Instant now) {
        UserEntity user = userRepository.findById(recipientId).orElse(null);
        if (user == null || user.getEmail() == null || user.getEmail().isBlank()) return;

        NotificationEntity mailLog = new NotificationEntity();
        mailLog.setId(UUID.randomUUID());
        mailLog.setRecipientId(recipientId);
        mailLog.setChannel("EMAIL");
        mailLog.setNotificationType(type);
        mailLog.setTitle(title);
        mailLog.setBody(body);
        mailLog.setActionUrl(actionUrl);
        mailLog.setRead(false);
        mailLog.setSentAt(now);
        mailLog.setCreatedAt(now);
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(smtpFrom);
            msg.setTo(user.getEmail());
            msg.setSubject("[ExamGuard AI] " + title);
            msg.setText(body);
            mailSender.send(msg);
            mailLog.setDeliveryStatus("SENT");
        } catch (Exception ex) {
            log.warn("SMTP email notification failed [recipientId={}]: {}", recipientId, ex.getMessage());
            mailLog.setDeliveryStatus("FAILED");
        }
        notificationRepository.save(mailLog);
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationView> listMyNotifications(int page, int size) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        int safeSize = Math.min(Math.max(size, 1), 50);
        int safePage = Math.max(page, 0);
        return PageResponse.from(
                notificationRepository.findByRecipientIdAndChannelOrderByCreatedAtDesc(
                        actor.userId(), "IN_APP", PageRequest.of(safePage, safeSize)),
                NotificationView::from
        );
    }

    @Transactional(readOnly = true)
    public long getMyUnreadCount() {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        return notificationRepository.countByRecipientIdAndChannelAndReadFalse(actor.userId(), "IN_APP");
    }

    @Transactional
    public NotificationView markRead(UUID notificationId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        NotificationEntity n = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Notification not found"));
        if (!n.getRecipientId().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Cannot modify another user's notification");
        }
        if (!n.isRead()) {
            n.setRead(true);
            n.setReadAt(Instant.now());
            notificationRepository.save(n);
        }
        return NotificationView.from(n);
    }

    @Transactional
    public int markAllRead() {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        return notificationRepository.markAllRead(actor.userId(), Instant.now());
    }
}

