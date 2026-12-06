package com.frist.assesspro.dto.statistics;

/**
 * Строка агрегата «тестировщик × тест», посчитанная в SQL.
 *
 * Нужна, чтобы страница агрегированной статистики не загружала все попытки
 * в память: GROUP BY выполняется базой, Java получает уже готовые числа.
 *
 * @param userId             идентификатор тестировщика
 * @param username           логин тестировщика
 * @param firstName          имя (для сортировки по ФИО)
 * @param lastName           фамилия (для сортировки по ФИО)
 * @param totalAttempts      всего попыток
 * @param completedAttempts  попыток со статусом COMPLETED
 * @param averagePercentage  средний процент по завершённым попыткам (учитываются только > 0)
 * @param bestPercentage     лучший процент по завершённым попыткам
 * @param worstPercentage    худший процент по завершённым попыткам
 * @param totalDurationMinutes суммарная длительность завершённых попыток, мин
 * @param firstAttemptDate   дата первой попытки
 * @param lastAttemptDate    дата последней попытки
 */
public record TesterAttemptAggregateRow(
        Long userId,
        String username,
        String firstName,
        String lastName,
        Long totalAttempts,
        Long completedAttempts,
        Double averagePercentage,
        Double bestPercentage,
        Double worstPercentage,
        Double totalDurationMinutes,
        java.time.LocalDateTime firstAttemptDate,
        java.time.LocalDateTime lastAttemptDate
) {
}