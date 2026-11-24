package com.frist.assesspro.controllers.admin;

import com.frist.assesspro.dto.admin.AppStatisticsDTO;
import com.frist.assesspro.dto.admin.UserManagementDTO;
import com.frist.assesspro.dto.manager.ProjectDTO;
import com.frist.assesspro.service.AdminService;
import com.frist.assesspro.service.ProjectService;
import com.frist.assesspro.service.export.AdminExportService;
import com.frist.assesspro.service.export.AsyncPdfExportService;
import com.frist.assesspro.service.metrics.MetricsService;
import com.frist.assesspro.util.PaginationUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
@Slf4j
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Администратор", description = "API для администратора")
public class AdminController {

    private final AdminService adminService;
    private final MetricsService metricsService;
    private final AsyncPdfExportService asyncPdfExportService;
    private final ProjectService projectService;

    // ============= DASHBOARD =============
    @Operation(summary = "Получить дашборд администратора")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Дашборд успешно получен"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        AppStatisticsDTO stats = adminService.getAppStatistics();
        model.addAttribute("stats", stats);
        return "admin/dashboard";
    }

    @ModelAttribute("currentUri")
    public String getCurrentUri(HttpServletRequest request) {
        return request.getRequestURI();
    }

    // ============= УПРАВЛЕНИЕ ПОЛЬЗОВАТЕЛЯМИ =============
    @Operation(summary = "Получить список пользователей")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Список успешно получен"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @GetMapping("/users")
    public String listUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean active,
            Model model) {

        page = PaginationUtils.normalizePage(page);
        size = PaginationUtils.normalizeSize(size);
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        Page<UserManagementDTO> usersPage = adminService.getAllUsers(role, search, active, pageable);

        model.addAttribute("users", usersPage.getContent());
        model.addAttribute("usersPage", usersPage);
        model.addAttribute("currentPage", page);
        model.addAttribute("totalPages", usersPage.getTotalPages());
        model.addAttribute("totalItems", usersPage.getTotalElements());
        model.addAttribute("role", role);
        model.addAttribute("search", search);
        model.addAttribute("active", active);
        model.addAttribute("pageSize", size);

        return "admin/user-list";
    }
    @Operation(summary = "Детальные данные пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Данные успешно получены"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @GetMapping("/users/{id}")
    public String viewUser(@PathVariable Long id, Model model) {
        UserManagementDTO user = adminService.getUserById(id)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден"));
        model.addAttribute("user", user);
        if ("ROLE_MANAGER".equals(user.getRole())) {
            List<ProjectDTO> managerProjects = projectService.getProjectsByManagerId(user.getId());
            model.addAttribute("projects", managerProjects);
        }
        return "admin/user-view";
    }

    @Operation(summary = "Открыть форму пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешно"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @GetMapping("/users/new")
    public String showCreateForm(Model model) {
        model.addAttribute("user", new UserManagementDTO());
        model.addAttribute("allProjects", projectService.getAllActiveProjects());
        model.addAttribute("action", "create");
        return "admin/user-form";
    }

    @Operation(summary = "Создать нового пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешно"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @PostMapping("/users/new")
    public String createUser(
            @Valid @ModelAttribute("user") UserManagementDTO userDTO,
            BindingResult bindingResult,
            @AuthenticationPrincipal UserDetails adminDetails,
            Model model,
            RedirectAttributes redirectAttributes) {

        if (bindingResult.hasErrors()) {
            model.addAttribute("action", "create");
            return "admin/user-form";
        }

        try {
            adminService.createUser(userDTO, adminDetails.getUsername());
            metricsService.incrementUsersRegistered();
            redirectAttributes.addFlashAttribute("successMessage", "Пользователь успешно создан");
            return "redirect:/admin/users";
        } catch (Exception e) {
            log.error("Ошибка при создании пользователя", e);
            model.addAttribute("errorMessage", e.getMessage());
            model.addAttribute("action", "create");
            return "admin/user-form";
        }
    }

    @Operation(summary = "Открыть форму редактирования пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешно"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @GetMapping("/users/edit/{id}")
    public String showEditForm(@PathVariable Long id, Model model) {
        UserManagementDTO userDTO = adminService.getUserById(id)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден"));
        model.addAttribute("user", userDTO);
        model.addAttribute("allProjects", projectService.getAllActiveProjects());
        model.addAttribute("action", "edit");
        return "admin/user-form";
    }
    @Operation(summary = "Обновление данных пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешно"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @PostMapping("/users/update/{id}")
    public String updateUser(
            @PathVariable Long id,
            @Valid @ModelAttribute("user") UserManagementDTO userDTO,
            BindingResult bindingResult,
            @AuthenticationPrincipal UserDetails adminDetails,
            Model model,
            RedirectAttributes redirectAttributes) {

        if (id == null && userDTO.getId() != null) {
            id = userDTO.getId();
        }
        if (id == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "ID пользователя не указан");
            return "redirect:/admin/users";
        }

        if (bindingResult.hasErrors()) {
            model.addAttribute("action", "edit");
            model.addAttribute("user", userDTO);
            return "admin/user-form";
        }

        try {
            adminService.updateUser(id, userDTO, adminDetails.getUsername());
            redirectAttributes.addFlashAttribute("successMessage", "Пользователь успешно обновлен");
            return "redirect:/admin/users/" + id;
        } catch (Exception e) {
            log.error("Ошибка при обновлении пользователя", e);
            model.addAttribute("errorMessage", e.getMessage());
            model.addAttribute("action", "edit");
            model.addAttribute("user", userDTO);
            return "admin/user-form";
        }
    }

    @Operation(summary = "Смена статуса пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешно"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @PostMapping("/users/{id}/toggle")
    public String toggleUserStatus(
            @PathVariable Long id,
            @RequestParam boolean active,
            @AuthenticationPrincipal UserDetails adminDetails,
            RedirectAttributes redirectAttributes) {

        try {
            adminService.toggleUserStatus(id, active, adminDetails.getUsername());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Статус пользователя изменен");
        } catch (Exception e) {
            log.error("Ошибка при изменении статуса", e);
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    @Operation(summary = "Удаление пользователя")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешно"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @PostMapping("/users/delete/{id}")
    public String deleteUser(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails adminDetails,
            RedirectAttributes redirectAttributes) {

        try {
            adminService.deleteUser(id, adminDetails.getUsername());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Пользователь удален");
        } catch (Exception e) {
            log.error("Ошибка при удалении пользователя", e);
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    // ============= СТАТИСТИКА =============

    @Operation(summary = "Получение статистики")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешно"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @GetMapping("/statistics")
    public String statistics(Model model) {
        AppStatisticsDTO stats = adminService.getAppStatistics();
        model.addAttribute("stats", stats);
        return "admin/statistics";
    }

    @Operation(summary = "Экспорт статистики в PDF файл")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешно"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @PostMapping("/statistics/export")
    public ResponseEntity<Map<String, String>> requestAppStatisticsExport(
            @AuthenticationPrincipal UserDetails userDetails) {
        String requestId = UUID.randomUUID().toString();
        asyncPdfExportService.generateAppStatistics(requestId, userDetails.getUsername());
        return ResponseEntity.ok(Map.of("requestId", requestId, "message", "Отчёт формируется"));
    }

    @Operation(summary = "Экспорт статистики пользователя в PDF файл")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Успешно"),
            @ApiResponse(responseCode = "403", description = "Доступ запрещен"),
            @ApiResponse(responseCode = "500", description = "Внутренняя ошибка сервера")
    })
    @PostMapping("/users/export")
    public ResponseEntity<Map<String, String>> requestUsersListExport(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Boolean active,
            @AuthenticationPrincipal UserDetails userDetails) {
        String requestId = UUID.randomUUID().toString();
        asyncPdfExportService.generateUsersList(role, active, requestId, userDetails.getUsername());
        return ResponseEntity.ok(Map.of("requestId", requestId, "message", "Отчёт формируется"));
    }
}