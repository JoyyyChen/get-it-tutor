package com.joychen.getittutor.review;

import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Deterministic Leitner scheduler. The model never writes box, status, or next review date.
 */
@Component
public class ReviewStateMachine {

    public static final int MIN_BOX = 1;
    public static final int MAX_BOX = 6;

    private static final int[] INTERVAL_DAYS = {0, 1, 3, 7, 16, 35, 90};

    public static final String SOLID = "solid";
    public static final String RUSTY = "rusty";
    public static final String FORGOTTEN = "forgotten";
    public static final String BLOCKED = "blocked";

    public static final String LEARNED = "learned";
    public static final String MASTERED = "mastered";
    public static final String STATUS_BLOCKED = "blocked";

    public static final String ITEM_ACTIVE = "active";

    public static final String DEFAULT_STUCK_REASON = "复习时遗忘，三阶重讲后仍无法独立复述";

    public int intervalDays(int box) {
        if (box < MIN_BOX || box > MAX_BOX) {
            throw BusinessException.badRequest("复习盒子必须在 1 到 6 之间");
        }
        return INTERVAL_DAYS[box];
    }

    /**
     * Strict 1 → 2 → 3 unlock. Stage 3, a completed item, or any other stage is rejected.
     */
    public int unlockNextStage(Integer stage, String itemStatus) {
        if (!ITEM_ACTIVE.equals(itemStatus) || stage == null || (stage != 1 && stage != 2)) {
            throw BusinessException.badRequest("当前阶段无法继续解锁");
        }
        return stage + 1;
    }

    public ReviewTransition applyCompletion(TutorKnowledgePoint point,
                                            String outcome,
                                            LocalDate today,
                                            String stuckReason) {
        if (point == null || today == null) {
            throw BusinessException.badRequest("缺少复习结算所需的知识点或日期");
        }
        String statusBefore = point.getStatus();
        if (!LEARNED.equals(statusBefore) && !MASTERED.equals(statusBefore)) {
            throw BusinessException.badRequest("只有已学会或已掌握的知识点才能完成复习");
        }
        int boxBefore = point.getBox() == null ? MIN_BOX : point.getBox();
        String normalized = outcome == null ? "" : outcome.trim().toLowerCase();

        int boxAfter;
        String statusAfter;
        LocalDate nextReviewDate;
        String logResult;
        boolean blocked;

        switch (normalized) {
            case SOLID -> {
                boxAfter = clampBox(boxBefore + 1);
                long daysSinceLearned = point.getLearnedAt() == null
                        ? -1
                        : ChronoUnit.DAYS.between(point.getLearnedAt(), today);
                statusAfter = LEARNED.equals(statusBefore) && daysSinceLearned >= 1
                        ? MASTERED
                        : statusBefore;
                nextReviewDate = today.plusDays(INTERVAL_DAYS[boxAfter]);
                logResult = SOLID;
                blocked = false;
            }
            case RUSTY -> {
                boxAfter = clampBox(boxBefore - 1);
                statusAfter = statusBefore;
                nextReviewDate = today.plusDays(INTERVAL_DAYS[boxAfter]);
                logResult = RUSTY;
                blocked = false;
            }
            case FORGOTTEN -> {
                boxAfter = MIN_BOX;
                statusAfter = LEARNED;
                nextReviewDate = today.plusDays(INTERVAL_DAYS[MIN_BOX]);
                logResult = FORGOTTEN;
                blocked = false;
                if (MASTERED.equals(statusBefore)) {
                    point.setLearnedAt(today);
                }
            }
            case BLOCKED -> {
                boxAfter = MIN_BOX;
                statusAfter = STATUS_BLOCKED;
                nextReviewDate = null;
                logResult = FORGOTTEN;
                blocked = true;
                point.setStuckReason(resolveStuckReason(stuckReason));
            }
            default -> throw BusinessException.badRequest("未知的复习结果");
        }

        point.setBox(boxAfter);
        point.setStatus(statusAfter);
        point.setNextReviewDate(nextReviewDate);
        point.setLastReviewResult(logResult);
        return new ReviewTransition(
                logResult,
                statusBefore,
                statusAfter,
                boxBefore,
                boxAfter,
                nextReviewDate,
                blocked
        );
    }

    private static int clampBox(int box) {
        return Math.min(MAX_BOX, Math.max(MIN_BOX, box));
    }

    private static String resolveStuckReason(String stuckReason) {
        if (stuckReason == null || stuckReason.isBlank()) {
            return DEFAULT_STUCK_REASON;
        }
        return stuckReason.trim();
    }

    public record ReviewTransition(
            String result,
            String statusBefore,
            String statusAfter,
            int boxBefore,
            int boxAfter,
            LocalDate nextReviewDate,
            boolean blocked
    ) {
    }
}
