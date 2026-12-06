package com.frist.assesspro.pdf;

import com.itextpdf.io.font.FontProgram;
import com.itextpdf.io.font.FontProgramFactory;
import com.itextpdf.io.font.PdfEncodings;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.InputStream;

/**
 * Поставщик шрифта для PDF.
 *
 * Программу шрифта загружаем один раз, но {@link PdfFont} создаём заново на
 * каждый документ: PdfFont привязан к своему PdfDocument, и повторное
 * использование в другом документе завершает сборку ошибкой
 * «Pdf indirect object belongs to other PDF document».
 */
@Component
@Slf4j
public class PdfFontProvider {

    private FontProgram fontProgram;
    private boolean embedded;

    @PostConstruct
    public void init() {
        try (InputStream fontStream = getClass().getResourceAsStream("/fonts/arial.ttf")) {
            if (fontStream != null) {
                byte[] fontBytes = fontStream.readAllBytes();
                fontProgram = FontProgramFactory.createFont(fontBytes);
                embedded = true;
                log.info("Шрифт Arial успешно загружен из ресурсов");
            } else {
                log.warn("Файл шрифта /fonts/arial.ttf не найден, используется Helvetica");
            }
        } catch (Exception e) {
            log.error("Ошибка загрузки шрифта, используется Helvetica", e);
        }
    }

    /**
     * Новый экземпляр шрифта для конкретного PDF-документа.
     * Вызывать один раз на документ.
     */
    public PdfFont getFont() {
        try {
            if (fontProgram != null) {
                return PdfFontFactory.createFont(fontProgram, PdfEncodings.IDENTITY_H);
            }
            return PdfFontFactory.createFont("Helvetica", "Cp1251",
                    PdfFontFactory.EmbeddingStrategy.PREFER_NOT_EMBEDDED);
        } catch (Exception e) {
            throw new RuntimeException("Невозможно создать шрифт для PDF", e);
        }
    }
}