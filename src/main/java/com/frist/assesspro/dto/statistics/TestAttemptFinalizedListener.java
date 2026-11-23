package com.frist.assesspro.dto.statistics;

import com.frist.assesspro.service.metrics.MetricsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class TestAttemptFinalizedListener {

    private final MetricsService metricsService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAttemptFinalized(TestAttemptFinalizedEvent event) {
        metricsService.incrementTestsCompleted();
        log.debug("Updated completion metric for attempt {}, status {}",
                event.attemptId(), event.status());
    }
}
