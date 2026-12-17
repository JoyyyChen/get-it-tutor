package com.joychen.getittutor.controller;

import com.joychen.getittutor.common.ApiResponse;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.card.CardRequests;
import com.joychen.getittutor.dto.card.CardResponses;
import com.joychen.getittutor.security.UserContext;
import com.joychen.getittutor.service.CardService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cards")
@RequiredArgsConstructor
public class CardController {

    private final CardService cardService;

    @GetMapping
    public ApiResponse<CardResponses.CardListResponse> listCards(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String domain) {
        return ApiResponse.ok(cardService.listCards(requireUserId(), keyword, domain));
    }

    @GetMapping("/candidates")
    public ApiResponse<CardResponses.CandidateListResponse> listCandidates() {
        return ApiResponse.ok(cardService.listCandidates(requireUserId()));
    }

    @GetMapping("/{cardId}")
    public ApiResponse<CardResponses.CardDto> getCardDetail(@PathVariable Long cardId) {
        return ApiResponse.ok(cardService.getCardDetail(requireUserId(), cardId));
    }

    @PostMapping("/preview")
    public ApiResponse<CardResponses.PreviewResponse> previewCards(
            @RequestBody CardRequests.PreviewRequest request) {
        return ApiResponse.ok(cardService.previewCards(requireUserId(), request));
    }

    @PostMapping("/confirm")
    public ApiResponse<CardResponses.ConfirmResponse> confirmSaveCards(
            @RequestBody CardRequests.ConfirmRequest request) {
        return ApiResponse.ok(cardService.confirmSaveCards(requireUserId(), request));
    }

    private Long requireUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw BusinessException.unauthorized("未登录或访问令牌已失效");
        }
        return userId;
    }
}
