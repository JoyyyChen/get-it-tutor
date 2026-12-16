package com.joychen.getittutor.controller;

import com.joychen.getittutor.common.ApiResponse;
import com.joychen.getittutor.dto.AuthResponse;
import com.joychen.getittutor.dto.LoginRequest;
import com.joychen.getittutor.dto.RegisterRequest;
import com.joychen.getittutor.dto.UserInfoResponse;
import com.joychen.getittutor.security.UserContext;
import com.joychen.getittutor.service.AuthService;
import com.joychen.getittutor.service.GuestExperienceService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final GuestExperienceService guestExperienceService;

    @PostMapping("/register")
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request));
    }

    @PostMapping("/guest")
    public ApiResponse<AuthResponse> guest(HttpServletRequest request) {
        String clientIp = extractClientIp(request);
        return ApiResponse.ok(guestExperienceService.createGuest(clientIp));
    }

    @GetMapping("/me")
    public ApiResponse<UserInfoResponse> me() {
        return ApiResponse.ok(authService.getCurrentUser(UserContext.getUserId()));
    }

    private String extractClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }
}
