package com.joychen.getittutor.controller;

import com.joychen.getittutor.common.ApiResponse;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.session.SessionRequests;
import com.joychen.getittutor.dto.session.SessionResponses;
import com.joychen.getittutor.security.UserContext;
import com.joychen.getittutor.service.TutoringSessionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/sessions")
@RequiredArgsConstructor
public class TutoringSessionController {

    private final TutoringSessionService tutoringSessionService;

    @GetMapping
    public ApiResponse<SessionResponses.SessionListResponse> listSessions() {
        return ApiResponse.ok(tutoringSessionService.listSessions(requireUserId()));
    }

    @PostMapping
    public ApiResponse<SessionResponses.SessionDetailResponse> createSession(
            @Valid @RequestBody SessionRequests.CreateSessionRequest request) {
        return ApiResponse.ok(tutoringSessionService.createSession(requireUserId(), request));
    }

    @GetMapping("/{sessionId}")
    public ApiResponse<SessionResponses.SessionDetailResponse> getSession(@PathVariable Long sessionId) {
        return ApiResponse.ok(tutoringSessionService.getSession(requireUserId(), sessionId));
    }

    @PostMapping("/resume/{pointId}")
    public ApiResponse<SessionResponses.SessionDetailResponse> resumeFromPoint(@PathVariable Long pointId) {
        return ApiResponse.ok(tutoringSessionService.resumeFromPoint(requireUserId(), pointId));
    }

    @PostMapping("/{sessionId}/flashback")
    public ApiResponse<SessionResponses.SessionDetailResponse> submitFlashback(
            @PathVariable Long sessionId,
            @Valid @RequestBody SessionRequests.FlashbackDecisionRequest request) {
        return ApiResponse.ok(tutoringSessionService.submitFlashbackDecision(requireUserId(), sessionId, request));
    }

    @PostMapping("/{sessionId}/checkpoint")
    public ApiResponse<SessionResponses.CheckpointConfirmResponse> confirmCheckpoint(
            @PathVariable Long sessionId,
            @RequestBody SessionRequests.CheckpointConfirmRequest request) {
        return ApiResponse.ok(tutoringSessionService.confirmCheckpoint(requireUserId(), sessionId, request));
    }

    @PostMapping(value = "/{sessionId}/explain/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamExplain(
            @PathVariable Long sessionId,
            @RequestBody(required = false) SessionRequests.ExplainStreamRequestDto request) {
        return tutoringSessionService.streamExplain(requireUserId(), sessionId, request);
    }

    @PostMapping("/{sessionId}/quiz/start")
    public ApiResponse<SessionResponses.SessionDetailResponse> startQuiz(@PathVariable Long sessionId) {
        return ApiResponse.ok(tutoringSessionService.startQuiz(requireUserId(), sessionId));
    }

    @PostMapping("/{sessionId}/quiz/submit")
    public ApiResponse<SessionResponses.QuizSubmitResponse> submitQuiz(
            @PathVariable Long sessionId,
            @Valid @RequestBody SessionRequests.QuizSubmitRequest request) {
        return ApiResponse.ok(tutoringSessionService.submitQuiz(requireUserId(), sessionId, request));
    }

    @PostMapping("/{sessionId}/park")
    public ApiResponse<SessionResponses.SessionDetailResponse> parkSession(
            @PathVariable Long sessionId,
            @RequestBody(required = false) SessionRequests.ParkSessionRequest request) {
        return ApiResponse.ok(tutoringSessionService.parkSession(requireUserId(), sessionId, request));
    }

    @PostMapping("/{sessionId}/block")
    public ApiResponse<SessionResponses.SessionDetailResponse> blockSession(
            @PathVariable Long sessionId,
            @Valid @RequestBody SessionRequests.BlockSessionRequest request) {
        return ApiResponse.ok(tutoringSessionService.blockSession(requireUserId(), sessionId, request));
    }

    private Long requireUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw BusinessException.unauthorized("未登录或访问令牌已失效");
        }
        return userId;
    }
}
