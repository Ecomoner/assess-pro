package com.frist.assesspro.service.export;

import com.frist.assesspro.dto.manager.ProjectDTO;
import com.frist.assesspro.dto.statistics.ProjectAggregatedStatsDTO;
import com.frist.assesspro.dto.statistics.TesterProjectStatsProjection;
import com.frist.assesspro.dto.statistics.TesterAttemptDTO;
import com.frist.assesspro.dto.statistics.TesterDetailedAnswersDTO;
import com.frist.assesspro.entity.Test;
import com.frist.assesspro.entity.User;
import com.frist.assesspro.pdf.ManagerPdfExportService;
import com.frist.assesspro.pdf.ProjectPdfExportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
@RequiredArgsConstructor
public class AsyncPdfExportService {

    /** Готовый отчёт доступен ограниченное время, затем удаляется. */
    public static final Duration RETENTION = Duration.ofMinutes(30);

    private final StatisticsExportService statisticsExportService;
    private final AdminExportService adminExportService;
    private final TesterAttemptPdfService testerAttemptPdfService;
    private final TesterFullStatisticsPdfService testerFullStatisticsPdfService;
    private final ManagerPdfExportService managerPdfExportService;
    private final ProjectPdfExportService projectPdfExportService;

    /**
     * Отчёт привязан к пользователю, который его заказал: requestId UUID
     * не считается секретом, поэтому одного его знания недостаточно.
     */
    private final Map<String, ExportEntry> storage = new ConcurrentHashMap<>();

    private final ScheduledExecutorService cleaner = buildCleaner();

    private static ScheduledExecutorService buildCleaner() {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "pdf-export-cleaner");
            thread.setDaemon(true);
            return thread;
        });
        return executor;
    }

    private void store(String requestId, String ownerUsername, byte[] pdf) {
        storage.put(requestId, new ExportEntry(ownerUsername, pdf, Instant.now()));
        cleaner.schedule(() -> storage.remove(requestId),
                RETENTION.toMinutes(), TimeUnit.MINUTES);
    }

    @Async
    public void generateTestStatistics(Test test, String testerUsername, Long categoryId,
                                       String requestId, String ownerUsername) {
        log.info("Асинхронная генерация PDF статистики теста {}", test.getId());
        byte[] pdf = statisticsExportService.generateTestStatisticsPDF(test, testerUsername, categoryId);
        store(requestId, ownerUsername, pdf);
    }

    @Async
    public void generateAppStatistics(String requestId, String ownerUsername) {
        log.info("Асинхронная генерация PDF статистики приложения");
        byte[] pdf = adminExportService.generateAppStatisticsPDF();
        store(requestId, ownerUsername, pdf);
    }

    @Async
    public void generateUsersList(String role, Boolean active, String requestId, String ownerUsername) {
        log.info("Асинхронная генерация PDF списка пользователей");
        byte[] pdf = adminExportService.generateUsersListPDF(role, active);
        store(requestId, ownerUsername, pdf);
    }

    @Async
    public void generateTesterAttemptPdf(TesterDetailedAnswersDTO dto, String testerFullName,
                                         String requestId, String ownerUsername) {
        log.info("Асинхронная генерация PDF результатов попытки {}", dto.getAttemptId());
        byte[] pdf = testerAttemptPdfService.generateTesterAttemptPdf(dto, testerFullName);
        store(requestId, ownerUsername, pdf);
    }

    @Async
    public void generateTesterFullStatistics(User tester, List<TesterAttemptDTO> attempts,
                                             String requestId, String ownerUsername) {
        log.info("Асинхронная генерация полной статистики тестировщика {}", tester.getUsername());
        byte[] pdf = testerFullStatisticsPdfService.generate(tester, attempts);
        store(requestId, ownerUsername, pdf);
    }

    @Async
    public void generateManagerTestStatistics(Test test, String managerUsername, String testerUsername,
                                              Long categoryId, String requestId, String ownerUsername) {
        log.info("Асинхронная генерация PDF статистики теста {} для менеджера {}", test.getId(), managerUsername);
        byte[] pdf = managerPdfExportService.generateTestStatistics(test, managerUsername, testerUsername, categoryId);
        store(requestId, ownerUsername, pdf);
    }

    @Async
    public void generateProjectStatistics(ProjectDTO project,
                                          ProjectAggregatedStatsDTO stats,
                                          long testersCount,
                                          List<TesterProjectStatsProjection> testers,
                                          String requestId,
                                          String ownerUsername) {
        log.info("Асинхронная генерация PDF статистики проекта {}", project.getId());
        byte[] pdf = projectPdfExportService.generateProjectStatistics(project, stats, testersCount, testers);
        store(requestId, ownerUsername, pdf);
    }

    /**
     * Возвращает готовый отчёт только его владельцу. Для чужого requestId
     * отдаётся null, чтобы ответ не отличался от «отчёт не найден».
     */
    public byte[] getPdf(String requestId, String requesterUsername) {
        ExportEntry entry = storage.get(requestId);
        if (entry == null) {
            return null;
        }
        if (!entry.ownerUsername().equals(requesterUsername)) {
            log.warn("Отклонено скачивание отчёта {} пользователем {}", requestId, requesterUsername);
            return null;
        }
        ExportEntry removed = storage.remove(requestId);
        return removed == null ? null : removed.pdf();
    }

    private record ExportEntry(String ownerUsername, byte[] pdf, Instant createdAt) {
    }
}