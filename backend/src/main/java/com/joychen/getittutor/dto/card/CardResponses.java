package com.joychen.getittutor.dto.card;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.List;

public final class CardResponses {

    private CardResponses() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CardListResponse {
        private List<CardDto> cards;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CandidateListResponse {
        private List<CandidateDto> candidates;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PreviewResponse {
        private List<PreviewCardDto> cards;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ConfirmResponse {
        private List<CardDto> cards;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CardBackDto {
        private String standard;
        private List<String> causalChain;
        private String diagram;
        private String misconception;
        private String reality;
        private List<String> signals;
        private String userWords;
        private String aiNote;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RelatedPointDto {
        private Long id;
        private String name;
        private String status;
        private boolean hasCard;
        private Long cardId;
        private List<String> domains;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CardDto {
        private Long id;
        private Long primaryPointId;
        private String primaryPointName;
        private String primaryPointStatus;
        private List<String> domains;
        private List<Long> relatedPointIds;
        private List<RelatedPointDto> relatedPoints;
        private String slug;
        private String title;
        private String front;
        private CardBackDto back;
        private OffsetDateTime createdAt;
        private OffsetDateTime updatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PreviewCardDto {
        private String action;
        private Long existingCardId;
        private Long primaryPointId;
        private String primaryPointName;
        private String primaryPointStatus;
        private List<String> domains;
        private List<Long> relatedPointIds;
        private List<RelatedPointDto> relatedPoints;
        private String slug;
        private String title;
        private String front;
        private CardBackDto back;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CandidateDto {
        private Long id;
        private String name;
        private List<String> domains;
        private String status;
        private boolean eligible;
        private String ineligibleReason;
        private boolean hasCard;
        private Long existingCardId;
        private String stickingPoint;
        private OffsetDateTime updatedAt;
    }
}
