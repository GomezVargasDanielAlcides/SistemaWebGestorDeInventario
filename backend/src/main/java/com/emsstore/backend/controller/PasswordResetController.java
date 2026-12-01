package com.emsstore.backend.controller;

import com.emsstore.backend.service.PasswordResetService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class PasswordResetController {
    private final PasswordResetService passwordResetService;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/forgot-password")
    public Map<String, String> solicitar(@Valid @RequestBody Solicitud request, HttpServletRequest httpRequest) {
        passwordResetService.solicitar(request.email().trim(), clientIp(httpRequest));
        return Map.of("mensaje", PasswordResetService.GENERIC_RESPONSE);
    }

    @PostMapping("/reset-password")
    public Map<String, String> restablecer(@Valid @RequestBody Restablecimiento request) {
        passwordResetService.restablecer(request.token(), request.newPassword());
        return Map.of("mensaje", "Contraseña actualizada. Ya puedes iniciar sesión.");
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] hops = forwarded.split(",");
            String candidate = hops[hops.length - 1].trim();
            if (candidate.length() <= 64) return candidate;
        }
        return request.getRemoteAddr();
    }

    public record Solicitud(@NotBlank @Email @Size(max = 254) String email) {}
    public record Restablecimiento(@NotBlank @Size(max = 128) String token,
            @NotBlank @Size(max = 72) String newPassword) {}
}
