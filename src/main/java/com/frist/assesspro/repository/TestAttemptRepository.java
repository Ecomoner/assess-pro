package com.frist.assesspro.repository;

import com.frist.assesspro.dto.statistics.TesterAttemptAggregateRow;
import com.frist.assesspro.dto.statistics.ProjectAggregatedStatsDTO;
import com.frist.assesspro.dto.statistics.TesterProjectStatsDTO;
import com.frist.assesspro.dto.statistics.TesterProjectStatsProjection;
import com.frist.assesspro.dto.test.TestHistoryDTO;
import com.frist.assesspro.entity.Notification;
import com.frist.assesspro.entity.TestAttempt;
import com.frist.assesspro.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Repository
public interface TestAttemptRepository extends JpaRepository<TestAttempt, Long> {

    @EntityGraph(value = "TestAttempt.withTest", type = EntityGraph.EntityGraphType.LOAD)
    Optional<TestAttempt> findByTestIdAndUserIdAndStatus(
            Long testId, Long userId, TestAttempt.AttemptStatus status);

    @EntityGraph(value = "TestAttempt.withTest", type = EntityGraph.EntityGraphType.LOAD)
    Optional<TestAttempt> findByIdAndUserUsername(Long id, String username);

    List<TestAttempt> findByUserId(Long userId);

    @Query("SELECT COUNT(ta) FROM TestAttempt ta WHERE ta.user.id = :userId")
    long countByUserId(@Param("userId") Long userId);

    @Query("SELECT COUNT(ta) FROM TestAttempt ta WHERE ta.user.id = :userId AND ta.status = :status")
    long countByUserIdAndStatus(@Param("userId") Long userId,
                                @Param("status") TestAttempt.AttemptStatus status);

    @Query("SELECT COALESCE(AVG(ta.totalScore), 0) FROM TestAttempt ta " +
            "WHERE ta.user.id = :userId AND ta.status = 'COMPLETED'")
    Double findAverageScoreByUserId(@Param("userId") Long userId);

    @Query("SELECT COALESCE(MAX(ta.totalScore), 0) FROM TestAttempt ta " +
            "WHERE ta.user.id = :userId AND ta.status = 'COMPLETED'")
    Integer findBestScoreByUserId(@Param("userId") Long userId);

    @Query("SELECT ta FROM TestAttempt ta WHERE ta.test.id = :testId")
    List<TestAttempt> findByTestId(@Param("testId") Long testId);

    @Query(value = "SELECT " +
            "COUNT(*) as totalAttempts, " +
            "COUNT(CASE WHEN status = 'COMPLETED' THEN 1 END) as completedTests, " +
            "COUNT(CASE WHEN status = 'IN_PROGRESS' THEN 1 END) as inProgressTests, " +
            "COALESCE(SUM(EXTRACT(EPOCH FROM (end_time - start_time))/60), 0) as totalMinutes, " +
            "COALESCE(MAX(total_score), 0) as bestScore " +
            "FROM assess_pro_db.test_attempts ta " +
            "JOIN assess_pro_db.tests t ON ta.test_id = t.id " +
            "WHERE t.created_by = :creatorId",
            nativeQuery = true)
    List<Object[]> findAggregatedStatsByCreator(@Param("creatorId") Long creatorId);

    @Query("SELECT ta FROM TestAttempt ta " +
            "JOIN FETCH ta.user " +
            "JOIN FETCH ta.test " +
            "LEFT JOIN FETCH ta.test.questions " +
            "WHERE ta.test.id = :testId " +
            "ORDER BY ta.startTime DESC")
    Page<TestAttempt> findByTestIdWithUser(@Param("testId") Long testId, Pageable pageable);

    @Query("SELECT ta FROM TestAttempt ta " +
            "JOIN FETCH ta.user " +
            "WHERE ta.test.id = :testId " +
            "AND (LOWER(ta.user.username) LIKE LOWER(CONCAT('%', :search, '%')) " +
            "     OR LOWER(ta.user.lastName) LIKE LOWER(CONCAT('%', :search, '%')) " +
            "     OR LOWER(ta.user.firstName) LIKE LOWER(CONCAT('%', :search, '%'))) " +
            "ORDER BY ta.startTime DESC")
    Page<TestAttempt> searchByTestIdWithUser(@Param("testId") Long testId,
                                             @Param("search") String search,
                                             Pageable pageable);

    long countByTestIdAndUserIdAndStatus(Long testId, Long userId, TestAttempt.AttemptStatus status);

    /** Есть ли у пользователя попытка по тесту в указанном статусе. */
    boolean existsByTestIdAndUserIdAndStatus(Long testId, Long userId, TestAttempt.AttemptStatus status);

    boolean existsByTestIdAndId(Long testId, Long attemptId);

    @Query("SELECT COUNT(ta) > 0 FROM TestAttempt ta " +
            "WHERE ta.test.id = :testId AND ta.user.project.manager.username = :managerUsername")
    boolean existsByTestIdAndTesterProjectManager(@Param("testId") Long testId,
                                                   @Param("managerUsername") String managerUsername);

    @Query("SELECT ta FROM TestAttempt ta " +
            "JOIN FETCH ta.user " +
            "JOIN FETCH ta.test " +
            "WHERE ta.test.id = :testId " +
            "ORDER BY ta.startTime DESC")
    Page<TestAttempt> findAttemptsByTestIdWithUserAndTest(@Param("testId") Long testId, Pageable pageable);

    @Query("SELECT ta FROM TestAttempt ta " +
            "WHERE ta.test.id = :testId AND ta.user.id = :userId AND ta.status IN :statuses " +
            "ORDER BY ta.endTime DESC")
    List<TestAttempt> findLatestByTestIdAndUserIdAndStatuses(@Param("testId") Long testId,
                                                             @Param("userId") Long userId,
                                                             @Param("statuses") Collection<TestAttempt.AttemptStatus> statuses);

    @Query("SELECT ta FROM TestAttempt ta WHERE ta.test.id = :testId " +
            "AND (:dateFromIsNull = true OR ta.startTime >= :dateFrom) " +
            "AND (:dateToIsNull = true OR ta.startTime <= :dateTo)")
    List<TestAttempt> findByTestIdAndDateRange(@Param("testId") Long testId,
                                               @Param("dateFromIsNull") boolean dateFromIsNull,
                                               @Param("dateFrom") LocalDateTime dateFrom,
                                               @Param("dateToIsNull") boolean dateToIsNull,
                                               @Param("dateTo") LocalDateTime dateTo);

    @Query(value = "SELECT " +
            "COALESCE(AVG(total_score), 0), " +
            "COALESCE(SUM(EXTRACT(EPOCH FROM (end_time - start_time)) / 60), 0) " +
            "FROM test_attempts " +
            "WHERE status = 'COMPLETED' AND end_time IS NOT NULL AND start_time IS NOT NULL",
            nativeQuery = true)
    List<Object[]> findAverageScoreAndTotalMinutes();

    @Query("SELECT COUNT(ta) > 0 FROM TestAttempt ta " +
            "WHERE ta.test.id = :testId " +
            "AND ta.user.id = :userId " +
            "AND ta.status = 'COMPLETED' " +
            "AND ta.totalScore < :requiredScore")
    boolean hasFailedAttempt(@Param("testId") Long testId,
                             @Param("userId") Long userId,
                             @Param("requiredScore") Integer requiredScore);

    @Query("SELECT COUNT(ta) > 0 FROM TestAttempt ta " +
            "WHERE ta.test.id = :testId " +
            "AND ta.user.id = :userId " +
            "AND (ta.status = 'TIMEOUT' OR " +
            "(ta.status = 'COMPLETED' AND ta.totalScore < :requiredScore))")
    boolean hasFailedAttemptIncludingTimeout(@Param("testId") Long testId,
                                             @Param("userId") Long userId,
                                             @Param("requiredScore") Integer requiredScore);

    @Query("SELECT new com.frist.assesspro.dto.statistics.ProjectAggregatedStatsDTO(" +
            "COUNT(ta.id), COALESCE(AVG(ta.totalScore), 0)) " +
            "FROM TestAttempt ta " +
            "JOIN ta.user u " +
            "WHERE u.project.id = :projectId AND ta.status = 'COMPLETED'")
    ProjectAggregatedStatsDTO getAggregatedStatsByProjectId(@Param("projectId") Long projectId);

    @Query(value = "SELECT u.id AS userId, u.username AS username, " +
            "u.first_name AS firstName, u.last_name AS lastName, " +
            "COUNT(ta.id) AS attemptCount, " +
            "COALESCE(AVG(ta.total_score), 0.0) AS averageScore, " +
            "MAX(ta.start_time) AS lastAttemptDate " +
            "FROM users u " +
            "LEFT JOIN test_attempts ta ON u.id = ta.user_id AND ta.status = 'COMPLETED' " +
            "WHERE u.project_id = :projectId AND u.role = 'ROLE_TESTER' " +
            "GROUP BY u.id, u.username, u.first_name, u.last_name", nativeQuery = true)
    List<TesterProjectStatsProjection> findTesterStatsByProjectId(@Param("projectId") Long projectId);

    @Query("SELECT ta FROM TestAttempt ta " +
            "JOIN FETCH ta.user " +
            "JOIN FETCH ta.test " +
            "WHERE ta.test.id = :testId AND ta.user.id IN :userIds " +
            "ORDER BY ta.startTime DESC")
    Page<TestAttempt> findAttemptsByTestIdAndUserIds(@Param("testId") Long testId,
                                                     @Param("userIds") Set<Long> userIds,
                                                     Pageable pageable);

    @Query("SELECT ta FROM TestAttempt ta JOIN FETCH ta.test JOIN FETCH ta.user WHERE ta.user.id IN :userIds ORDER BY ta.startTime DESC")
    List<TestAttempt> findTopByUserIdsOrderByStartTimeDesc(@Param("userIds") Set<Long> userIds);

    @Query("SELECT a FROM TestAttempt a WHERE a.test.id = :testId AND a.user.id IN :userIds ORDER BY a.startTime DESC")
    List<TestAttempt> findByTestIdAndUserIds(@Param("testId") Long testId, @Param("userIds") Set<Long> userIds);

    boolean existsByUserIdAndStatus(Long userId, TestAttempt.AttemptStatus status);

    @Query(value = "SELECT new com.frist.assesspro.dto.test.TestHistoryDTO(" +
            "ta.id, t.id, t.title, ta.startTime, ta.endTime, ta.status, ta.totalScore, " +
            "COUNT(q.id)) " +
            "FROM TestAttempt ta " +
            "JOIN ta.test t " +
            "LEFT JOIN t.questions q " +
            "WHERE ta.user.id = :userId " +
            "AND (:status IS NULL " +
            "OR ta.status = :status " +
            "OR (:includeTimeout = true AND ta.status = :timeoutStatus)) " +
            "GROUP BY ta.id, t.id, t.title, ta.startTime, ta.endTime, ta.status, ta.totalScore " +
            "ORDER BY ta.startTime DESC",
            countQuery = "SELECT COUNT(ta) FROM TestAttempt ta WHERE ta.user.id = :userId " +
                    "AND (:status IS NULL " +
                    "OR ta.status = :status " +
                    "OR (:includeTimeout = true AND ta.status = :timeoutStatus))")
    Page<TestHistoryDTO> findTestHistoryDTOsByUserIdAndStatus(
            @Param("userId") Long userId,
            @Param("status") TestAttempt.AttemptStatus status,
            @Param("includeTimeout") boolean includeTimeout,
            @Param("timeoutStatus") TestAttempt.AttemptStatus timeoutStatus,
            Pageable pageable);

    @Query("SELECT new com.frist.assesspro.dto.test.TestHistoryDTO(" +
            "ta.id, t.id, t.title, ta.startTime, ta.endTime, ta.status, ta.totalScore, " +
            "COUNT(q.id)) " +
            "FROM TestAttempt ta " +
            "JOIN ta.test t " +
            "LEFT JOIN t.questions q " +
            "WHERE ta.user.id = :userId " +
            "GROUP BY ta.id, t.id, t.title, ta.startTime, ta.endTime, ta.status, ta.totalScore " +
            "ORDER BY ta.startTime DESC")
    Page<TestHistoryDTO> findTestHistoryDTOsByUserId(@Param("userId") Long userId, Pageable pageable);

    @Query("SELECT ta.id, ta.test.id FROM TestAttempt ta WHERE ta.id IN :ids")
    List<Object[]> findRawTestIdsByAttemptIds(@Param("ids") Set<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from TestAttempt a where a.id = :id")
    Optional<TestAttempt> findByIdForUpdate(@Param("id") Long id);

    /**
     * Агрегация по тестировщикам считается в БД: страница статистики не должна
     * выгружать все попытки теста в память.
     *
     * Процент считается от attempt.totalQuestions (зафиксировано на старте
     * попытки), а не от текущего числа вопросов теста — иначе удаление
     * вопроса «задним числом» меняло бы исторические проценты.
     * Как и в прежней реализации, нулевые проценты в среднее не входят.
     */
    @Query(value = "SELECT u.id AS \"userId\", u.username AS \"username\", " +
            "u.first_name AS \"firstName\", u.last_name AS \"lastName\", " +
            "COUNT(ta.id) AS \"totalAttempts\", " +
            "COUNT(CASE WHEN ta.status = 'COMPLETED' THEN 1 END) AS \"completedAttempts\", " +
            "COALESCE(AVG(CASE WHEN ta.status = 'COMPLETED' AND ta.total_questions > 0 " +
            "    THEN ta.total_score * 100.0 / ta.total_questions END), 0) AS \"averagePercentage\", " +
            "COALESCE(MAX(CASE WHEN ta.status = 'COMPLETED' AND ta.total_questions > 0 " +
            "    THEN ta.total_score * 100.0 / ta.total_questions END), 0) AS \"bestPercentage\", " +
            "COALESCE(MIN(CASE WHEN ta.status = 'COMPLETED' AND ta.total_questions > 0 " +
            "    THEN ta.total_score * 100.0 / ta.total_questions END), 0) AS \"worstPercentage\", " +
            "COALESCE(SUM(CASE WHEN ta.start_time IS NOT NULL AND ta.end_time IS NOT NULL " +
            "    THEN EXTRACT(EPOCH FROM (ta.end_time - ta.start_time)) / 60 ELSE 0 END), 0) " +
            "    AS \"totalDurationMinutes\", " +
            "MIN(ta.start_time) AS \"firstAttemptDate\", MAX(ta.start_time) AS \"lastAttemptDate\" " +
            "FROM users u JOIN test_attempts ta ON ta.user_id = u.id " +
            "WHERE ta.test_id = :testId " +
            "AND (:fromNull = true OR ta.start_time >= :from) " +
            "AND (:toNull = true OR ta.start_time <= :to) " +
            "GROUP BY u.id, u.username, u.first_name, u.last_name " +
            "ORDER BY u.username ASC",
            countQuery = "SELECT COUNT(DISTINCT ta.user_id) FROM test_attempts ta " +
                    "WHERE ta.test_id = :testId " +
                    "AND (:fromNull = true OR ta.start_time >= :from) " +
                    "AND (:toNull = true OR ta.start_time <= :to)",
            nativeQuery = true)
    Page<TesterAttemptAggregateRow> aggregateByTesterForTest(@Param("testId") Long testId,
                                                             @Param("fromNull") boolean fromNull,
                                                             @Param("from") LocalDateTime from,
                                                             @Param("toNull") boolean toNull,
                                                             @Param("to") LocalDateTime to,
                                                             Pageable pageable);

    /** Сводка по тесту для общего итога: попытки, уникальные тестировщики, средний и лучший результат. */
    @Query("SELECT COUNT(ta), COUNT(DISTINCT ta.user.id), " +
            "COALESCE(AVG(CASE WHEN ta.status = com.frist.assesspro.entity.TestAttempt.AttemptStatus.COMPLETED " +
            "THEN ta.totalScore ELSE NULL END), 0), " +
            "COALESCE(MAX(CASE WHEN ta.status = com.frist.assesspro.entity.TestAttempt.AttemptStatus.COMPLETED " +
            "THEN ta.totalScore ELSE NULL END), 0) " +
            "FROM TestAttempt ta WHERE ta.test.id = :testId")
    Object[] summaryByTest(@Param("testId") Long testId);

    /** Сводка по тесту в разрезе набора тестировщиков (для менеджера). */
    @Query("SELECT COUNT(ta), COUNT(DISTINCT ta.user.id), " +
            "COALESCE(AVG(CASE WHEN ta.status = com.frist.assesspro.entity.TestAttempt.AttemptStatus.COMPLETED " +
            "THEN ta.totalScore ELSE NULL END), 0), " +
            "COALESCE(MAX(CASE WHEN ta.status = com.frist.assesspro.entity.TestAttempt.AttemptStatus.COMPLETED " +
            "THEN ta.totalScore ELSE NULL END), 0) " +
            "FROM TestAttempt ta WHERE ta.test.id = :testId AND ta.user.id IN :userIds")
    Object[] summaryByTestAndUsers(@Param("testId") Long testId, @Param("userIds") Collection<Long> userIds);

    /** Последние попытки создателя с ограничением на стороне БД. */
    @Query("SELECT ta FROM TestAttempt ta " +
            "JOIN FETCH ta.user " +
            "JOIN FETCH ta.test " +
            "WHERE ta.test.createdBy.username = :creatorUsername " +
            "ORDER BY ta.startTime DESC")
    List<TestAttempt> findRecentAttemptsForCreatorPage(@Param("creatorUsername") String creatorUsername,
                                                       Pageable pageable);

    /**
     * Исходная сигнатура без ограничения сохранена для совместимости
     * с существующими тестами. В приложении используется
     * {@link #findRecentAttemptsForCreatorPage(String, Pageable)}.
     */
    @EntityGraph(attributePaths = {"user", "test", "test.questions"})
    @Query("SELECT ta FROM TestAttempt ta " +
            "WHERE ta.test.createdBy.username = :creatorUsername " +
            "ORDER BY ta.startTime DESC")
    List<TestAttempt> findRecentAttemptsForCreator(
            @Param("creatorUsername") String creatorUsername);

    @Query("SELECT DISTINCT ta.user FROM TestAttempt ta WHERE ta.test.id = :testId ORDER BY ta.user.username")
    List<User> findDistinctTestersByTestId(@Param("testId") Long testId);

    /** Попытки одного тестировщика по одному тесту (без загрузки попыток всего теста). */
    @EntityGraph(attributePaths = {"user", "test"})
    @Query("SELECT ta FROM TestAttempt ta " +
            "WHERE ta.test.id = :testId AND ta.user.id = :userId " +
            "ORDER BY ta.startTime DESC")
    List<TestAttempt> findByTestIdAndUserId(@Param("testId") Long testId,
                                            @Param("userId") Long userId);

    default Map<Long, Long> findTestIdsByAttemptIds(Set<Long> ids) {
        return findRawTestIdsByAttemptIds(ids).stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (Long) row[1]));
    }

}