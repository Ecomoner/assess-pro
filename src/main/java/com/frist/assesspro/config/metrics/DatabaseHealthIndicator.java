package com.frist.assesspro.config.metrics;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Проверка доступности БД.
 *
 * Детали ошибки намеренно не попадают в ответ: /actuator/health доступен без
 * аутентификации, а текст исключения JDBC раскрывает хост, схему и драйвер.
 * Причина пишется только в серверный лог.
 */
@Component
@Slf4j
public class DatabaseHealthIndicator implements HealthIndicator {

    private final JdbcTemplate jdbcTemplate;

    public DatabaseHealthIndicator(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Health health() {
        try {
            Integer result = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            if (result != null && result == 1) {
                return Health.up().build();
            }
            log.warn("Проверка БД вернула неожиданный результат: {}", result);
            return Health.down().build();
        } catch (Exception e) {
            log.error("Проверка доступности БД не прошла", e);
            return Health.down().build();
        }
    }
}