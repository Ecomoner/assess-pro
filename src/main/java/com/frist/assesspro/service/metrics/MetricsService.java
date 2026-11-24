package com.frist.assesspro.service.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicLong;

@Service
public class MetricsService {

    private final MeterRegistry meterRegistry;
    private final Counter testsStartedCounter;
    private final Counter testsCompletedCounter;
    private final Counter testsTimedOutCounter;
    private final Counter usersRegisteredCounter;
    private final Counter questionsCreatedCounter;

    public MetricsService(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;

        // Счетчики
        this.testsStartedCounter = Counter.builder("assesspro.tests.started")
                .description("Количество начатых тестов")
                .register(meterRegistry);

        this.testsCompletedCounter = Counter.builder("assesspro.tests.completed")
                .description("Количество тестов, завершённых до истечения лимита")
                .register(meterRegistry);

        this.testsTimedOutCounter = Counter.builder("assesspro.tests.timed_out")
                .description("Количество попыток, завершённых по таймауту")
                .register(meterRegistry);

        this.usersRegisteredCounter = Counter.builder("assesspro.users.registered")
                .description("Количество зарегистрированных пользователей")
                .register(meterRegistry);

        this.questionsCreatedCounter = Counter.builder("assesspro.questions.created")
                .description("Количество созданных вопросов")
                .register(meterRegistry);

        // Гейдж для активных пользователей

        // Таймер для измерения времени ответа
        Timer.Sample sample = Timer.start(meterRegistry);
    }

    // Методы для инкремента счетчиков
    public void incrementTestsStarted() {
        testsStartedCounter.increment();
    }

    public void incrementTestsCompleted() {
        testsCompletedCounter.increment();
    }

    public void incrementTestsTimedOut() {
        testsTimedOutCounter.increment();
    }

    public void incrementUsersRegistered() {
        usersRegisteredCounter.increment();
    }

    public void incrementQuestionsCreated() {
        questionsCreatedCounter.increment();
    }

    // Метод для измерения времени выполнения
    public Timer.Sample startTimer() {
        return Timer.start(meterRegistry);
    }

    public void stopTimer(Timer.Sample sample, String endpoint) {
        sample.stop(Timer.builder("assesspro.request.duration")
                .description("Время выполнения запроса")
                .tag("endpoint", endpoint)
                .register(meterRegistry));
    }
}
