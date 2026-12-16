package com.joychen.getittutor.session;

import com.joychen.getittutor.ai.TutorLlmGateway;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorStudySession;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Component
public class TutoringStateMachine {

    public static final String PHASE_FLASHBACK = "flashback";
    public static final String PHASE_DIAGNOSE = "diagnose";
    public static final String PHASE_EXPLAIN = "explain";
    public static final String PHASE_QUIZ = "quiz";

    public static final String SESSION_ACTIVE = "active";
    public static final String SESSION_COMPLETED = "completed";
    public static final String SESSION_PARKED = "parked";
    public static final String SESSION_BLOCKED = "blocked";

    public static final String POINT_UNKNOWN = "unknown";
    public static final String POINT_IN_PROGRESS = "in_progress";
    public static final String POINT_LEARNED = "learned";
    public static final String POINT_MASTERED = "mastered";
    public static final String POINT_PARKED = "parked";
    public static final String POINT_BLOCKED = "blocked";

    public static final double FLASHBACK_SIMILARITY_THRESHOLD = 0.45;
    public static final double DEDUP_SIMILARITY_THRESHOLD = 0.40;

    /**
     * 完整闪回条件：高相似 && 盒子 < 4 && 距上次学会/复习满 3 天。
     */
    public boolean isEligibleForFlashback(TutorKnowledgePoint candidate, double similarityScore, LocalDate today) {
        if (candidate == null || similarityScore < FLASHBACK_SIMILARITY_THRESHOLD) {
            return false;
        }
        int box = candidate.getBox() == null ? 1 : candidate.getBox();
        if (box >= 4) {
            return false;
        }
        LocalDate learnedAt = candidate.getLearnedAt();
        if (learnedAt == null) {
            return false;
        }
        long days = ChronoUnit.DAYS.between(learnedAt, today);
        return days >= 3;
    }

    public void applyFlashbackDecision(TutorStudySession session, SessionContextData ctx, String decision) {
        requireActivePhase(session, PHASE_FLASHBACK, "执行闪回决策");
        if (ctx.getFlashbackCandidate() == null || ctx.getFlashbackCandidate().getPointId() == null) {
            throw BusinessException.badRequest("当前会话缺少闪回候选知识点");
        }
        Long candidatePointId = ctx.getFlashbackCandidate().getPointId();
        if ("remembered".equalsIgnoreCase(decision)) {
            session.setPointId(candidatePointId);
            session.setPhase(PHASE_EXPLAIN);
            ctx.setFlashbackForgot(false);
            if (ctx.getSelectedStickingPoint() == null || ctx.getSelectedStickingPoint().isBlank()) {
                String fallback = ctx.getFlashbackCandidate().getStickingPoint();
                ctx.setSelectedStickingPoint(fallback != null && !fallback.isBlank() ? fallback : session.getQuestion());
            }
        } else if ("forgot".equalsIgnoreCase(decision)) {
            session.setPointId(candidatePointId);
            session.setPhase(PHASE_DIAGNOSE);
            ctx.setFlashbackForgot(true);
        } else {
            throw BusinessException.badRequest("非法的闪回决策，仅支持 remembered 或 forgot");
        }
    }

    public void applyCheckpointConfirmed(TutorStudySession session,
                                         SessionContextData ctx,
                                         TutorKnowledgePoint point,
                                         String selectedStickingPoint) {
        requireActivePhase(session, PHASE_DIAGNOSE, "确认卡点");
        if (selectedStickingPoint == null || selectedStickingPoint.isBlank()) {
            throw BusinessException.badRequest("请至少选择一个卡点或填写自定义卡点");
        }
        session.setPointId(point.getId());
        session.setPhase(PHASE_EXPLAIN);
        ctx.setSelectedStickingPoint(selectedStickingPoint.trim());
        ctx.setStepIndex(0);

        point.setStickingPoint(selectedStickingPoint.trim());
        // Preserve mastered status if user did not forget
        boolean keepMastered = POINT_MASTERED.equals(point.getStatus()) && !ctx.isFlashbackForgot();
        if (!keepMastered) {
            point.setStatus(POINT_IN_PROGRESS);
        }
    }

    public void requireExplainAllowed(TutorStudySession session) {
        requireActivePhase(session, PHASE_EXPLAIN, "请求分步讲解");
    }

    public void applyQuizStart(TutorStudySession session,
                               SessionContextData ctx,
                               String quizPrompt,
                               List<String> rubricPoints) {
        requireActivePhase(session, PHASE_EXPLAIN, "进入迁移小测验");
        session.setPhase(PHASE_QUIZ);
        ctx.setQuizPrompt(quizPrompt);
        ctx.setQuizRubric(new ArrayList<>(rubricPoints));
        ctx.setHintUsed(false);
        ctx.setLastQuizPassed(null);
        ctx.setLastFeedback(null);
        ctx.setLastMatchedPoints(new ArrayList<>());
        ctx.setLastMissingPoints(new ArrayList<>());
    }

    public QuizOutcome applyQuizResult(TutorStudySession session,
                                       SessionContextData ctx,
                                       TutorKnowledgePoint point,
                                       String rawUserAnswer,
                                       String mode,
                                       boolean hintRequested,
                                       TutorLlmGateway.QuizGradeResult grade,
                                       LocalDate today) {
        requireActivePhase(session, PHASE_QUIZ, "提交小测验作答");
        if (rawUserAnswer == null || rawUserAnswer.isBlank()) {
            throw BusinessException.badRequest("作答内容不能为空");
        }
        if (hintRequested) {
            ctx.setHintUsed(true);
        }

        ctx.setLastFeedback(grade.feedback());
        ctx.setLastMatchedPoints(new ArrayList<>(grade.matchedPoints()));
        ctx.setLastMissingPoints(new ArrayList<>(grade.missingPoints()));
        ctx.setLastQuizPassed(grade.passed());

        if (!grade.passed()) {
            // Subsequent retry after seeing counter-example feedback counts as hint-assisted
            ctx.setHintUsed(true);
            return new QuizOutcome(false, point.getStatus(), point.getEvidence(), false);
        }

        // Preserve user's exact original words verbatim
        point.setUserWords(rawUserAnswer);
        if (grade.aiNote() != null && !grade.aiNote().isBlank()) {
            point.setAiNote(grade.aiNote());
        }
        point.setBreakpoint(null);
        point.setStuckReason(null);
        point.setBlockedBy(null);

        boolean createReviewLog = false;
        String normalizedMode = mode == null ? "transfer" : mode.trim().toLowerCase();

        if ("retell".equals(normalizedMode)) {
            point.setStatus(POINT_LEARNED);
            point.setEvidence("retold");
            point.setLearnedAt(today);
            point.setNextReviewDate(today.plusDays(1));
        } else {
            boolean overnightIndependent = POINT_LEARNED.equals(point.getStatus())
                    && point.getLearnedAt() != null
                    && ChronoUnit.DAYS.between(point.getLearnedAt(), today) >= 1
                    && !ctx.isHintUsed();

            if (overnightIndependent) {
                point.setStatus(POINT_MASTERED);
                point.setEvidence("transfer_passed");
                int nextBox = Math.min(6, Math.max(2, (point.getBox() == null ? 1 : point.getBox()) + 1));
                point.setBox(nextBox);
                point.setNextReviewDate(today.plusDays(3));
                point.setLastReviewResult("solid");
                createReviewLog = true;
            } else {
                point.setStatus(POINT_LEARNED);
                point.setEvidence(ctx.isHintUsed() ? "transfer_hinted" : "transfer_passed");
                point.setLearnedAt(today);
                point.setNextReviewDate(today.plusDays(1));
            }
        }

        session.setStatus(SESSION_COMPLETED);
        return new QuizOutcome(true, point.getStatus(), point.getEvidence(), createReviewLog);
    }

    public void applyPark(TutorStudySession session,
                          SessionContextData ctx,
                          TutorKnowledgePoint point,
                          String breakpoint) {
        if (!SESSION_ACTIVE.equals(session.getStatus())) {
            throw BusinessException.badRequest("当前会话已结束或非进行中，无法搁置");
        }
        String resolvedBreakpoint = (breakpoint == null || breakpoint.isBlank())
                ? "停留在 " + session.getPhase() + " 阶段第 " + ctx.getStepIndex() + " 步"
                : breakpoint.trim();
        session.setStatus(SESSION_PARKED);
        ctx.setBreakpoint(resolvedBreakpoint);
        if (point != null) {
            point.setStatus(POINT_PARKED);
            point.setBreakpoint(resolvedBreakpoint);
        }
    }

    public void applyBlock(TutorStudySession session,
                           SessionContextData ctx,
                           TutorKnowledgePoint point,
                           String stuckReason,
                           String blockedBy) {
        if (!SESSION_ACTIVE.equals(session.getStatus())) {
            throw BusinessException.badRequest("当前会话非进行中，无法标记前置卡住");
        }
        if (!PHASE_EXPLAIN.equals(session.getPhase()) && !PHASE_QUIZ.equals(session.getPhase())) {
            throw BusinessException.badRequest("仅可在分步拆解或小测验阶段触发前置断层熔断");
        }
        if (stuckReason == null || stuckReason.isBlank() || blockedBy == null || blockedBy.isBlank()) {
            throw BusinessException.badRequest("请填写卡住原因(stuckReason)与所缺前置概念(blockedBy)");
        }
        session.setStatus(SESSION_BLOCKED);
        if (point != null) {
            point.setStatus(POINT_BLOCKED);
            point.setStuckReason(stuckReason.trim());
            point.setBlockedBy(blockedBy.trim());
        }
    }

    private void requireActivePhase(TutorStudySession session, String expectedPhase, String actionLabel) {
        if (!SESSION_ACTIVE.equals(session.getStatus())) {
            throw BusinessException.badRequest("当前会话状态为 " + session.getStatus() + "，不允许" + actionLabel);
        }
        if (!expectedPhase.equals(session.getPhase())) {
            throw BusinessException.badRequest("当前阶段为 " + session.getPhase() + "，不允许" + actionLabel + "（要求阶段：" + expectedPhase + "）");
        }
    }

    public record QuizOutcome(boolean passed, String pointStatus, String evidence, boolean shouldCreateReviewLog) {
    }
}
