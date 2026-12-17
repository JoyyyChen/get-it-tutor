package com.joychen.getittutor.controller;

import com.joychen.getittutor.common.ApiResponse;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.review.ReviewRequests;
import com.joychen.getittutor.dto.review.ReviewResponses;
import com.joychen.getittutor.security.UserContext;
import com.joychen.getittutor.service.ReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reviews")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    @GetMapping("/board")
    public ApiResponse<ReviewResponses.BoardResponse> getBoard(
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(reviewService.getReviewBoard(requireUserId(), domain, keyword));
    }

    @PostMapping("/start")
    public ApiResponse<ReviewResponses.StartResponse> startReview(
            @RequestBody(required = false) ReviewRequests.StartRequest request) {
        return ApiResponse.ok(reviewService.startReview(requireUserId(), request));
    }

    @GetMapping("/items/{itemId}")
    public ApiResponse<ReviewResponses.ReviewItemDto> getReviewItem(@PathVariable Long itemId) {
        return ApiResponse.ok(reviewService.getReviewItem(requireUserId(), itemId));
    }

    @PostMapping("/items/{itemId}/unlock")
    public ApiResponse<ReviewResponses.ReviewItemDto> unlockNextStage(@PathVariable Long itemId) {
        return ApiResponse.ok(reviewService.unlockNextStage(requireUserId(), itemId));
    }

    @PostMapping("/items/{itemId}/submit")
    public ApiResponse<ReviewResponses.SubmitResponse> submitReviewAnswer(
            @PathVariable Long itemId,
            @RequestBody(required = false) ReviewRequests.SubmitRequest request) {
        return ApiResponse.ok(reviewService.submitReviewAnswer(requireUserId(), itemId, request));
    }

    @PostMapping("/items/{itemId}/mark-blocked")
    public ApiResponse<ReviewResponses.SubmitResponse> markBlocked(
            @PathVariable Long itemId,
            @RequestBody(required = false) ReviewRequests.MarkBlockedRequest request) {
        return ApiResponse.ok(reviewService.markBlocked(requireUserId(), itemId, request));
    }

    @GetMapping("/logs")
    public ApiResponse<ReviewResponses.LogListResponse> listReviewLogs(
            @RequestParam(required = false) Integer limit) {
        return ApiResponse.ok(reviewService.listReviewLogs(requireUserId(), limit));
    }

    private Long requireUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw BusinessException.unauthorized("未登录或访问令牌已失效");
        }
        return userId;
    }
}
