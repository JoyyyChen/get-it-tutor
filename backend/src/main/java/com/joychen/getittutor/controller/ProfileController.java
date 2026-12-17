package com.joychen.getittutor.controller;

import com.joychen.getittutor.common.ApiResponse;
import com.joychen.getittutor.dto.ProfileBaselineResponse;
import com.joychen.getittutor.dto.ProfileDashboardResponse;
import com.joychen.getittutor.dto.ProfileMetadataResponse;
import com.joychen.getittutor.dto.SaveBaselineRequest;
import com.joychen.getittutor.dto.UpdateRulesRequest;
import com.joychen.getittutor.dto.UpdateTierRequest;
import com.joychen.getittutor.dto.VocabPreviewRequest;
import com.joychen.getittutor.dto.VocabPreviewResponse;
import com.joychen.getittutor.security.UserContext;
import com.joychen.getittutor.service.ProfileDashboardService;
import com.joychen.getittutor.service.ProfileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/profile")
@RequiredArgsConstructor
public class ProfileController {

    private final ProfileService profileService;
    private final ProfileDashboardService profileDashboardService;

    @GetMapping("/metadata")
    public ApiResponse<ProfileMetadataResponse> getMetadata() {
        return ApiResponse.ok(profileService.getMetadata());
    }

    @PostMapping("/vocab-preview")
    public ApiResponse<VocabPreviewResponse> previewVocab(@Valid @RequestBody VocabPreviewRequest request) {
        return ApiResponse.ok(profileService.previewVocab(request));
    }

    @GetMapping("/baseline")
    public ApiResponse<ProfileBaselineResponse> getBaseline() {
        return ApiResponse.ok(profileService.getBaseline(UserContext.getUserId()));
    }

    @GetMapping("/dashboard")
    public ApiResponse<ProfileDashboardResponse> getDashboard() {
        return ApiResponse.ok(profileDashboardService.getDashboard(UserContext.getUserId()));
    }

    @PutMapping("/baseline")
    public ApiResponse<ProfileBaselineResponse> saveBaseline(@Valid @RequestBody SaveBaselineRequest request) {
        return ApiResponse.ok(profileService.saveBaseline(UserContext.getUserId(), request));
    }

    @PatchMapping("/tier")
    public ApiResponse<ProfileBaselineResponse> updateTier(@Valid @RequestBody UpdateTierRequest request) {
        return ApiResponse.ok(profileService.updateTier(UserContext.getUserId(), request));
    }

    @PutMapping("/rules")
    public ApiResponse<ProfileBaselineResponse> updateRules(@Valid @RequestBody UpdateRulesRequest request) {
        return ApiResponse.ok(profileService.updateRules(UserContext.getUserId(), request));
    }
}
