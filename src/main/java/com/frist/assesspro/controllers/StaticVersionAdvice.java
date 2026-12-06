package com.frist.assesspro.controllers;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Версия статики для сброса кэша браузера.
 *
 * Без параметра версии в URL браузер держит старую копию assesspro-ui.css
 * и правки вёрстки не видны до ручной очистки кэша — именно так терялась
 * мобильная адаптация после деплоя.
 *
 * Версия берётся из build-информации (время сборки) или, если её нет, из
 * хэша ресурса CSS: при изменении файла версия меняется автоматически.
 */
@ControllerAdvice
@Slf4j
public class StaticVersionAdvice {

    private final String staticVersion;

    public StaticVersionAdvice() {
        this.staticVersion = resolveVersion();
    }

    @ModelAttribute("staticVersion")
    public String staticVersion(HttpServletRequest request) {
        return staticVersion;
    }

    private String resolveVersion() {
        // 1. Время сборки (spring-boot-maven-plugin может положить Build-Info).
        try (InputStream in = new ClassPathResource("META-INF/build-info.properties").getInputStream()) {
            Properties properties = new Properties();
            properties.load(in);
            String time = properties.getProperty("build.time");
            if (time != null && !time.isBlank()) {
                return sanitize(time);
            }
        } catch (IOException ignored) {
            // build-info не генерируется для запуска из IDE — это нормально.
        }

        // 2. Запасной вариант: хэш содержимого CSS.
        try (InputStream in = new ClassPathResource("static/css/assesspro-ui.css").getInputStream()) {
            byte[] bytes = in.readAllBytes();
            return Integer.toHexString(java.util.Arrays.hashCode(bytes));
        } catch (IOException e) {
            log.warn("Не удалось вычислить версию статики, используется '0'", e);
            return "0";
        }
    }

    /** В URL допустимы только безопасные символы. */
    private String sanitize(String raw) {
        return raw.replaceAll("[^A-Za-z0-9._-]", "");
    }
}