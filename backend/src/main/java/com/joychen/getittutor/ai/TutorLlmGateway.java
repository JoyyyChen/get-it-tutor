package com.joychen.getittutor.ai;

import com.joychen.getittutor.model.CardBackContent;
import reactor.core.publisher.Flux;

import java.util.List;

public interface TutorLlmGateway {

    DiagnosisMenuResult generateDiagnosisMenu(Long userId, String question, List<String> relatedHints);

    Flux<String> streamExplainStep(ExplainStreamRequest request);

    QuizQuestionResult generateQuizQuestion(Long userId,
                                            String question,
                                            String pointName,
                                            List<String> domains,
                                            String stickingPoint,
                                            List<ChatTurn> history);

    QuizGradeResult gradeQuizAnswer(Long userId,
                                    String pointName,
                                    String quizPrompt,
                                    List<String> rubricPoints,
                                    String userAnswer,
                                    String mode);

    CardDraftResult generateCardDraft(CardDraftRequest request);

    record DiagnosisMenuResult(
            String overview,
            String suggestedPointName,
            List<String> suggestedDomains,
            List<String> options
    ) {
    }

    record QuizQuestionResult(
            String scenarioPrompt,
            List<String> rubricPoints
    ) {
    }

    record QuizGradeResult(
            boolean passed,
            List<String> matchedPoints,
            List<String> missingPoints,
            String feedback,
            String aiNote,
            List<String> signals,
            List<String> keyMaterial
    ) {
    }

    record CardDraftRequest(
            Long userId,
            Long pointId,
            String pointName,
            List<String> domains,
            String evidence,
            String stickingPoint,
            String userWords,
            String aiNote,
            List<String> keyMaterial,
            List<String> signals,
            String sessionQuestion,
            List<ChatTurn> recentConversation
    ) {
    }

    record CardDraftResult(
            String title,
            String front,
            CardBackContent back
    ) {
    }

    record ChatTurn(String role, String content) {
    }

    ReviewGradeResult gradeReviewAnswer(ReviewGradeRequest request);

    String generateReviewWalkthrough(ReviewWalkthroughRequest request);

    /**
     * Structured review grading only. Status, box, and next review date are intentionally absent.
     */
    record ReviewGradeRequest(
            Long userId,
            String pointName,
            int stage,
            String front,
            String standard,
            List<String> causalChain,
            String userAnswer
    ) {
    }

    record ReviewGradeResult(
            boolean passed,
            List<String> matchedPoints,
            List<String> missingPoints,
            String feedback
    ) {
    }

    record ReviewWalkthroughRequest(
            Long userId,
            String pointName,
            String standard,
            List<String> causalChain,
            String misconception,
            String reality
    ) {
    }

    record ReviewWalkthroughDraft(String walkthrough) {
    }

    record ExplainStreamRequest(
            Long userId,
            String question,
            String pointName,
            List<String> domains,
            String selectedStickingPoint,
            int nextStepIndex,
            List<ChatTurn> history,
            String userInput,
            List<String> relatedHints,
            String breakpoint
    ) {
    }
}
