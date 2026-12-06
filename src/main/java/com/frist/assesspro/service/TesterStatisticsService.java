package com.frist.assesspro.service;

import com.frist.assesspro.dto.statistics.*;
import com.frist.assesspro.entity.*;
import com.frist.assesspro.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class TesterStatisticsService {

    private final TestAttemptRepository testAttemptRepository;
    private final UserAnswerRepository userAnswerRepository;
    private final TestRepository testRepository;
    private final UserRepository userRepository;
    private final RetryCooldownExceptionRepository exceptionRepository;

    /**
     * 1. Получить список всех тестировщиков, проходивших тест
     */
    @Cacheable(value = "testerStatistics", key = "T(String).format('%d_%d_%d_%s', " +
            "#testId, #pageable.pageNumber, #pageable.pageSize, #pageable.sort.toString())")
    @Transactional(readOnly = true)
    public Page<TesterAttemptDTO> getTestersByTest(Long testId,
                                                   String creatorUsername,
                                                   Pageable pageable) {
        return getTestersByTest(testId, creatorUsername, null, pageable);
    }

    @Cacheable(value = "testerStatistics", key = "T(String).format('%d_%d_%d_%s_%s', " +
            "#testId, #pageable.pageNumber, #pageable.pageSize, #pageable.sort.toString(), #search ?: '')")
    @Transactional(readOnly = true)
    public Page<TesterAttemptDTO> getTestersByTest(Long testId,
                                                   String creatorUsername,
                                                   String search,
                                                   Pageable pageable) {
        validateTestExists(testId, creatorUsername);

        Page<TestAttempt> attemptsPage;
        if (search != null && !search.trim().isEmpty()) {
            attemptsPage = testAttemptRepository.searchByTestIdWithUser(testId, search.trim(), pageable);
        } else {
            attemptsPage = testAttemptRepository.findByTestIdWithUser(testId, pageable);
        }

        return attemptsPage.map(this::convertToTesterAttemptDTO);
    }

    /**
     * Конвертация TestAttempt в TesterAttemptDTO
     */
    public TesterAttemptDTO convertToTesterAttemptDTO(TestAttempt attempt) {
        TesterAttemptDTO dto = new TesterAttemptDTO();
        dto.setAttemptId(attempt.getId());
        dto.setTesterUsername(attempt.getUser().getUsername());
        dto.setTesterFullName(attempt.getUser().getFullName());
        dto.setStartTime(attempt.getStartTime());
        dto.setEndTime(attempt.getEndTime());
        dto.setScore(attempt.getTotalScore() != null ? attempt.getTotalScore() : 0);


        if (attempt.getTest() != null) {
            dto.setTestId(attempt.getTest().getId());
            dto.setTestTitle(attempt.getTest().getTitle());
        }

        Integer questionCount = attempt.getTotalQuestions();
        if (questionCount == null || questionCount == 0) {
            // fallback: получить количество вопросов из теста
            questionCount = attempt.getTest() != null && attempt.getTest().getQuestionCount() > 0
                    ? attempt.getTest().getQuestionCount()
                    : 0;
        }

        dto.setMaxScore(questionCount);
        if (questionCount > 0) {
            dto.setPercentage((double) dto.getScore() / questionCount * 100);
        } else {
            dto.setPercentage(0.0);
        }

        dto.setDurationMinutes(calculateDurationMinutes(dto.getStartTime(), dto.getEndTime()));

        return dto;
    }

    /**
     * Вычисление длительности в минутах
     */
    private Long calculateDurationMinutes(java.time.LocalDateTime start, java.time.LocalDateTime end) {
        if (start == null || end == null) {
            return 0L;
        }
        try {
            return Duration.between(start, end).toMinutes();
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 2. Получить детальные ответы конкретного тестировщика
     */
    @Transactional(readOnly = true)
    public TesterDetailedAnswersDTO getTesterDetailedAnswers(Long attemptId,String creatorUsername) {
        TestAttempt attempt = testAttemptRepository.findById(attemptId)
                .orElseThrow(() -> new RuntimeException("Попытка не найдена"));

        validateTestExists(attempt.getTest().getId(),creatorUsername);

        return buildTesterDetailedAnswersDTO(attempt);
    }

    /**
     * 4. Получить последние попытки по тестам создателя
     */
    @Transactional(readOnly = true)
    public List<TesterAttemptDTO> getRecentTestAttemptsForCreator(String creatorUsername, int limit) {
        int safeLimit = Math.max(1, limit);
        // Ограничение вынесено в SQL: раньше выгружалась вся история создателя,
        // а лишние строки отбрасывались уже в памяти.
        List<TestAttempt> attempts = testAttemptRepository.findRecentAttemptsForCreatorPage(
                creatorUsername, PageRequest.of(0, safeLimit));

        return attempts.stream()
                .map(this::convertToTesterAttemptDTO)
                .collect(Collectors.toList());
    }

    /**
     * 5. Получить общую статистику по тесту
     */
    @Transactional(readOnly = true)
    public TestSummaryDTO getTestSummary(Long testId, String creatorUsername) {
        validateTestExists(testId, creatorUsername);
        Test test = testRepository.findById(testId)
                .orElseThrow(() -> new RuntimeException("Тест не найден"));

        // Раньше здесь поднимались все попытки теста. Теперь база отдаёт
        // четыре готовые величины одним запросом.
        Object[] row = singleRow(testAttemptRepository.summaryByTest(testId));
        long totalAttempts = toLong(row[0]);
        long uniqueTesters = toLong(row[1]);
        double averageScore = toDouble(row[2]);
        double bestScore = toDouble(row[3]);

        int maxPossibleScore = test.getQuestionCount();
        double averagePercentage = maxPossibleScore > 0 ? (averageScore / maxPossibleScore) * 100 : 0;
        double bestPercentage = maxPossibleScore > 0 ? (bestScore / maxPossibleScore) * 100 : 0;

        TestSummaryDTO summary = new TestSummaryDTO();
        summary.setTotalQuestions(maxPossibleScore);
        summary.setTotalScore((int) averageScore);
        summary.setCorrectAnswers((int) averageScore);
        summary.setPercentage(averagePercentage);

        summary.setTotalAttempts(totalAttempts);
        summary.setUniqueTesters(uniqueTesters);
        summary.setAverageScore(averagePercentage);
        summary.setBestScore(bestPercentage);

        return summary;
    }

    private Object[] singleRow(Object[] row) {
        // Запрос возвращает одну строку с несколькими колонками, поэтому
        // репозиторий отдаёт Object[] из одного элемента — сам кортеж.
        if (row != null && row.length == 1 && row[0] instanceof Object[] inner) {
            return inner;
        }
        return row != null ? row : new Object[]{0L, 0L, 0.0, 0.0};
    }

    private long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private double toDouble(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0.0;
    }

    /**
     * 6. Агрегированная статистика по тестировщикам (группировка всех попыток одного тестировщика)
     */
    @Transactional(readOnly = true)
    public Page<TesterAggregatedStatsDTO> getAggregatedTestersByTest(
            Long testId,
            String creatorUsername,
            Pageable pageable,
            LocalDateTime dateFrom,
            LocalDateTime dateTo) {

        validateTestExists(testId, creatorUsername);

        // Агрегация считается в БД: раньше сюда поднимались ВСЕ попытки теста,
        // группировались в памяти и резались subList — на глубокой странице это
        // давало IndexOutOfBoundsException, а на большом тесте — OOM.
        Page<TesterAttemptAggregateRow> page = testAttemptRepository.aggregateByTesterForTest(
                testId, dateFrom == null, dateFrom, dateTo == null, dateTo, pageable);

        return page.map(row -> new TesterAggregatedStatsDTO(
                row.username(),
                row.userId(),
                row.totalAttempts() != null ? row.totalAttempts() : 0L,
                row.completedAttempts() != null ? row.completedAttempts() : 0L,
                row.averagePercentage() != null ? row.averagePercentage() : 0.0,
                row.bestPercentage() != null ? row.bestPercentage() : 0.0,
                row.worstPercentage() != null ? row.worstPercentage() : 0.0,
                row.totalDurationMinutes() != null ? row.totalDurationMinutes().longValue() : 0L,
                row.firstAttemptDate(),
                row.lastAttemptDate(),
                List.of(),
                List.of()
        ));
    }

    /**
     * 7. Получение детальной статистики конкретного тестировщика по всем его попыткам теста
     */
    @Transactional(readOnly = true)
    public TesterAggregatedStatsDTO getTesterAggregatedStats(
            Long testId,
            String testerUsername,
            String creatorUsername) {

        validateTestExists(testId, creatorUsername);

        User tester = userRepository.findByUsername(testerUsername)
                .orElseThrow(() -> new RuntimeException("Тестировщик не найден"));

        // Раньше здесь выгружались все попытки теста и фильтровались в памяти.
        List<TestAttempt> testerAttempts = testAttemptRepository
                .findByTestIdAndUserId(testId, tester.getId());

        return buildTesterAggregatedStats(tester, testerAttempts);
    }

    /**
     * Резервное определение числа вопросов для старых попыток, у которых
     * totalQuestions не был зафиксирован. Коллекция вопросов ленивая, поэтому
     * этот путь используется только как fallback.
     */
    private int questionCountOf(TestAttempt attempt) {
        Test test = attempt.getTest();
        if (test == null) {
            return 0;
        }
        if (test.getQuestionCount() > 0) {
            return test.getQuestionCount();
        }
        return test.getQuestions() != null ? test.getQuestions().size() : 0;
    }

    /**
     * 8. Построение агрегированной статистики тестировщика
     */
    private TesterAggregatedStatsDTO buildTesterAggregatedStats(User tester, List<TestAttempt> attempts) {
        if (attempts.isEmpty()) {
            return new TesterAggregatedStatsDTO(
                    tester.getUsername(),
                    tester.getId(),
                    0L, 0L, 0.0, 0.0, 0.0, 0L,
                    null, null, List.of(), List.of()
            );
        }

        long totalAttempts = attempts.size();
        long completedAttempts = attempts.stream()
                .filter(a -> a.getStatus() == TestAttempt.AttemptStatus.COMPLETED)
                .count();

        List<Double> percentages = attempts.stream()
                .filter(a -> a.getStatus() == TestAttempt.AttemptStatus.COMPLETED)
                .map(attempt -> {
                    // totalQuestions зафиксирован на старте попытки, поэтому не
                    // требует разворачивания ленивой коллекции вопросов теста.
                    int totalQuestions = attempt.getTotalQuestions() != null
                            ? attempt.getTotalQuestions() : 0;
                    if (totalQuestions <= 0) {
                        totalQuestions = questionCountOf(attempt);
                    }
                    if (totalQuestions > 0) {
                        return (double) (attempt.getTotalScore() != null ? attempt.getTotalScore() : 0)
                                / totalQuestions * 100;
                    }
                    return 0.0;
                })
                .filter(p -> p > 0)
                .collect(Collectors.toList());

        Double averagePercentage = percentages.stream()
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0);

        Double bestPercentage = percentages.stream()
                .mapToDouble(Double::doubleValue)
                .max()
                .orElse(0.0);

        Double worstPercentage = percentages.stream()
                .mapToDouble(Double::doubleValue)
                .min()
                .orElse(0.0);

        Long totalDurationMinutes = attempts.stream()
                .filter(a -> a.getStartTime() != null && a.getEndTime() != null)
                .mapToLong(a -> Duration.between(a.getStartTime(), a.getEndTime()).toMinutes())
                .sum();

        LocalDateTime firstAttemptDate = attempts.stream()
                .map(TestAttempt::getStartTime)
                .filter(Objects::nonNull)
                .min(LocalDateTime::compareTo)
                .orElse(null);

        LocalDateTime lastAttemptDate = attempts.stream()
                .map(TestAttempt::getStartTime)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);

        List<Long> attemptIds = attempts.stream()
                .map(TestAttempt::getId)
                .collect(Collectors.toList());

        List<TesterAttemptDTO> recentAttempts = attempts.stream()
                .sorted((a1, a2) -> a2.getStartTime().compareTo(a1.getStartTime()))
                .limit(3)
                .map(this::convertToTesterAttemptDTO)
                .collect(Collectors.toList());

        return new TesterAggregatedStatsDTO(
                tester.getUsername(),
                tester.getId(),
                totalAttempts,
                completedAttempts,
                averagePercentage,
                bestPercentage,
                worstPercentage,
                totalDurationMinutes,
                firstAttemptDate,
                lastAttemptDate,
                attemptIds,
                recentAttempts
        );
    }

    /**
     * 9. Получение списка уникальных тестировщиков по тесту
     */
    @Transactional(readOnly = true)
    public List<User> getDistinctTestersByTest(Long testId, String creatorUsername) {
        validateTestExists(testId, creatorUsername);

        // DISTINCT выполняется в БД — попытки теста больше не выгружаются.
        return testAttemptRepository.findDistinctTestersByTestId(testId);
    }

    /**
     * Получить все попытки тестировщика
     */
    @Transactional(readOnly = true)
    public List<TesterAttemptDTO> getAllAttemptsByTester(String testerUsername) {
        User tester = userRepository.findByUsername(testerUsername)
                .orElseThrow(() -> new RuntimeException("Тестировщик не найден"));

        List<TestAttempt> attempts = testAttemptRepository.findByUserId(tester.getId());

        return attempts.stream()
                .map(this::convertToTesterAttemptDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Page<TesterStatisticsDTO> getTestersStatistics(Long testId,
                                                          String creatorUsername,
                                                          String search,
                                                          Pageable pageable) {
        validateTestExists(testId, creatorUsername);

        Page<TestAttempt> attemptsPage;
        if (search != null && !search.trim().isEmpty()) {
            attemptsPage = testAttemptRepository.searchByTestIdWithUser(testId, search.trim(), pageable);
        } else {
            attemptsPage = testAttemptRepository.findByTestIdWithUser(testId, pageable);
        }

        if (attemptsPage.isEmpty()) {
            return Page.empty(pageable);
        }

        Set<Long> userIdsWithExceptions = exceptionRepository.findUserIdsWithExceptions(testId);

        List<TesterStatisticsDTO> dtos = attemptsPage.getContent().stream()
                .map(attempt -> convertToTesterStatisticsDTO(attempt, userIdsWithExceptions))
                .collect(Collectors.toList());

        return new PageImpl<>(dtos, pageable, attemptsPage.getTotalElements());
    }

    public TesterStatisticsDTO convertToTesterStatisticsDTO(TestAttempt attempt, Set<Long> userIdsWithExceptions) {
        TesterStatisticsDTO dto = new TesterStatisticsDTO();

        dto.setAttemptId(attempt.getId());
        dto.setTestId(attempt.getTest().getId());
        dto.setTestTitle(attempt.getTest().getTitle());
        dto.setStartTime(attempt.getStartTime());
        dto.setEndTime(attempt.getEndTime());
        dto.setScore(attempt.getTotalScore() != null ? attempt.getTotalScore() : 0);

        User user = attempt.getUser();
        dto.setTesterUsername(user.getUsername());
        dto.setTesterFullName(user.getFullName());
        dto.setProfileComplete(user.isProfileComplete());

        int maxScore = attempt.getTest().getQuestions() != null ?
                attempt.getTest().getQuestions().size() : 0;
        dto.setMaxScore(maxScore);

        if (maxScore > 0) {
            dto.setPercentage((double) dto.getScore() / maxScore * 100);
        } else {
            dto.setPercentage(0.0);
        }

        if (attempt.getStartTime() != null && attempt.getEndTime() != null) {
            dto.setDurationMinutes(Duration.between(attempt.getStartTime(), attempt.getEndTime()).toMinutes());
        } else {
            dto.setDurationMinutes(0L);
        }

        dto.setCooldownStatus(determineCooldownStatus(attempt, userIdsWithExceptions));

        return dto;
    }

    private String determineCooldownStatus(TestAttempt attempt, Set<Long> userIdsWithExceptions) {
        Long userId = attempt.getUser().getId();

        if (userIdsWithExceptions.contains(userId)) {
            return "Исключение";
        }

        Test test = attempt.getTest();
        if (test.hasRetryCooldown()) {
            long completedAttempts = testAttemptRepository.countByTestIdAndUserIdAndStatus(
                    test.getId(),
                    userId,
                    TestAttempt.AttemptStatus.COMPLETED
            );

            if (completedAttempts > 0) {
                return "Ограничение";
            }
        }

        return "Доступен";
    }




    private TesterDetailedAnswersDTO buildTesterDetailedAnswersDTO(TestAttempt attempt) {
        TesterDetailedAnswersDTO dto = new TesterDetailedAnswersDTO();
        dto.setAttemptId(attempt.getId());
        dto.setTesterUsername(attempt.getUser().getUsername());
        dto.setStartTime(attempt.getStartTime());
        dto.setEndTime(attempt.getEndTime());

        List<UserAnswer> userAnswers = userAnswerRepository.findByAttemptIdWithDetails(attempt.getId());

        List<QuestionAnswerDetailDTO> answerDetails = userAnswers.stream()
                .map(this::convertToQuestionAnswerDetailDTO)
                .collect(Collectors.toList());

        dto.setQuestionAnswers(answerDetails);
        dto.setSummary(calculateSummary(attempt, answerDetails));

        return dto;
    }

    private QuestionAnswerDetailDTO convertToQuestionAnswerDetailDTO(UserAnswer userAnswer) {
        QuestionAnswerDetailDTO dto = new QuestionAnswerDetailDTO();
        dto.setQuestionId(userAnswer.getQuestion().getId());
        dto.setQuestionText(userAnswer.getQuestion().getText());
        dto.setQuestionOrder(userAnswer.getQuestion().getOrderIndex());

        if (userAnswer.getChosenAnswerOption() != null) {
            AnswerDetailDTO chosenAnswer = new AnswerDetailDTO();
            chosenAnswer.setAnswerId(userAnswer.getChosenAnswerOption().getId());
            chosenAnswer.setAnswerText(userAnswer.getChosenAnswerOption().getText());
            chosenAnswer.setIsCorrect(userAnswer.getChosenAnswerOption().getIsCorrect());
            dto.setChosenAnswer(chosenAnswer);
        }

        AnswerOption correctAnswer = findCorrectAnswer(userAnswer.getQuestion());
        if (correctAnswer != null) {
            AnswerDetailDTO correctAnswerDTO = new AnswerDetailDTO();
            correctAnswerDTO.setAnswerId(correctAnswer.getId());
            correctAnswerDTO.setAnswerText(correctAnswer.getText());
            correctAnswerDTO.setIsCorrect(true);
            dto.setCorrectAnswer(correctAnswerDTO);
        }

        dto.setIsCorrect(Boolean.TRUE.equals(userAnswer.getIsCorrect()));
        dto.setPointsEarned(userAnswer.getPointsEarned() != null ? userAnswer.getPointsEarned() : 0);

        return dto;
    }

    private AnswerOption findCorrectAnswer(Question question) {
        if (question.getAnswerOptions() == null || question.getAnswerOptions().isEmpty()) {
            return null;
        }

        return question.getAnswerOptions().stream()
                .filter(AnswerOption::getIsCorrect)
                .findFirst()
                .orElse(null);
    }

    private TestSummaryDTO calculateSummary(TestAttempt attempt, List<QuestionAnswerDetailDTO> answers) {
        TestSummaryDTO summary = new TestSummaryDTO();

        int totalQuestions = attempt.getTest().getQuestions() != null ?
                attempt.getTest().getQuestions().size() : 0;

        int answeredQuestions = (int) answers.stream()
                .filter(a -> a.getChosenAnswer() != null)
                .count();

        int correctAnswers = (int) answers.stream()
                .filter(QuestionAnswerDetailDTO::getIsCorrect)
                .count();

        summary.setTotalQuestions(totalQuestions);
        summary.setAnsweredQuestions(answeredQuestions);
        summary.setCorrectAnswers(correctAnswers);
        summary.setTotalScore(attempt.getTotalScore() != null ? attempt.getTotalScore() : 0);

        if (totalQuestions > 0) {
            summary.setPercentage((double) correctAnswers / totalQuestions * 100);
        } else {
            summary.setPercentage(0.0);
        }

        return summary;
    }

    private void validateTestExists(Long testId, String creatorUsername) {
        if (!testRepository.existsById(testId)) {
            throw new RuntimeException("Тест не найден");
        }
    }

    /**
     * Подсчет уникальных тестировщиков
     */
    @Transactional(readOnly = true)
    public long getTotalTesters() {
        return userRepository.countAllTesters();
    }

    @Transactional(readOnly = true)
    public TestSummaryDTO getFilteredTestSummary(Long testId, Set<Long> userIds) {
        Test test = testRepository.findById(testId).orElseThrow();

        if (userIds == null || userIds.isEmpty()) {
            TestSummaryDTO empty = new TestSummaryDTO();
            empty.setTotalQuestions(test.getQuestionCount());
            empty.setTotalScore(0);
            empty.setCorrectAnswers(0);
            empty.setPercentage(0.0);
            return empty;
        }

        // Фильтрация по тестировщикам менеджера выполняется в БД.
        Object[] row = singleRow(testAttemptRepository.summaryByTestAndUsers(testId, userIds));
        double averageScore = toDouble(row[2]);
        int maxPossibleScore = test.getQuestionCount();
        double percentage = maxPossibleScore > 0 ? (averageScore / maxPossibleScore) * 100 : 0;

        TestSummaryDTO summary = new TestSummaryDTO();
        summary.setTotalQuestions(maxPossibleScore);
        summary.setTotalScore((int) averageScore);
        summary.setCorrectAnswers((int) averageScore);
        summary.setPercentage(percentage);
        return summary;
    }
}