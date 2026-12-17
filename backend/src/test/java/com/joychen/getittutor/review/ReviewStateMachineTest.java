package com.joychen.getittutor.review;

import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewStateMachineTest {

    private final ReviewStateMachine stateMachine = new ReviewStateMachine();
    private final LocalDate today = LocalDate.of(2026, 12, 17);

    @Test
    void intervalsAreFixedAtOneThreeSevenSixteenThirtyFiveAndNinetyDays() {
        assertThat(stateMachine.intervalDays(1)).isEqualTo(1);
        assertThat(stateMachine.intervalDays(2)).isEqualTo(3);
        assertThat(stateMachine.intervalDays(3)).isEqualTo(7);
        assertThat(stateMachine.intervalDays(4)).isEqualTo(16);
        assertThat(stateMachine.intervalDays(5)).isEqualTo(35);
        assertThat(stateMachine.intervalDays(6)).isEqualTo(90);
        assertThatThrownBy(() -> stateMachine.intervalDays(0)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> stateMachine.intervalDays(7)).isInstanceOf(BusinessException.class);
    }

    @Test
    void unlockAdvancesOnlyFromActiveStageOneToTwoAndTwoToThree() {
        assertThat(stateMachine.unlockNextStage(1, ReviewStateMachine.ITEM_ACTIVE)).isEqualTo(2);
        assertThat(stateMachine.unlockNextStage(2, ReviewStateMachine.ITEM_ACTIVE)).isEqualTo(3);
        assertThatThrownBy(() -> stateMachine.unlockNextStage(3, ReviewStateMachine.ITEM_ACTIVE))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("当前阶段无法继续解锁");
        assertThatThrownBy(() -> stateMachine.unlockNextStage(1, "completed"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("当前阶段无法继续解锁");
        assertThatThrownBy(() -> stateMachine.unlockNextStage(null, ReviewStateMachine.ITEM_ACTIVE))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> stateMachine.unlockNextStage(0, ReviewStateMachine.ITEM_ACTIVE))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void solidPromotesBoxAndUpgradesLearnedOnlyAfterAFullNaturalDay() {
        TutorKnowledgePoint overnight = point("learned", 1, today.minusDays(1));
        ReviewStateMachine.ReviewTransition overnightTransition =
                stateMachine.applyCompletion(overnight, "solid", today, null);
        assertThat(overnightTransition.result()).isEqualTo("solid");
        assertThat(overnightTransition.blocked()).isFalse();
        assertThat(overnight.getStatus()).isEqualTo("mastered");
        assertThat(overnight.getBox()).isEqualTo(2);
        assertThat(overnight.getNextReviewDate()).isEqualTo(today.plusDays(3));
        assertThat(overnight.getLastReviewResult()).isEqualTo("solid");
        assertThat(overnight.getLearnedAt()).isEqualTo(today.minusDays(1));

        TutorKnowledgePoint sameDay = point("learned", 1, today);
        stateMachine.applyCompletion(sameDay, "SOLID", today, null);
        assertThat(sameDay.getStatus()).isEqualTo("learned");
        assertThat(sameDay.getBox()).isEqualTo(2);
        assertThat(sameDay.getNextReviewDate()).isEqualTo(today.plusDays(3));
        assertThat(sameDay.getLearnedAt()).isEqualTo(today);

        TutorKnowledgePoint missingLearnedAt = point("learned", 3, null);
        stateMachine.applyCompletion(missingLearnedAt, "solid", today, null);
        assertThat(missingLearnedAt.getStatus()).isEqualTo("learned");
        assertThat(missingLearnedAt.getBox()).isEqualTo(4);
        assertThat(missingLearnedAt.getNextReviewDate()).isEqualTo(today.plusDays(16));

        TutorKnowledgePoint nearCap = point("learned", 5, today.minusDays(5));
        stateMachine.applyCompletion(nearCap, "solid", today, null);
        assertThat(nearCap.getStatus()).isEqualTo("mastered");
        assertThat(nearCap.getBox()).isEqualTo(6);
        assertThat(nearCap.getNextReviewDate()).isEqualTo(today.plusDays(90));

        LocalDate originalLearnedAt = today.minusDays(40);
        TutorKnowledgePoint capped = point("mastered", 6, originalLearnedAt);
        ReviewStateMachine.ReviewTransition cappedTransition =
                stateMachine.applyCompletion(capped, "solid", today, null);
        assertThat(capped.getStatus()).isEqualTo("mastered");
        assertThat(capped.getBox()).isEqualTo(6);
        assertThat(capped.getNextReviewDate()).isEqualTo(today.plusDays(90));
        assertThat(capped.getLearnedAt()).isEqualTo(originalLearnedAt);
        assertThat(cappedTransition.boxBefore()).isEqualTo(6);
        assertThat(cappedTransition.boxAfter()).isEqualTo(6);
        assertThat(cappedTransition.statusBefore()).isEqualTo("mastered");
        assertThat(cappedTransition.statusAfter()).isEqualTo("mastered");
    }

    @Test
    void rustyDropsOneBoxWithoutGoingBelowOneAndKeepsStatus() {
        TutorKnowledgePoint mastered = point("mastered", 4, today.minusDays(10));
        ReviewStateMachine.ReviewTransition transition =
                stateMachine.applyCompletion(mastered, "rusty", today, null);
        assertThat(transition.result()).isEqualTo("rusty");
        assertThat(mastered.getStatus()).isEqualTo("mastered");
        assertThat(mastered.getBox()).isEqualTo(3);
        assertThat(mastered.getNextReviewDate()).isEqualTo(today.plusDays(7));
        assertThat(mastered.getLastReviewResult()).isEqualTo("rusty");
        assertThat(mastered.getLearnedAt()).isEqualTo(today.minusDays(10));

        TutorKnowledgePoint floor = point("learned", 1, today.minusDays(2));
        stateMachine.applyCompletion(floor, "rusty", today, null);
        assertThat(floor.getStatus()).isEqualTo("learned");
        assertThat(floor.getBox()).isEqualTo(1);
        assertThat(floor.getNextReviewDate()).isEqualTo(today.plusDays(1));

        TutorKnowledgePoint top = point("mastered", 6, today.minusDays(20));
        stateMachine.applyCompletion(top, "rusty", today, null);
        assertThat(top.getStatus()).isEqualTo("mastered");
        assertThat(top.getBox()).isEqualTo(5);
        assertThat(top.getNextReviewDate()).isEqualTo(today.plusDays(35));
    }

    @Test
    void forgottenRetellResetsToBoxOneAndDemotesMasteredBackToLearnedToday() {
        LocalDate oldLearnedAt = today.minusDays(30);
        TutorKnowledgePoint mastered = point("mastered", 5, oldLearnedAt);
        ReviewStateMachine.ReviewTransition transition =
                stateMachine.applyCompletion(mastered, "forgotten", today, "should-be-ignored");
        assertThat(transition.result()).isEqualTo("forgotten");
        assertThat(transition.blocked()).isFalse();
        assertThat(mastered.getStatus()).isEqualTo("learned");
        assertThat(mastered.getBox()).isEqualTo(1);
        assertThat(mastered.getLearnedAt()).isEqualTo(today);
        assertThat(mastered.getNextReviewDate()).isEqualTo(today.plusDays(1));
        assertThat(mastered.getLastReviewResult()).isEqualTo("forgotten");
        assertThat(mastered.getStuckReason()).isNull();

        TutorKnowledgePoint learned = point("learned", 2, oldLearnedAt);
        stateMachine.applyCompletion(learned, "forgotten", today, null);
        assertThat(learned.getStatus()).isEqualTo("learned");
        assertThat(learned.getBox()).isEqualTo(1);
        assertThat(learned.getLearnedAt()).isEqualTo(oldLearnedAt);
        assertThat(learned.getNextReviewDate()).isEqualTo(today.plusDays(1));
    }

    @Test
    void cannotRetellForcesBlockedClearsScheduleAndWritesStuckReason() {
        TutorKnowledgePoint learned = point("learned", 2, today.minusDays(3));
        ReviewStateMachine.ReviewTransition transition =
                stateMachine.applyCompletion(learned, "blocked", today, "  因果链还是串不起来  ");
        assertThat(transition.result()).isEqualTo("forgotten");
        assertThat(transition.blocked()).isTrue();
        assertThat(transition.statusAfter()).isEqualTo("blocked");
        assertThat(transition.nextReviewDate()).isNull();
        assertThat(learned.getStatus()).isEqualTo("blocked");
        assertThat(learned.getBox()).isEqualTo(1);
        assertThat(learned.getNextReviewDate()).isNull();
        assertThat(learned.getLastReviewResult()).isEqualTo("forgotten");
        assertThat(learned.getStuckReason()).isEqualTo("因果链还是串不起来");
        assertThat(learned.getLearnedAt()).isEqualTo(today.minusDays(3));

        TutorKnowledgePoint blankReason = point("mastered", 6, today.minusDays(8));
        stateMachine.applyCompletion(blankReason, "blocked", today, "   ");
        assertThat(blankReason.getStatus()).isEqualTo("blocked");
        assertThat(blankReason.getBox()).isEqualTo(1);
        assertThat(blankReason.getNextReviewDate()).isNull();
        assertThat(blankReason.getStuckReason()).isEqualTo(ReviewStateMachine.DEFAULT_STUCK_REASON);
    }

    @Test
    void unknownOutcomeAndIneligibleStatusDoNotMutateThePoint() {
        TutorKnowledgePoint learned = point("learned", 3, today.minusDays(2));
        assertThatThrownBy(() -> stateMachine.applyCompletion(learned, "guess", today, null))
                .isInstanceOf(BusinessException.class);
        assertThat(learned.getStatus()).isEqualTo("learned");
        assertThat(learned.getBox()).isEqualTo(3);
        assertThat(learned.getNextReviewDate()).isNull();
        assertThat(learned.getLastReviewResult()).isNull();

        TutorKnowledgePoint blocked = point("blocked", 1, today.minusDays(1));
        assertThatThrownBy(() -> stateMachine.applyCompletion(blocked, "solid", today, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已学会或已掌握");
        assertThat(blocked.getStatus()).isEqualTo("blocked");
        assertThat(blocked.getBox()).isEqualTo(1);
    }

    private static TutorKnowledgePoint point(String status, int box, LocalDate learnedAt) {
        return TutorKnowledgePoint.builder()
                .id(1L)
                .status(status)
                .box(box)
                .learnedAt(learnedAt)
                .build();
    }
}
