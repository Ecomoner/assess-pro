package com.frist.assesspro.service;


import com.frist.assesspro.controllers.export.TestNotAvailableException;
import com.frist.assesspro.dto.UserStatisticsDTO;
import com.frist.assesspro.dto.category.CategoryDTO;
import com.frist.assesspro.dto.test.*;
import com.frist.assesspro.dto.statistics.TestAttemptFinalizedEvent;
import com.frist.assesspro.dto.statistics.TestAttemptStartedEvent;
import com.frist.assesspro.entity.*;
import com.frist.assesspro.repository.*;
import com.frist.assesspro.util.PaginationUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class TestPassingService {

    private final TestRepository testRepository;
    private final TestAttemptRepository testAttemptRepository;
    private final UserAnswerRepository userAnswerRepository;
    private final UserRepository userRepository;
    private final QuestionRepository questionRepository;
    private final AnswerOptionRepository answerOptionRepository;
    private final CategoryService categoryService;
    private final ProfileService profileService;
    private final CooldownService cooldownService;
    private final NotificationService notificationService;
    private final ManagerService managerService;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;


    /**
     * Получение ВСЕХ доступных тестов С ПАГИНАЦИЕЙ (для каталога)
     * Кэширование с учетом страницы и размера
     */
    @Cacheable(value = "publishedTests",
            key = "'all-tests-page-' + #page + '-' + #size",
            unless = "#result == null or #result.isEmpty()")
    @Transactional(readOnly = true)
    public Page<TestInfoDTO> getAllAvailableTestsDTOPaginated(int page, int size) {
        page = PaginationUtils.normalizePage(page);
        size = PaginationUtils.normalizeSize(size);
        log.info("Запрос всех доступных тестов (страница: {}, размер: {})", page, size);
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        return testRepository.findPublishedTestInfoDTOsWithDates(LocalDateTime.now(),pageable);
    }
    /**
     *  Получение тестов ПО КАТЕГОРИИ С ПАГИНАЦИЕЙ
     * Кэширование по ID категории + страница + размер
     */
    @Cacheable(value = "publishedTests",
            key = "'category-tests-page-' + #categoryId + '-' + #page + '-' + #size",
            unless = "#result == null or #result.isEmpty()")
    @Transactional(readOnly = true)
    public Page<TestInfoDTO> getAvailableTestsByCategoryDTOPaginated(Long categoryId, int page, int size) {
        page = PaginationUtils.normalizePage(page);
        size = PaginationUtils.normalizeSize(size);
        log.info("Запрос тестов категории ID: {} (страница: {}, размер: {})", categoryId, page, size);

        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());

        if (categoryId == null) {
            return testRepository.findPublishedTestInfoDTOsWithDates(LocalDateTime.now(),pageable);
        }

        return testRepository.findPublishedTestInfoDTOsByCategoryIdWithDates(categoryId,LocalDateTime.now(), pageable);
    }
    /**
     * Получение теста для прохождения как DTO
     */
    @Transactional
    public Optional<TestTakingDTO> getTestForTaking(Long testId, String username) {

        if (!profileService.isProfileComplete(username)) {
            throw new RuntimeException("Для прохождения тестов необходимо заполнить профиль (ФИО)");
        }

        // Загружаем тест без вопросов, чтобы узнать, retake ли он
        Test testCheck = testRepository.findById(testId).orElse(null);
        if (testCheck == null) {
            return Optional.empty();
        }
        boolean isRetake = Boolean.TRUE.equals(testCheck.getRetake());

        if (!isRetake) {
            LocalDateTime now = LocalDateTime.now(clock);
            if (testCheck.getAvailableFrom() != null && testCheck.getAvailableFrom().isAfter(now)) {
                throw new TestNotAvailableException("Тест станет доступен " + formatDateTime(testCheck.getAvailableFrom()));
            }
            if (testCheck.getAvailableTo() != null && testCheck.getAvailableTo().isBefore(now)) {
                throw new TestNotAvailableException("Тест был доступен до " + formatDateTime(testCheck.getAvailableTo()));
            }
        }

        // Загружаем тест с вопросами в зависимости от типа
        Test test;
        if (isRetake) {
            test = testRepository.findByIdWithQuestions(testId).orElse(null);
        } else {
            test = testRepository.findByIdAndIsPublishedTrueWithQuestions(testId).orElse(null);
        }
        if (test == null) {
            return Optional.empty();
        }

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден"));

        // Не создаём активную попытку для теста без вопросов: иначе пустая
        // попытка навсегда блокирует повторный старт и отображается активной.
        List<Question> allQuestions = test.getQuestions();
        if (allQuestions == null || allQuestions.isEmpty()) {
            throw new IllegalStateException("В тесте нет вопросов");
        }

        // Сериализуем старты по пользователю: пока держим lock user-row,
        // второй запрос не сможет увидеть отсутствие attempt и создать дубль.
        User lockedUser = userRepository.findByUsernameForAttemptStart(username)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден"));

        Optional<TestAttempt> existingAttempt = testAttemptRepository
                .findByTestIdAndUserIdAndStatus(testId, lockedUser.getId(), TestAttempt.AttemptStatus.IN_PROGRESS);

        TestAttempt attempt;
        Long attemptId;

        if (existingAttempt.isPresent()) {
            attempt = testAttemptRepository.findByIdForUpdate(existingAttempt.get().getId())
                    .orElseThrow(() -> new RuntimeException("Попытка не найдена"));
            if (isAttemptExpired(attempt)) {
                finalizeAttempt(attempt);
                TestTakingDTO expired = new TestTakingDTO();
                expired.setAttemptId(attempt.getId());
                expired.setTestId(test.getId());
                expired.setTestTitle(test.getTitle());
                expired.setTimeLimitMinutes(test.getTimeLimitMinutes());
                expired.setTotalQuestions(attempt.getTotalQuestions());
                expired.setAnsweredQuestions((int) userAnswerRepository.countByAttemptId(attempt.getId()));
                expired.setRemainingQuestions(0);
                return Optional.of(expired);
            }
            attemptId = attempt.getId();
            log.info("Продолжение попытки ID: {}", attemptId);
        } else {
            // Cooldown блокирует только создание новой попытки, не возобновление.
            if (!isRetake && !cooldownService.canUserTakeTest(test, lockedUser)) {
                LocalDateTime nextAvailable = cooldownService.getNextAvailableTime(test, lockedUser);
                String message = String.format(
                        "Вы уже проходили этот тест. Следующая попытка доступна %s",
                        formatDateTime(nextAvailable)
                );
                throw new RuntimeException(message);
            }

            attempt = new TestAttempt();
            attempt.setTest(test);
            attempt.setUser(lockedUser);
            attempt.setStartTime(LocalDateTime.now(clock));
            attempt.setStatus(TestAttempt.AttemptStatus.IN_PROGRESS);
            attempt.setTotalScore(0);
            attempt.setTotalQuestions(allQuestions.size());

            TestAttempt savedAttempt = testAttemptRepository.save(attempt);
            attemptId = savedAttempt.getId();
            attempt = savedAttempt;
            eventPublisher.publishEvent(new TestAttemptStartedEvent(savedAttempt.getId()));
            log.info("Создана новая попытка теста ID: {}", testId);
        }

        Set<Long> answeredQuestionIds = userAnswerRepository.findByAttemptId(attemptId).stream()
                .map(userAnswer -> userAnswer.getQuestion().getId())
                .collect(Collectors.toSet());

        log.info("Вопросов всего: {}, отвечено: {}", allQuestions.size(), answeredQuestionIds.size());

        List<Question> unansweredQuestions = allQuestions.stream()
                .filter(q -> !answeredQuestionIds.contains(q.getId()))
                .collect(Collectors.toList());

        if (unansweredQuestions.isEmpty()) {
            log.info("Все вопросы уже отвечены, тест следует завершить через кнопку");
            return Optional.empty();
        }

        List<Question> shuffledUnanswered = new ArrayList<>(unansweredQuestions);
        Collections.shuffle(shuffledUnanswered);

        List<QuestionForTakingDTO> questionDTOs = shuffledUnanswered.stream()
                .map(this::convertToQuestionForTakingDTO)
                .collect(Collectors.toList());

        questionDTOs = questionDTOs.stream()
                .peek(question -> {
                    if (question.getAnswerOptions() == null) {
                        question.setAnswerOptions(new ArrayList<>());
                    }
                })
                .collect(Collectors.toList());

        TestTakingDTO dto = new TestTakingDTO();
        dto.setAttemptId(attemptId);
        dto.setTestId(test.getId());
        dto.setTestTitle(test.getTitle());
        dto.setTimeLimitMinutes(test.getTimeLimitMinutes());
        dto.setQuestions(questionDTOs);
        dto.setTotalQuestions(allQuestions.size());
        dto.setCurrentQuestionIndex(0);
        dto.setAnsweredQuestions(answeredQuestionIds.size());
        dto.setRemainingQuestions(unansweredQuestions.size());

        return Optional.of(dto);
    }

    @Transactional
    public Optional<TestTakingDTO> getTestForTakingByAttemptId(Long attemptId, String username) {
        TestAttempt attempt = testAttemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new RuntimeException("Попытка не найдена"));
        assertAttemptOwner(attempt, username);

        if (attempt.getStatus() != TestAttempt.AttemptStatus.IN_PROGRESS) {
            return Optional.empty();
        }
        if (isAttemptExpired(attempt)) {
            finalizeAttempt(attempt);
            return Optional.empty();
        }

        Test test = testRepository.findByIdWithQuestions(attempt.getTest().getId())
                .orElseThrow(() -> new RuntimeException("Тест не найден"));
        List<Question> allQuestions = test.getQuestions();
        Set<Long> answeredQuestionIds = userAnswerRepository.findByAttemptId(attemptId).stream()
                .map(answer -> answer.getQuestion().getId())
                .collect(Collectors.toSet());

        List<QuestionForTakingDTO> remainingQuestions = allQuestions.stream()
                .filter(question -> !answeredQuestionIds.contains(question.getId()))
                .map(this::convertToQuestionForTakingDTO)
                .collect(Collectors.toCollection(ArrayList::new));
        Collections.shuffle(remainingQuestions);

        if (remainingQuestions.isEmpty()) {
            return Optional.empty();
        }

        TestTakingDTO dto = new TestTakingDTO();
        dto.setAttemptId(attempt.getId());
        dto.setTestId(test.getId());
        dto.setTestTitle(test.getTitle());
        dto.setTimeLimitMinutes(test.getTimeLimitMinutes());
        dto.setQuestions(remainingQuestions);
        dto.setTotalQuestions(attempt.getTotalQuestions());
        dto.setAnsweredQuestions(answeredQuestionIds.size());
        dto.setRemainingQuestions(remainingQuestions.size());
        return Optional.of(dto);
    }

    private String formatDateTime(LocalDateTime dateTime) {
        java.time.format.DateTimeFormatter formatter =
                java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
        return dateTime.format(formatter);
    }

    private QuestionForTakingDTO convertToQuestionForTakingDTO(Question question) {
        QuestionForTakingDTO dto = new QuestionForTakingDTO();
        dto.setId(question.getId());
        dto.setText(question.getText());
        dto.setOrderIndex(question.getOrderIndex());

        if (question.getAnswerOptions() != null && !question.getAnswerOptions().isEmpty()) {
            List<QuestionForTakingDTO.AnswerOptionForTakingDTO> answerDTOs = question.getAnswerOptions().stream()
                    .map(this::convertToAnswerOptionForTakingDTO)
                    .collect(Collectors.toList());
            dto.setAnswerOptions(answerDTOs);
        }

        return dto;
    }

    private QuestionForTakingDTO.AnswerOptionForTakingDTO convertToAnswerOptionForTakingDTO(AnswerOption answer) {
        QuestionForTakingDTO.AnswerOptionForTakingDTO dto = new QuestionForTakingDTO.AnswerOptionForTakingDTO();
        dto.setId(answer.getId());
        dto.setText(answer.getText());
        return dto;
    }

    /**
     * Сохранение ответа
     */
    @Transactional
    public void saveAnswer(TestPassingDTO testPassingDTO, String username) {
        TestAttempt attempt = testAttemptRepository.findByIdForUpdate(testPassingDTO.getAttemptId())
                .orElseThrow(() -> new RuntimeException("Попытка не найдена!"));

        if (!attempt.getUser().getUsername().equals(username)) {
            throw new RuntimeException("Нет прав доступа к этой попытке!");
        }

        if (attempt.getStatus() != TestAttempt.AttemptStatus.IN_PROGRESS) {
            log.info("Попытка ID: {} уже завершена, пропускаем сохранение ответа", attempt.getId());
            return;
        }

        if (isAttemptExpired(attempt)) {
            finalizeAttempt(attempt);
            return;
        }

        Question question = questionRepository.findById(testPassingDTO.getQuestionId())
                .orElseThrow(() -> new RuntimeException("Вопрос не найден"));

        if (!question.getTest().getId().equals(attempt.getTest().getId())) {
            throw new RuntimeException("Вопрос не принадлежит этому тесту");
        }

        AnswerOption chosenAnswer;
        Boolean isCorrect = false;
        Integer points = 0;

        if (testPassingDTO.getAnswerOptionId() != null) {
            chosenAnswer = answerOptionRepository
                    .findByIdAndQuestionId(
                            testPassingDTO.getAnswerOptionId(),
                            question.getId()
                    )
                    .orElseThrow(() -> new IllegalArgumentException("Вариант ответа не принадлежит этому вопросу"));
            isCorrect = chosenAnswer.getIsCorrect();
            points = isCorrect ? 1 : 0;
        }

        try {
            userAnswerRepository.upsertAnswer(
                    attempt.getId(),
                    question.getId(),
                    testPassingDTO.getAnswerOptionId(),
                    isCorrect,
                    points
            );
            log.debug("Ответ сохранен через UPSERT для attemptId: {}, questionId: {}",
                    attempt.getId(), question.getId());
        } catch (Exception e) {
            log.error("Ошибка при UPSERT ответа", e);
            throw new RuntimeException("Не удалось сохранить ответ", e);
        }

        long answeredCount = userAnswerRepository.countByAttemptId(attempt.getId());
        long totalQuestions = attempt.getTest().getQuestions().size();

        if (answeredCount >= totalQuestions) {
            finishTestAndGetResults(attempt.getId(), username);
            log.info("Тест автоматически завершен после ответа на последний вопрос");
        }



    }
    /**
     * Получение ВСЕХ доступных тестов (без пагинации, для дашборда)
     * С кэшированием - ключ 'all-tests-list'
     */
    @Cacheable(value = "publishedTests",
            key = "'all-tests-list'",
            unless = "#result == null or #result.isEmpty()")
    @Transactional(readOnly = true)
    public List<TestInfoDTO> getAllAvailableTestsDTO() {
        log.info("Запрос всех доступных тестов (список)");
        return testRepository.findAllPublishedTestInfoDTOsWithDates(LocalDateTime.now());
    }
    /**
     * Получение тестов ПО КАТЕГОРИИ (без пагинации)
     * Кэширование по ID категории
     */
    @Cacheable(value = "publishedTests",
            key = "'category-tests-list-' + #categoryId",
            unless = "#result == null or #result.isEmpty()")
    @Transactional(readOnly = true)
    public List<TestInfoDTO> getAvailableTestsByCategoryDTO(Long categoryId) {
        log.info("Запрос тестов категории ID: {} (список)", categoryId);

        if (categoryId == null) {
            return getAllAvailableTestsDTO();
        }

        return testRepository.findPublishedTestInfoDTOsByCategoryIdWithDates(categoryId,LocalDateTime.now());
    }
    /**
     * Завершение теста и получение результатов как DTO
     */
    @Transactional
    public TestResultsDTO finishTestAndGetResults(Long attemptId, String username) {
        TestAttempt attempt = testAttemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new RuntimeException("Попытка не найдена"));
        assertAttemptOwner(attempt, username);
        finalizeAttempt(attempt);
        return getTestResults(attemptId, username);
    }

    private void finalizeAttempt(TestAttempt attempt) {
        if (attempt.getStatus() == TestAttempt.AttemptStatus.COMPLETED
                || attempt.getStatus() == TestAttempt.AttemptStatus.TIMEOUT
                || attempt.getStatus() == TestAttempt.AttemptStatus.CANCELLED) {
            return;
        }

        if (attempt.getStatus() != TestAttempt.AttemptStatus.IN_PROGRESS) {
            throw new IllegalStateException("Нельзя завершить попытку со статусом " + attempt.getStatus());
        }

        int score = Optional.ofNullable(
                userAnswerRepository.sumPointsEarnedByAttemptId(attempt.getId())
        ).orElse(0);
        attempt.setTotalScore(Math.max(score, 0));

        boolean timedOut = isAttemptExpired(attempt);
        attempt.setStatus(timedOut
                ? TestAttempt.AttemptStatus.TIMEOUT
                : TestAttempt.AttemptStatus.COMPLETED);
        attempt.setEndTime(LocalDateTime.now(clock));
        testAttemptRepository.save(attempt);

        // Оба побочных эффекта привязаны к успешному commit и к единственному
        // переходу из IN_PROGRESS под row lock.
        eventPublisher.publishEvent(new TestAttemptFinalizedEvent(attempt.getId(), attempt.getStatus()));
        if (!timedOut) {
            notifyManagersAttemptCompleted(attempt);
        }

        log.info("Завершена попытка ID {} со статусом {} и баллом {}",
                attempt.getId(), attempt.getStatus(), attempt.getTotalScore());
    }

    private void notifyManagersAttemptCompleted(TestAttempt attempt) {
        List<User> managers = managerService.getManagersForTester(attempt.getUser().getId());
        if (managers.isEmpty()) return;

        int totalQuestions = attempt.getTotalQuestions() != null
                ? attempt.getTotalQuestions()
                : attempt.getTest().getQuestions().size();
        double percentage = totalQuestions > 0
                ? (double) attempt.getTotalScore() / totalQuestions * 100
                : 0;
        String fullName = attempt.getUser().getFullName();
        String message = String.format("Тестировщик %s завершил тест «%s» с результатом %d/%d (%.1f%%)",
                fullName, attempt.getTest().getTitle(), attempt.getTotalScore(), totalQuestions, percentage);

        for (User manager : managers) {
            notificationService.createNotification(manager, message,
                    Notification.NotificationType.ATTEMPT_COMPLETED, attempt.getId());
        }
    }

    private void assertAttemptOwner(TestAttempt attempt, String username) {
        if (!attempt.getUser().getUsername().equals(username)) {
            throw new RuntimeException("Нет доступа к этой попытке");
        }
    }

    /**
     * Получение результатов теста как DTO
     */
    @Transactional
    public TestResultsDTO getTestResults(Long attemptId, String username) {
        TestAttempt attempt = testAttemptRepository.findById(attemptId)
                .orElseThrow(() -> new RuntimeException("Попытка не найдена"));

        if (!attempt.getUser().getUsername().equals(username)) {
            throw new RuntimeException("Нет доступа к этой попытке");
        }

        Test test = attempt.getTest();

        List<UserAnswer> userAnswers = userAnswerRepository.findByAttemptId(attemptId);

        List<QuestionResultDTO> questionResults = userAnswers.stream()
                .map(this::convertToQuestionResultDTO)
                .collect(Collectors.toList());

        int totalQuestions = test.getQuestions().size();
        int answeredQuestions = userAnswers.size();
        int correctAnswers = (int) userAnswers.stream()
                .filter(answer -> Boolean.TRUE.equals(answer.getIsCorrect()))
                .count();
        int maxPossibleScore = totalQuestions;


        // Пересчитываем totalScore из ответов; SUM возвращает null для пустого набора.
        int recalculatedTotalScore = Optional.ofNullable(
                userAnswerRepository.sumPointsEarnedByAttemptId(attemptId)
        ).orElse(0);
        if (recalculatedTotalScore < 0) recalculatedTotalScore = 0;


        TestResultsDTO dto = new TestResultsDTO();
        // Пересдача назначается один раз: если тестировщик уже завершил
        // попытку по пересдачному тесту, повторно предлагать её не нужно.
        boolean retakeAlreadyFinished = test.getRetakeTest() != null
                && (testAttemptRepository.existsByTestIdAndUserIdAndStatus(
                        test.getRetakeTest().getId(), attempt.getUser().getId(), TestAttempt.AttemptStatus.COMPLETED)
                    || testAttemptRepository.existsByTestIdAndUserIdAndStatus(
                        test.getRetakeTest().getId(), attempt.getUser().getId(), TestAttempt.AttemptStatus.TIMEOUT));

        if (test.getPassThresholdPercent() != null && test.getPassThresholdPercent() > 0
                && test.getReTestOnFail() != null && test.getReTestOnFail()
                && test.getRetakeTest() != null
                && !retakeAlreadyFinished) {
            double percentage = (double) correctAnswers / totalQuestions * 100.0;
            if (percentage < test.getPassThresholdPercent()) {
                dto.setBelowThreshold(true);
                dto.setRetakeTestId(test.getRetakeTest().getId());
            }
        }
        dto.setAttemptId(attempt.getId());
        dto.setTestId(test.getId());
        dto.setTestTitle(test.getTitle());
        dto.setStartTime(attempt.getStartTime());
        dto.setEndTime(attempt.getEndTime());
        dto.setTotalScore(recalculatedTotalScore);
        dto.setMaxPossibleScore(maxPossibleScore);
        dto.setTotalQuestions(totalQuestions);
        dto.setAnsweredQuestions(answeredQuestions);
        dto.setCorrectAnswers(correctAnswers);
        dto.setQuestionResults(questionResults);

        return dto;
    }

    private QuestionResultDTO convertToQuestionResultDTO(UserAnswer userAnswer) {
        QuestionResultDTO dto = new QuestionResultDTO();

        if (userAnswer.getQuestion() == null) {
            dto.setQuestionId(null);
            dto.setQuestionText("Вопрос не найден");
        } else {
            dto.setQuestionId(userAnswer.getQuestion().getId());
            dto.setQuestionText(userAnswer.getQuestion().getText());
        }

        if (userAnswer.getChosenAnswerOption() != null) {
            dto.setChosenAnswerId(userAnswer.getChosenAnswerOption().getId());
            dto.setChosenAnswerText(userAnswer.getChosenAnswerOption().getText());
        } else {
            dto.setChosenAnswerId(null);
            dto.setChosenAnswerText("Ответ не предоставлен");
        }

        if (userAnswer.getQuestion() != null && userAnswer.getQuestion().getAnswerOptions() != null) {
            Optional<AnswerOption> correctAnswer = userAnswer.getQuestion().getAnswerOptions().stream()
                    .filter(AnswerOption::getIsCorrect)
                    .findFirst();

            if (correctAnswer.isPresent()) {
                dto.setCorrectAnswerId(correctAnswer.get().getId());
                dto.setCorrectAnswerText(correctAnswer.get().getText());
            } else {
                dto.setCorrectAnswerId(null);
                dto.setCorrectAnswerText("Правильный ответ не указан");
            }
        } else {
            dto.setCorrectAnswerId(null);
            dto.setCorrectAnswerText("Нет вариантов ответа");
        }

        dto.setIsCorrect(userAnswer.getIsCorrect());
        dto.setPointsEarned(userAnswer.getPointsEarned() != null ? userAnswer.getPointsEarned() : 0);

        return dto;
    }

    /**
     * Получение истории тестов с пагинацией через DTO проекцию
     */
    @Transactional(readOnly = true)
    public Page<TestHistoryDTO> getUserTestHistory(String username, int page, int size, String status) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден"));

        page = PaginationUtils.normalizePage(page);
        size = PaginationUtils.normalizeSize(size);
        Pageable pageable = PageRequest.of(page, size, Sort.by("startTime").descending());
        TestAttempt.AttemptStatus attemptStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                attemptStatus = TestAttempt.AttemptStatus.valueOf(status);
            } catch (IllegalArgumentException ignored) {
                // Неизвестный статус трактуем как отсутствие фильтра.
            }
        }
        // COMPLETED и TIMEOUT отображаются раздельными фильтрами в UI.
        boolean includeTimeout = false;
        Page<TestHistoryDTO> historyPage = testAttemptRepository
                .findTestHistoryDTOsByUserIdAndStatus(
                        user.getId(),
                        attemptStatus,
                        includeTimeout,
                        TestAttempt.AttemptStatus.TIMEOUT,
                        pageable);


// Собираем ID только незавершённых попыток
        List<Long> inProgressIds = historyPage.getContent().stream()
                .filter(dto -> dto.getStatus() == TestAttempt.AttemptStatus.IN_PROGRESS)
                .map(TestHistoryDTO::getAttemptId)
                .collect(Collectors.toList());

// Получаем количество ответов для этих попыток
        Map<Long, Long> answeredCounts = new HashMap<>();
        if (!inProgressIds.isEmpty()) {
            List<Object[]> results = userAnswerRepository.countByAttemptIds(inProgressIds);
            for (Object[] row : results) {
                answeredCounts.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }

// Заполняем прогресс
        for (TestHistoryDTO dto : historyPage.getContent()) {
            if (dto.getStatus() == TestAttempt.AttemptStatus.IN_PROGRESS) {
                Long answered = answeredCounts.getOrDefault(dto.getAttemptId(), 0L);
                Long total = dto.getMaxPossibleScore();
                dto.setProgressPercentage(total != null && total > 0 ? (int) (answered * 100 / total) : 0);
            } else {
                dto.setProgressPercentage(100);
            }
        }
        return historyPage;
    }

    /**
     * Получение истории тестов (без пагинации, для дашборда)
     */
    @Transactional(readOnly = true)
    public List<TestHistoryDTO> getUserTestHistory(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден"));

        Pageable pageable = PageRequest.of(0, 10, Sort.by("startTime").descending());
        Page<TestHistoryDTO> historyPage = testAttemptRepository.findTestHistoryDTOsByUserId(user.getId(), pageable);

        List<Long> attemptIds = historyPage.getContent().stream()
                .map(TestHistoryDTO::getAttemptId)
                .collect(Collectors.toList());

        Map<Long, Long> answeredCounts = new HashMap<>();
        if (!attemptIds.isEmpty()) {
            List<Object[]> results = userAnswerRepository.countByAttemptIds(attemptIds);
            for (Object[] result : results) {
                if (result.length >= 2) {
                    Long attemptId = ((Number) result[0]).longValue();
                    Long count = ((Number) result[1]).longValue();
                    answeredCounts.put(attemptId, count);
                }
            }
        }

        for (TestHistoryDTO dto : historyPage.getContent()) {
            if (dto.getStatus() == TestAttempt.AttemptStatus.IN_PROGRESS) {
                Long answered = answeredCounts.getOrDefault(dto.getAttemptId(), 0L);
                Long total = dto.getMaxPossibleScore();
                if (total != null && total > 0) {
                    dto.setProgressPercentage((int) (answered * 100 / total));
                } else {
                    dto.setProgressPercentage(0);
                }
            } else {
                dto.setProgressPercentage(100);
            }
        }

        return historyPage.getContent();
    }

    /**
     * Получение статистики пользователя
     */
    @Transactional(readOnly = true)
    public UserStatisticsDTO getUserStatistics(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден"));

        UserStatisticsDTO statistics = new UserStatisticsDTO();

        statistics.setTotalAttempts(testAttemptRepository.countByUserId(user.getId()));
        statistics.setCompletedAttempts(testAttemptRepository.countByUserIdAndStatus(
                user.getId(), TestAttempt.AttemptStatus.COMPLETED));
        statistics.setInProgressAttempts(testAttemptRepository.countByUserIdAndStatus(
                user.getId(), TestAttempt.AttemptStatus.IN_PROGRESS));

        Double averageScore = testAttemptRepository.findAverageScoreByUserId(user.getId());
        statistics.setAverageScore(averageScore != null ? averageScore : 0.0);

        return statistics;
    }

    @Transactional(readOnly = true)
    public List<CategoryDTO> getAvailableCategories() {
        return categoryService.getAllActiveCategories();
    }

    /**
     * Поиск тестов по названию (для тестера)
     */
    @Transactional(readOnly = true)
    public Page<TestInfoDTO> searchTests(String searchTerm, int page, int size) {
        page = PaginationUtils.normalizePage(page);
        size = PaginationUtils.normalizeSize(size);
        log.info("Поиск тестов по запросу: '{}', страница: {}, размер: {}", searchTerm, page, size);

        if (searchTerm == null || searchTerm.trim().isEmpty()) {
            return getAllAvailableTestsDTOPaginated(page, size);
        }

        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        return testRepository.searchPublishedTestsWithDates(searchTerm.trim(),LocalDateTime.now(), pageable);
    }

    /**
     * Быстрый поиск для автодополнения (AJAX)
     */
    @Transactional(readOnly = true)
    public List<TestInfoDTO> quickSearchTests(String searchTerm, int limit) {
        if (searchTerm == null || searchTerm.trim().length() < 2) {
            return List.of();
        }

        Pageable pageable = PageRequest.of(0, limit);
        return testRepository.searchPublishedTestsWithDates(searchTerm.trim(),LocalDateTime.now(), pageable).getContent();
    }

    /**
     * Активно ли прохождение теста
     */
    @Transactional(readOnly = true)
    public boolean hasActiveAttempt(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден"));
        return testAttemptRepository.existsByUserIdAndStatus(user.getId(), TestAttempt.AttemptStatus.IN_PROGRESS);
    }

    /**
     * Загружает состояние попытки для страницы прохождения под row lock.
     * Если deadline прошёл, финализирует попытку до возврата состояния.
     * Результат: IN_PROGRESS (можно показывать форму) либо terminal status.
     */
    @Transactional
    public TestAttempt.AttemptStatus prepareAttemptPage(Long attemptId, String username) {
        TestAttempt attempt = testAttemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new RuntimeException("Попытка не найдена"));

        if (!attempt.getUser().getUsername().equals(username)) {
            throw new RuntimeException("Нет доступа к этой попытке");
        }

        if (attempt.getStatus() == TestAttempt.AttemptStatus.IN_PROGRESS && isAttemptExpired(attempt)) {
            finalizeAttempt(attempt);
        }
        return attempt.getStatus();
    }

    /**
     * Серверная проверка времени
     */
    private boolean isAttemptExpired(TestAttempt attempt) {
        Integer minutes = attempt.getTest().getTimeLimitMinutes();

        if (minutes == null || minutes <= 0 || attempt.getStartTime() == null) {
            return false;
        }

        LocalDateTime deadline = attempt.getStartTime().plusMinutes(minutes);
        return !LocalDateTime.now(clock).isBefore(deadline);
    }

}
