package com.joychen.getittutor.session;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SessionContextData {

    private FlashbackCandidate flashbackCandidate;

    @Builder.Default
    private List<String> relatedHints = new ArrayList<>();

    private String overview;

    private String suggestedPointName;

    @Builder.Default
    private List<String> suggestedDomains = new ArrayList<>();

    @Builder.Default
    private List<String> stickingOptions = new ArrayList<>();

    private String selectedStickingPoint;

    @Builder.Default
    private int stepIndex = 0;

    @Builder.Default
    private int estimatedSteps = 3;

    private String quizPrompt;

    @Builder.Default
    private List<String> quizRubric = new ArrayList<>();

    @Builder.Default
    private boolean hintUsed = false;

    @Builder.Default
    private boolean flashbackForgot = false;

    @Builder.Default
    private boolean profileInitialized = false;

    private String breakpoint;

    private String lastFeedback;

    @Builder.Default
    private List<String> lastMatchedPoints = new ArrayList<>();

    @Builder.Default
    private List<String> lastMissingPoints = new ArrayList<>();

    private Boolean lastQuizPassed;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FlashbackCandidate {
        private Long pointId;
        private String pointName;
        private String status;
        private Integer box;
        private LocalDate learnedAt;
        private String stickingPoint;
        @Builder.Default
        private List<String> keyMaterial = new ArrayList<>();
        private String userWords;
        private String aiNote;
    }
}
