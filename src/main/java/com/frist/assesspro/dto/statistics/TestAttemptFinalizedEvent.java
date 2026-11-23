package com.frist.assesspro.dto.statistics;

import com.frist.assesspro.entity.TestAttempt;

public record TestAttemptFinalizedEvent(Long attemptId, TestAttempt.AttemptStatus status) {
}
