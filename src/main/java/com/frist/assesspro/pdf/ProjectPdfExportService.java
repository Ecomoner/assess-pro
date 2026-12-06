package com.frist.assesspro.pdf;

import com.frist.assesspro.dto.manager.ProjectDTO;
import com.frist.assesspro.dto.statistics.ProjectAggregatedStatsDTO;
import com.frist.assesspro.dto.statistics.TesterProjectStatsProjection;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.element.Table;
import com.itextpdf.layout.properties.TextAlignment;
import com.itextpdf.layout.properties.UnitValue;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * PDF-отчёт по статистике проекта для менеджера.
 *
 * Отчёт содержит только данные проектов, которые принадлежат запросившему
 * менеджеру: доступ проверяется до вызова генератора.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProjectPdfExportService {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final PdfFontProvider fontProvider;

    public byte[] generateProjectStatistics(ProjectDTO project,
                                            ProjectAggregatedStatsDTO stats,
                                            long testersCount,
                                            List<TesterProjectStatsProjection> testers) {
        log.info("Генерация PDF статистики проекта {} для менеджера {}", project.getId(), project.getManager());

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            PdfWriter writer = new PdfWriter(baos);
            PdfDocument pdfDoc = new PdfDocument(writer);
            Document document = new Document(pdfDoc);
            PdfFont font = fontProvider.getFont();
            document.setFont(font);

            document.add(new Paragraph("Статистика проекта")
                    .setFontSize(20).setBold().setTextAlignment(TextAlignment.CENTER));
            document.add(new Paragraph(""));

            Table info = new Table(UnitValue.createPercentArray(new float[]{30, 70}))
                    .setWidth(UnitValue.createPercentValue(100));
            info.addCell(PdfCommonUtils.createCell("Проект:", true, font));
            info.addCell(PdfCommonUtils.createCell(project.getName(), false, font));
            info.addCell(PdfCommonUtils.createCell("Менеджер:", true, font));
            info.addCell(PdfCommonUtils.createCell(
                    project.getManager() != null ? project.getManager() : "—", false, font));
            info.addCell(PdfCommonUtils.createCell("Статус:", true, font));
            info.addCell(PdfCommonUtils.createCell(
                    Boolean.TRUE.equals(project.getActive()) ? "Активен" : "Архив", false, font));
            document.add(info);
            document.add(new Paragraph(""));

            document.add(new Paragraph("Сводка").setFontSize(16).setBold().setFont(font));
            document.add(new Paragraph(""));

            Table summary = new Table(UnitValue.createPercentArray(new float[]{50, 50}))
                    .setWidth(UnitValue.createPercentValue(100));
            summary.addCell(PdfCommonUtils.createCell("Тестировщиков", true, font));
            summary.addCell(PdfCommonUtils.createCell(String.valueOf(testersCount), false, font));
            summary.addCell(PdfCommonUtils.createCell("Завершено попыток", true, font));
            summary.addCell(PdfCommonUtils.createCell(
                    stats != null ? String.valueOf(stats.getCompletedAttempts()) : "0", false, font));
            summary.addCell(PdfCommonUtils.createCell("Средний балл", true, font));
            summary.addCell(PdfCommonUtils.createCell(
                    String.format("%.1f%%", stats != null ? stats.getAverageScore() : 0.0),
                    false, font));
            document.add(summary);
            document.add(new Paragraph(""));

            document.add(new Paragraph("Тестировщики").setFontSize(16).setBold().setFont(font));
            document.add(new Paragraph(""));

            if (testers == null || testers.isEmpty()) {
                document.add(new Paragraph("В проекте нет тестировщиков с попытками").setFont(font));
            } else {
                Table table = new Table(UnitValue.createPercentArray(new float[]{35, 25, 20, 20}))
                        .setWidth(UnitValue.createPercentValue(100));
                table.addHeaderCell(PdfCommonUtils.createCell("Тестировщик", true, font));
                table.addHeaderCell(PdfCommonUtils.createCell("Попыток", true, font));
                table.addHeaderCell(PdfCommonUtils.createCell("Средний", true, font));
                table.addHeaderCell(PdfCommonUtils.createCell("Последняя", true, font));

                for (TesterProjectStatsProjection tester : testers) {
                    table.addCell(PdfCommonUtils.createCell(tester.getFullName(), false, font));
                    table.addCell(PdfCommonUtils.createCell(
                            tester.getAttemptCount() != null ? String.valueOf(tester.getAttemptCount()) : "0",
                            false, font));
                    table.addCell(PdfCommonUtils.createCell(
                            String.format("%.1f%%", tester.getAverageScore() != null ? tester.getAverageScore() : 0.0),
                            false, font));
                    table.addCell(PdfCommonUtils.createCell(
                            tester.getLastAttemptDate() != null
                                    ? tester.getLastAttemptDate().format(DATE_FORMATTER) : "—",
                            false, font));
                }
                document.add(table);
            }

            document.close();
            return baos.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Ошибка формирования отчёта по проекту", e);
        }
    }
}