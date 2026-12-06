package com.frist.assesspro.exeption;

import com.frist.assesspro.controllers.export.TestNotAvailableException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ui.Model;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

@ControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    // Обработка ошибок валидации форм
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public String handleValidationExceptions(
            MethodArgumentNotValidException ex,
            RedirectAttributes redirectAttributes) {

        Map<String, String> errors = new HashMap<>();
        ex.getBindingResult().getAllErrors().forEach(error -> {
            String fieldName = ((FieldError) error).getField();
            String errorMessage = error.getDefaultMessage();
            errors.put(fieldName, errorMessage);
        });

        log.warn("Ошибки валидации: {}", errors);

        // Сохраняем ошибки для отображения на форме
        redirectAttributes.addFlashAttribute("validationErrors", errors);
        redirectAttributes.addFlashAttribute("errorMessage", "Пожалуйста, исправьте ошибки в форме");

        return "redirect:/error/validation";
    }

    // Обработка ConstraintViolationException (валидация в сервисах)
    @ExceptionHandler(ConstraintViolationException.class)
    public String handleConstraintViolation(
            ConstraintViolationException ex,
            RedirectAttributes redirectAttributes) {

        String errors = ex.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining(", "));

        log.warn("Нарушение ограничений: {}", errors);

        redirectAttributes.addFlashAttribute("errorMessage", errors);
        return "redirect:/error/constraint";
    }

    // Обработка IllegalArgumentException (бизнес-логика)
    @ExceptionHandler(IllegalArgumentException.class)
    public String handleIllegalArgument(
            IllegalArgumentException ex,
            RedirectAttributes redirectAttributes) {

        log.warn("Некорректный аргумент: {}", ex.getMessage());

        redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        return "redirect:/error/business";
    }

    /**
     * Отсутствующий статический ресурс — это 404, а не 500.
     *
     * Сюда попадают, в том числе, служебные запросы браузеров
     * (например, /.well-known/appspecific/com.chrome.devtools.json от Chrome
     * DevTools) и сканеры. Без этого обработчика каждый такой запрос писал
     * полноценный stack trace в ERROR-лог.
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Void> handleNoResource(NoResourceFoundException ex,
                                                 HttpServletRequest request) {
        log.debug("Ресурс не найден: {}", request.getRequestURI());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }

    @ExceptionHandler(Exception.class)
    public String handleGeneralException(
            Exception ex,
            Model model,
            HttpServletRequest request) {


        log.error("Неожиданная ошибка при запросе: {}", request.getRequestURI(), ex);

        model.addAttribute("errorCode", "500");
        model.addAttribute("errorMessage", "Внутренняя ошибка сервера. Пожалуйста, попробуйте позже.");


        if (request.isUserInRole("ROLE_ADMIN")) {
            model.addAttribute("errorDetails", ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }

        return "error/general";
    }

    @ExceptionHandler(TestNotAvailableException.class)
    public String handleTestNotAvailable(TestNotAvailableException ex, RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        return "redirect:/tester/tests";
    }


}