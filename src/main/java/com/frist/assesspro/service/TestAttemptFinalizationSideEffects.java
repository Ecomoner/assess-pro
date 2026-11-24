package com.frist.assesspro.service;

import com.frist.assesspro.dto.statistics.TestAttemptFinalizedEvent;
import com.frist.assesspro.entity.Notification;
import com.frist.assesspro.entity.TestAttempt;
import com.frist.assesspro.entity.User;
import com.frist.assesspro.repository.TestAttemptRepository;
import com.frist.assesspro.service.metrics.MetricsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class TestAttemptFinalizationSideEffects {

    private final TestAttemptRepository testAttemptRepository;
    private final ManagerService managerService;
    private final NotificationService notificationService;
    private final CacheManager cacheManager;
    private final MetricsService metricsService;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void afterCommit(TestAttemptFinalizedEvent event) {
        if (event.status() == TestAttempt.AttemptStatus.TIMEOUT) {
            metricsService.incrementTestsTimedOut();
        } else if (event.status() == TestAttempt.AttemptStatus.COMPLETED) {
            metricsService.incrementTestsCompleted();
        }
        evict("testerStatistics");
        evict("testerStats");

        if (event.status() != TestAttempt.AttemptStatus.TIMEOUT) {
            return;
        }

        TestAttempt attempt = testAttemptRepository.findById(event.attemptId()).orElse(null);
        if (attempt == null) {
            log.warn("Attempt {} committed but disappeared before timeout notification", event.attemptId());
            return;
        }

        List<User> managers = managerService.getManagersForTester(attempt.getUser().getId());
        String message = String.format("Время прохождения теста «%s» истекло", attempt.getTest().getTitle());
        for (User manager : managers) {
            notificationService.createNotification(
                    manager,
                    message,
                    Notification.NotificationType.ATTEMPT_TIMED_OUT,
                    attempt.getId());
        }
    }

    private void evict(String name) {
        Cache cache = cacheManager.getCache(name);
        if (cache != null) {
            cache.clear();
        }
    }
}
