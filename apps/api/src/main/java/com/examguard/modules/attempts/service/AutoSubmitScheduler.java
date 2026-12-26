package com.examguard.modules.attempts.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AutoSubmitScheduler {

    private static final Logger log = LoggerFactory.getLogger(AutoSubmitScheduler.class);
    private final AttemptCommandService attemptCommandService;

    public AutoSubmitScheduler(AttemptCommandService attemptCommandService) {
        this.attemptCommandService = attemptCommandService;
    }

    @Scheduled(fixedDelay = 10_000L, initialDelay = 10_000L)
    public void autoSubmitExpiredAttempts() {
        try {
            int processed = attemptCommandService.processExpiredAttempts();
            if (processed > 0) {
                log.info("AutoSubmitScheduler processed {} expired attempt(s)", processed);
            }
        } catch (Exception ex) {
            log.error("AutoSubmitScheduler run failed: {}", ex.getMessage());
        }
    }
}

