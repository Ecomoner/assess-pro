package com.frist.assesspro.dto.statistics;

import com.frist.assesspro.service.TestAttemptFinalizationSideEffects;
import com.frist.assesspro.service.metrics.MetricsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class TestAttemptMetricsListener {

    private final MetricsService metricsService;
    private final TestAttemptFinalizationSideEffects finalizationSideEffects;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAttemptStarted(TestAttemptStartedEvent event) {
        metricsService.incrementTestsStarted();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAttemptFinalized(TestAttemptFinalizedEvent event) {
        finalizationSideEffects.afterCommit(event);
    }
}
