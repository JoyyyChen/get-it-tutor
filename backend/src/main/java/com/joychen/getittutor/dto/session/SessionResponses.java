package com.joychen.getittutor.dto.session;

import com.joychen.getittutor.session.SessionContextData;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class SessionResponses {

    private SessionResponses() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SessionListResponse {
        private List<SessionSummaryDto> sessions;
        private List<UnfinishedPointDto> unfinishedPoints;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SessionSummaryDto {
        private Long id;
        private Long pointId;
        private String pointName;
        private String phase;
        private String status;
        private String question;
        private OffsetDateTime createdAt;
        private OffsetDateTime updatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UnfinishedPointDto {
        private Long id;
        private String name;
        private List<String> domains;
        private String status;
        private String stickingPoint;
        private String breakpoint;
        private String stuckReason;
        private String blockedBy;
        private OffsetDateTime updatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class KnowledgePointSummaryDto {
        private Long id;
        private String name;
        private List<String> domains;
        private String status;
        private String evidence;
        private String stickingPoint;
        private String userWords;
        private String aiNote;
        private List<String> keyMaterial;
        private List<String> signals;
        private String breakpoint;
        private String stuckReason;
        private String blockedBy;
        private Integer box;
        private LocalDate learnedAt;
        private LocalDate nextReviewDate;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SessionMessageDto {
        private Long id;
        private String role;
        private String content;
        private OffsetDateTime createdAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SessionDetailResponse {
        private Long id;
        private String phase;
        private String status;
        private String question;
        private boolean profileInitialized;
        private KnowledgePointSummaryDto point;
        private SessionContextData.FlashbackCandidate flashbackCandidate;
        private List<String> relatedHints;
        private String overview;
        private String suggestedPointName;
        private List<String> suggestedDomains;
        private List<String> stickingOptions;
        private String selectedStickingPoint;
        private int stepIndex;
        private int estimatedSteps;
        private String quizPrompt;
        private boolean hintUsed;
        private String breakpoint;
        private String lastFeedback;
        private List<String> lastMatchedPoints;
        private List<String> lastMissingPoints;
        private Boolean lastQuizPassed;
        private List<SessionMessageDto> messages;
        private OffsetDateTime createdAt;
        private OffsetDateTime updatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DuplicateCandidateDto {
        private Long pointId;
        private String name;
        private String status;
        private String stickingPoint;
        private double similarity;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CheckpointConfirmResponse {
        private boolean needsConfirmation;
        private List<DuplicateCandidateDto> duplicateCandidates;
        private SessionDetailResponse session;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class QuizSubmitResponse {
        private boolean passed;
        private List<String> matchedPoints;
        private List<String> missingPoints;
        private String feedback;
        private String aiNote;
        private String pointStatus;
        private String evidence;
        private boolean upgradedToMastered;
        private SessionDetailResponse session;
    }
}
