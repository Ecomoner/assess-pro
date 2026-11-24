package com.frist.assesspro.controllers;


import com.frist.assesspro.dto.material.SectionDTO;
import com.frist.assesspro.service.MaterialService;
import com.frist.assesspro.service.TestPassingService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.InputStream;
import java.security.Principal;
import java.util.List;
import com.frist.assesspro.entity.Material;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;

@Controller
@RequestMapping("/materials")
@RequiredArgsConstructor
public class MaterialPageController {

    private final MaterialService materialService;
    private final TestPassingService testPassingService;

    @GetMapping
    public String viewMaterials(Model model, Principal principal) {

        if (principal != null && testPassingService.hasActiveAttempt(principal.getName())) {
            // Перенаправляем на дашборд тестировщика с сообщением
            return "redirect:/tester/dashboard?materialAccessDenied";
        }
        List<SectionDTO> sections = materialService.getAllActiveSections();
        model.addAttribute("sections", sections);
        return "materials/public-page";
    }

    // PDF доступен только вошедшему пользователю, без активной попытки,
    // и только если материал находится в активной секции.
    @GetMapping("/pdf/{materialId}")
    public ResponseEntity<InputStreamResource> getPdf(
            @PathVariable Long materialId,
            @AuthenticationPrincipal UserDetails userDetails) throws Exception {
        if (userDetails == null || testPassingService.hasActiveAttempt(userDetails.getUsername())) {
            return ResponseEntity.status(403).build();
        }

        Material material = materialService.getViewableMaterial(materialId);
        if (material.getType() != Material.MaterialType.PDF) {
            return ResponseEntity.notFound().build();
        }

        InputStream pdfStream = materialService.getPdfInputStream(materialId);
        return ResponseEntity.ok()
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .contentType(MediaType.APPLICATION_PDF)
                .body(new InputStreamResource(pdfStream));
    }
}