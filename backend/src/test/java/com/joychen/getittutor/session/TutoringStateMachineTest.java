package com.joychen.getittutor.session;

import com.joychen.getittutor.ai.TutorLlmGateway;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorStudySession;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TutoringStateMachineTest {

    private final TutoringStateMachine stateMachine = new TutoringStateMachine();

    @Test
    void flashbackEligibilityRespectsBox4BoundaryAndThreeDayRule() {
        LocalDate today = LocalDate.of(2026, 12, 17);

        TutorKnowledgePoint eligible = TutorKnowledgePoint.builder()
                .id(1L).box(2).status("learned").learnedAt(today.minusDays(4)).build();
        assertThat(stateMachine.isEligibleForFlashback(eligible, 0.85, today)).isTrue();

        // Box >= 4 must NOT trigger full flashback
        TutorKnowledgePoint box4 = TutorKnowledgePoint.builder()
                .id(2L).box(4).status("mastered").learnedAt(today.minusDays(10)).build();
        assertThat(stateMachine.isEligibleForFlashback(box4, 0.95, today)).isFalse();

        // Less than 3 days since learnedAt must NOT trigger full flashback
        TutorKnowledgePoint recent = TutorKnowledgePoint.builder()
                .id(3L).box(1).status("learned").learnedAt(today.minusDays(2)).build();
        assertThat(stateMachine.isEligibleForFlashback(recent, 0.95, today)).isFalse();
    }

    @Test
    void legalTransitionsAndIllegalPhaseRejections() {
        TutorStudySession session = TutorStudySession.builder()
                .id(10L).phase(TutoringStateMachine.PHASE_FLASHBACK).status(TutoringStateMachine.SESSION_ACTIVE)
                .question("TIME_WAIT").build();
        SessionContextData ctx = SessionContextData.builder()
                .flashbackCandidate(SessionContextData.FlashbackCandidate.builder()
                        .pointId(99L).pointName("TCP TIME_WAIT").stickingPoint("2MSL").build())
                .build();

        // Forgot -> diagnose
        stateMachine.applyFlashbackDecision(session, ctx, "forgot");
        assertThat(session.getPhase()).isEqualTo(TutoringStateMachine.PHASE_DIAGNOSE);
        assertThat(session.getPointId()).isEqualTo(99L);
        assertThat(ctx.isFlashbackForgot()).isTrue();

        // Calling flashback in diagnose must be rejected
        assertThatThrownBy(() -> stateMachine.applyFlashbackDecision(session, ctx, "remembered"))
                .isInstanceOf(BusinessException.class);

        // Calling explain in diagnose must be rejected
        assertThatThrownBy(() -> stateMachine.requireExplainAllowed(session))
                .isInstanceOf(BusinessException.class);

        // Checkpoint -> explain
        TutorKnowledgePoint point = TutorKnowledgePoint.builder().id(99L).status("learned").box(2).build();
        stateMachine.applyCheckpointConfirmed(session, ctx, point, "为什么主动关闭方等 2MSL");
        assertThat(session.getPhase()).isEqualTo(TutoringStateMachine.PHASE_EXPLAIN);
        assertThat(point.getStatus()).isEqualTo(TutoringStateMachine.POINT_IN_PROGRESS);

        // Quiz start -> quiz
        stateMachine.applyQuizStart(session, ctx, "迁移题干", List.of("要点1", "要点2"));
        assertThat(session.getPhase()).isEqualTo(TutoringStateMachine.PHASE_QUIZ);
    }

    @Test
    void sameDayPassCapsAtLearnedWhileOvernightIndependentPassUpgradesToMasteredAndPreservesUserWords() {
        LocalDate today = LocalDate.of(2026, 12, 17);
        String verbatim = "  因为父子进程先共享物理页并设只读，谁写谁触发缺页异常再按4KB复制！ ";

        // Case 1: Same-day new point -> capped at learned, userWords verbatim
        TutorStudySession s1 = TutorStudySession.builder()
                .phase(TutoringStateMachine.PHASE_QUIZ).status(TutoringStateMachine.SESSION_ACTIVE).build();
        SessionContextData ctx1 = SessionContextData.builder().build();
        TutorKnowledgePoint newPoint = TutorKnowledgePoint.builder()
                .id(1L).status(TutoringStateMachine.POINT_IN_PROGRESS).box(1).build();

        TutorLlmGateway.QuizGradeResult passGrade = new TutorLlmGateway.QuizGradeResult(
                true, List.of("页表只读", "缺页复制"), List.of(), "很好", "注意 THP 大页影响", List.of("BGSAVE"), List.of("4KB 页"));

        TutoringStateMachine.QuizOutcome o1 = stateMachine.applyQuizResult(
                s1, ctx1, newPoint, verbatim, "transfer", false, passGrade, today);

        assertThat(o1.passed()).isTrue();
        assertThat(o1.pointStatus()).isEqualTo(TutoringStateMachine.POINT_LEARNED);
        assertThat(o1.evidence()).isEqualTo("transfer_passed");
        assertThat(o1.shouldCreateReviewLog()).isFalse();
        assertThat(newPoint.getUserWords()).isEqualTo(verbatim);
        assertThat(newPoint.getAiNote()).isEqualTo("注意 THP 大页影响");
        assertThat(s1.getStatus()).isEqualTo(TutoringStateMachine.SESSION_COMPLETED);

        // Case 2: Overnight learned point without hints -> upgraded to mastered + review log
        TutorStudySession s2 = TutorStudySession.builder()
                .phase(TutoringStateMachine.PHASE_QUIZ).status(TutoringStateMachine.SESSION_ACTIVE).build();
        SessionContextData ctx2 = SessionContextData.builder().hintUsed(false).build();
        TutorKnowledgePoint oldPoint = TutorKnowledgePoint.builder()
                .id(2L).status(TutoringStateMachine.POINT_LEARNED).learnedAt(today.minusDays(1)).box(1).build();

        TutoringStateMachine.QuizOutcome o2 = stateMachine.applyQuizResult(
                s2, ctx2, oldPoint, verbatim, "transfer", false, passGrade, today);

        assertThat(o2.passed()).isTrue();
        assertThat(o2.pointStatus()).isEqualTo(TutoringStateMachine.POINT_MASTERED);
        assertThat(o2.shouldCreateReviewLog()).isTrue();
        assertThat(oldPoint.getBox()).isEqualTo(2);
    }

    @Test
    void parkAndBlockRecordBreakpointAndStuckMetadata() {
        TutorStudySession s1 = TutorStudySession.builder()
                .phase(TutoringStateMachine.PHASE_EXPLAIN).status(TutoringStateMachine.SESSION_ACTIVE).build();
        SessionContextData ctx1 = SessionContextData.builder().stepIndex(2).build();
        TutorKnowledgePoint p1 = TutorKnowledgePoint.builder().id(1L).status("in_progress").build();

        stateMachine.applyPark(s1, ctx1, p1, "刚讲完快照读与当前读的区别，下一步讲间隙锁区间");
        assertThat(s1.getStatus()).isEqualTo(TutoringStateMachine.SESSION_PARKED);
        assertThat(p1.getStatus()).isEqualTo(TutoringStateMachine.POINT_PARKED);
        assertThat(p1.getBreakpoint()).isEqualTo("刚讲完快照读与当前读的区别，下一步讲间隙锁区间");

        TutorStudySession s2 = TutorStudySession.builder()
                .phase(TutoringStateMachine.PHASE_EXPLAIN).status(TutoringStateMachine.SESSION_ACTIVE).build();
        SessionContextData ctx2 = SessionContextData.builder().build();
        TutorKnowledgePoint p2 = TutorKnowledgePoint.builder().id(2L).status("in_progress").build();

        stateMachine.applyBlock(s2, ctx2, p2, "尚未建立虚拟页与物理页框映射直觉", "TLB 地址转换缓冲");
        assertThat(s2.getStatus()).isEqualTo(TutoringStateMachine.SESSION_BLOCKED);
        assertThat(p2.getStatus()).isEqualTo(TutoringStateMachine.POINT_BLOCKED);
        assertThat(p2.getStuckReason()).isEqualTo("尚未建立虚拟页与物理页框映射直觉");
        assertThat(p2.getBlockedBy()).isEqualTo("TLB 地址转换缓冲");
    }
}
