package com.joychen.getittutor.dto.review;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class ReviewResponses {

    private ReviewResponses() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BoardResponse {
        private int dueTodayCount;
        private int filteredDueCount;
        private List<BoardCardDto> urgent;
        private List<BoardCardDto> due;
        private List<DomainSummaryDto> byDomain;
        private List<ReviewItemDto> activeItems;
        private List<PointBriefDto> uncardedDuePoints;
        private UnfinishedPointsDto unfinishedPoints;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BoardCardDto {
        private Long cardId;
        private Long pointId;
        private String title;
        private String pointName;
        private String pointStatus;
        private List<String> domains;
        private Integer box;
        private int intervalDays;
        private LocalDate nextReviewDate;
        private String lastReviewResult;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DomainSummaryDto {
        private String domain;
        private String label;
        private int dueCount;
        private int urgentCount;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UnfinishedPointsDto {
        private int count;
        private List<PointBriefDto> points;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PointBriefDto {
        private Long pointId;
        private String name;
        private String status;
        private List<String> domains;
        private Integer box;
        private LocalDate nextReviewDate;
        private String note;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StartResponse {
        private List<ReviewItemDto> items;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReviewItemDto {
        private Long id;
        private Long cardId;
        private Long pointId;
        private String pointName;
        private String pointStatus;
        private List<String> domains;
        private String title;
        private String front;
        private Integer box;
        private int intervalDays;
        private LocalDate nextReviewDate;
        private String lastReviewResult;
        private Integer stage;
        private String status;
        private String stuckReason;
        private Stage2HintDto stage2Hint;
        private ReviewBackDto fullBack;
        private String walkthrough;
        private ReviewFeedbackDto feedback;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReviewFeedbackDto {
        private Boolean passed;
        private List<String> matchedPoints;
        private List<String> missingPoints;
        private String feedback;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubmitResponse {
        private boolean completed;
        private String result;
        private boolean blocked;
        private ReviewItemDto item;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LogListResponse {
        private List<ReviewLogDto> logs;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReviewLogDto {
        private Long id;
        private Long pointId;
        private String pointName;
        private Long cardId;
        private String result;
        private String via;
        private String note;
        private Integer boxBefore;
        private Integer boxAfter;
        private String statusBefore;
        private String statusAfter;
        private Integer stageReached;
        private OffsetDateTime reviewedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Stage2HintDto {
        private String diagram;
        private String misconception;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReviewBackDto {
        private String standard;
        private List<String> causalChain;
        private String diagram;
        private String misconception;
        private String reality;
        private List<String> signals;
        private String userWords;
        private String aiNote;
    }
}
