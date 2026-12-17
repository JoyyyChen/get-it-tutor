package com.joychen.getittutor.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.ai.StubTutorLlmGateway;
import com.joychen.getittutor.ai.TutorLlmGateway;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.review.ReviewRequests;
import com.joychen.getittutor.dto.review.ReviewResponses;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorReviewItem;
import com.joychen.getittutor.entity.TutorReviewLog;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorReviewItemMapper;
import com.joychen.getittutor.mapper.TutorReviewLogMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.review.ReviewStateMachine;
import com.joychen.getittutor.vector.InMemoryKnowledgeVectorGateway;
import com.joychen.getittutor.model.CardBackContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class ReviewServiceTest {

    private static final String SECRET = "SECRET_BACK_STANDARD_DO_NOT_LEAK";

    @Autowired
    private ReviewService reviewService;

    @Autowired
    private GuestSeedDataFactory guestSeedDataFactory;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorKnowledgePointMapper knowledgePointMapper;

    @Autowired
    private TutorReviewCardMapper reviewCardMapper;

    @Autowired
    private TutorReviewItemMapper reviewItemMapper;

    @Autowired
    private TutorReviewLogMapper reviewLogMapper;

    @Autowired
    private StubTutorLlmGateway stubTutorLlmGateway;

    @Autowired
    private InMemoryKnowledgeVectorGateway knowledgeVectorGateway;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final LocalDate today = LocalDate.now();

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        stubTutorLlmGateway.reset();
        knowledgeVectorGateway.clearAll();
    }

    @Test
    void boardSeparatesUrgentDueAndDomainCountsWithoutCountingFutureCardsTwice() {
        TutorUser user = createUser("review_board");
        TutorReviewCard c1 = card(user, point(user, "C1", "learned", List.of("database"), 2,
                today.minusDays(1), "solid", today.minusDays(3)), "c1", "数据库场景");
        TutorReviewCard c2 = card(user, point(user, "C2", "mastered", List.of("network"), 3,
                today, "rusty", today.minusDays(10)), "c2", "网络场景");
        TutorReviewCard c3 = card(user, point(user, "C3", "mastered", List.of("systems"), 4,
                today, "solid", today.minusDays(20)), "c3", "系统场景");
        TutorReviewCard c4 = card(user, point(user, "C4", "mastered", List.of("systems"), 5,
                today.plusDays(10), "solid", today.minusDays(30)), "c4", "未到期场景");
        TutorKnowledgePoint forgotten = point(user, "遗忘巩固", "mastered", List.of("tooling"), 1,
                today, "forgotten", today.minusDays(8));
        TutorReviewCard forgottenCard = card(user, forgotten, "forgotten", "工具场景");
        point(user, "进行中", "in_progress", List.of("code"), 1, null, null, null);
        point(user, "已搁置", "parked", List.of("database"), 1, null, null, null);
        point(user, "已卡住", "blocked", List.of("systems"), 1, null, null, null);

        ReviewResponses.BoardResponse board = reviewService.getReviewBoard(user.getId(), null, null);

        assertThat(board.getDueTodayCount()).isEqualTo(4);
        assertThat(board.getFilteredDueCount()).isEqualTo(4);
        assertThat(board.getUrgent()).extracting(ReviewResponses.BoardCardDto::getCardId)
                .containsExactly(c1.getId(), forgottenCard.getId(), c2.getId());
        assertThat(board.getDue()).extracting(ReviewResponses.BoardCardDto::getCardId)
                .containsExactly(c3.getId());
        assertThat(board.getUrgent()).extracting(ReviewResponses.BoardCardDto::getCardId)
                .doesNotContain(c4.getId());
        assertThat(board.getDue()).extracting(ReviewResponses.BoardCardDto::getCardId)
                .doesNotContain(c4.getId());

        Map<String, ReviewResponses.DomainSummaryDto> domains = domainMap(board);
        assertThat(domains.get("database").getDueCount()).isEqualTo(1);
        assertThat(domains.get("database").getUrgentCount()).isEqualTo(1);
        assertThat(domains.get("network").getDueCount()).isEqualTo(1);
        assertThat(domains.get("network").getUrgentCount()).isEqualTo(1);
        assertThat(domains.get("systems").getDueCount()).isEqualTo(1);
        assertThat(domains.get("systems").getUrgentCount()).isZero();
        assertThat(domains.get("tooling").getDueCount()).isEqualTo(1);
        assertThat(domains.get("tooling").getUrgentCount()).isEqualTo(1);
        assertThat(domains.get("code").getDueCount()).isZero();
        assertThat(domains.get("dsa").getDueCount()).isZero();
        assertThat(board.getByDomain()).extracting(ReviewResponses.DomainSummaryDto::getDomain)
                .containsExactly("code", "dsa", "systems", "network", "database", "tooling");

        assertThat(board.getUnfinishedPoints().getCount()).isEqualTo(3);
        assertThat(board.getUnfinishedPoints().getPoints()).extracting(ReviewResponses.PointBriefDto::getStatus)
                .containsExactlyInAnyOrder("in_progress", "parked", "blocked");
        assertThat(board.getUncardedDuePoints()).isEmpty();
    }

    @Test
    void nullReviewDateIsDueAndMultiDomainCardIsCountedOncePerDomain() {
        TutorUser user = createUser("review_edges");
        TutorKnowledgePoint nullDate = point(user, "空日期", "learned", List.of("code"), 4,
                null, "solid", today.minusDays(2));
        TutorReviewCard nullCard = card(user, nullDate, "null-date", "空日期场景");
        TutorKnowledgePoint yesterday = point(user, "昨天", "learned", List.of("network", "database"), 1,
                today.minusDays(1), "solid", today.minusDays(4));
        TutorReviewCard yesterdayCard = card(user, yesterday, "yesterday", "跨领域场景");
        card(user, point(user, "同日高盒", "learned", List.of("dsa"), 3,
                today, "solid", today.minusDays(1)), "high-box", "高盒");
        card(user, point(user, "同日低盒", "learned", List.of("dsa"), 1,
                today, "solid", today.minusDays(1)), "low-box", "低盒");

        ReviewResponses.BoardResponse board = reviewService.getReviewBoard(user.getId(), null, null);

        assertThat(board.getDueTodayCount()).isEqualTo(4);
        assertThat(board.getUrgent()).extracting(ReviewResponses.BoardCardDto::getCardId)
                .startsWith(nullCard.getId(), yesterdayCard.getId());
        assertThat(board.getUrgent()).extracting(ReviewResponses.BoardCardDto::getTitle)
                .containsSubsequence("低盒", "高盒");
        Map<String, ReviewResponses.DomainSummaryDto> domains = domainMap(board);
        assertThat(domains.get("network").getDueCount()).isEqualTo(1);
        assertThat(domains.get("database").getDueCount()).isEqualTo(1);
        assertThat(domains.get("dsa").getDueCount()).isEqualTo(2);
        assertThat(board.getDueTodayCount()).isEqualTo(4);
    }

    @Test
    void domainAndKeywordFiltersKeepUncardedPointsOutOfTheReviewQueue() {
        TutorUser user = createUser("review_filter");
        TutorReviewCard networkCard = card(user, point(user, "TCP TIME_WAIT", "learned", List.of("network"), 2,
                today, "rusty", today.minusDays(3)), "tcp", "TIME_WAIT 端口耗尽");
        card(user, point(user, "回表", "mastered", List.of("database"), 4,
                today, "solid", today.minusDays(9)), "bplus", "覆盖索引");
        TutorKnowledgePoint uncarded = point(user, "未制卡的拥塞控制", "learned", List.of("network"), 1,
                today.minusDays(1), null, today.minusDays(1));
        point(user, "未制卡的页表", "learned", List.of("systems"), 1,
                today.minusDays(1), null, today.minusDays(2));

        ReviewResponses.BoardResponse filtered = reviewService.getReviewBoard(user.getId(), "network", null);

        assertThat(filtered.getDueTodayCount()).isEqualTo(2);
        assertThat(filtered.getFilteredDueCount()).isEqualTo(1);
        assertThat(filtered.getUrgent()).extracting(ReviewResponses.BoardCardDto::getCardId)
                .containsExactly(networkCard.getId());
        assertThat(filtered.getDue()).isEmpty();
        assertThat(filtered.getUncardedDuePoints()).extracting(ReviewResponses.PointBriefDto::getPointId)
                .containsExactly(uncarded.getId());
        assertThat(filtered.getUrgent()).extracting(ReviewResponses.BoardCardDto::getPointId)
                .doesNotContain(uncarded.getId());

        ReviewResponses.BoardResponse byKeyword = reviewService.getReviewBoard(user.getId(), null, "time_wait");
        assertThat(byKeyword.getFilteredDueCount()).isEqualTo(1);
        assertThat(byKeyword.getUrgent()).extracting(ReviewResponses.BoardCardDto::getCardId)
                .containsExactly(networkCard.getId());
        assertThat(byKeyword.getDueTodayCount()).isEqualTo(2);
    }

    @Test
    void guestSeedBoardStartsWithTwoUrgentCardsAndFourDomains() {
        TutorUser guest = createUser("guest_seed");
        List<TutorKnowledgePoint> points = guestSeedDataFactory.buildSeedKnowledgePoints(guest.getId());
        for (TutorKnowledgePoint point : points) {
            knowledgePointMapper.insert(point);
        }
        for (TutorReviewCard card : guestSeedDataFactory.buildSeedReviewCards(guest.getId(), points)) {
            reviewCardMapper.insert(card);
        }

        ReviewResponses.BoardResponse board = reviewService.getReviewBoard(guest.getId(), null, null);

        assertThat(board.getDueTodayCount()).isEqualTo(2);
        assertThat(board.getUrgent()).extracting(ReviewResponses.BoardCardDto::getPointName)
                .containsExactly("B+ 树索引与回表查询", "TCP TIME_WAIT 与四次挥手");
        assertThat(board.getDue()).isEmpty();
        assertThat(board.getUncardedDuePoints()).isEmpty();
        assertThat(board.getUnfinishedPoints().getCount()).isEqualTo(2);
        Map<String, ReviewResponses.DomainSummaryDto> domains = domainMap(board);
        assertThat(domains.values().stream().filter(item -> item.getDueCount() > 0)).hasSize(4);
        assertThat(domains.get("network").getDueCount()).isEqualTo(1);
        assertThat(domains.get("systems").getDueCount()).isEqualTo(1);
        assertThat(domains.get("database").getDueCount()).isEqualTo(1);
        assertThat(domains.get("dsa").getDueCount()).isEqualTo(1);
        assertThat(domains.get("code").getDueCount()).isZero();
        assertThat(domains.get("tooling").getDueCount()).isZero();
    }

    @Test
    void startReviewReturnsStageOneWithoutAnyBackFieldsAndCanReviewEarly() throws Exception {
        TutorUser user = createUser("review_start");
        TutorKnowledgePoint learned = secretPoint(user, "learned");
        TutorReviewCard card = secretCard(user, learned, "secret-card");
        TutorKnowledgePoint future = point(user, "未来掌握", "mastered", List.of("systems"), 4,
                today.plusDays(10), "solid", today.minusDays(12));
        TutorReviewCard futureCard = card(user, future, "future", "提前巩固");

        ReviewResponses.StartResponse started = reviewService.startReview(user.getId(),
                ReviewRequests.StartRequest.builder().cardIds(List.of(card.getId(), futureCard.getId())).build());

        assertThat(started.getItems()).hasSize(2);
        ReviewResponses.ReviewItemDto first = started.getItems().get(0);
        assertThat(first.getStage()).isEqualTo(1);
        assertThat(first.getStatus()).isEqualTo("active");
        assertThat(first.getFront()).isEqualTo("只看这道场景题");
        assertThat(first.getTitle()).isEqualTo("正面标题");
        assertThat(first.getPointName()).isEqualTo(learned.getName());
        assertThat(first.getDomains()).containsExactly("database");
        assertThat(first.getBox()).isEqualTo(1);
        assertThat(first.getStage2Hint()).isNull();
        assertThat(first.getFullBack()).isNull();
        assertThat(first.getWalkthrough()).isNull();
        assertThat(objectMapper.writeValueAsString(first)).doesNotContain(SECRET);
        assertThat(started.getItems().get(1).getStage()).isEqualTo(1);
        assertThat(started.getItems().get(1).getCardId()).isEqualTo(futureCard.getId());
        assertThat(knowledgePointMapper.selectById(future.getId()).getNextReviewDate()).isEqualTo(today.plusDays(10));
        assertThat(itemCount(user.getId())).isEqualTo(2);

        ReviewResponses.BoardResponse board = reviewService.getReviewBoard(user.getId(), null, null);
        assertThat(board.getActiveItems()).extracting(ReviewResponses.ReviewItemDto::getId)
                .contains(first.getId());
        assertThat(objectMapper.writeValueAsString(board)).doesNotContain(SECRET);
    }

    @Test
    void startingAnActiveItemRestoresItsStageAndSecondStageStillHidesTheBack() throws Exception {
        TutorUser user = createUser("review_resume");
        TutorKnowledgePoint point = secretPoint(user, "learned");
        point.setStickingPoint("卡点兜底文案");
        knowledgePointMapper.updateById(point);
        TutorReviewCard card = secretCard(user, point, "resume-card");
        TutorReviewItem existing = insertItem(user.getId(), point.getId(), card.getId(), 2, "WALKTHROUGH_" + SECRET);

        ReviewResponses.StartResponse resumed = reviewService.startReview(user.getId(),
                ReviewRequests.StartRequest.builder().cardIds(List.of(card.getId(), card.getId())).build());

        assertThat(resumed.getItems()).hasSize(1);
        ReviewResponses.ReviewItemDto item = resumed.getItems().get(0);
        assertThat(item.getId()).isEqualTo(existing.getId());
        assertThat(item.getStage()).isEqualTo(2);
        assertThat(item.getStage2Hint()).isNotNull();
        assertThat(item.getStage2Hint().getDiagram()).contains("flowchart");
        assertThat(item.getStage2Hint().getMisconception()).isEqualTo(SECRET);
        assertThat(item.getFullBack()).isNull();
        assertThat(item.getWalkthrough()).isNull();
        assertThat(objectMapper.writeValueAsString(item)).doesNotContain("WALKTHROUGH_" + SECRET);
        assertThat(itemCount(user.getId())).isEqualTo(1);

        ReviewResponses.ReviewItemDto loaded = reviewService.getReviewItem(user.getId(), existing.getId());
        assertThat(loaded.getStage()).isEqualTo(2);
        assertThat(loaded.getFullBack()).isNull();
    }

    @Test
    void stageTwoUsesStickingPointWhenMisconceptionIsBlankAndStageThreeReadsLiveWords() {
        TutorUser user = createUser("review_live");
        TutorKnowledgePoint point = secretPoint(user, "mastered");
        point.setStickingPoint("索引叶子并不等于整行");
        point.setUserWords("最初原话");
        point.setAiNote("最初纠正");
        knowledgePointMapper.updateById(point);
        TutorReviewCard blankMisconception = reviewCardMapper.selectById(
                secretCard(user, point, "live-card").getId());
        CardBackContent back = CardBackContent.fromJson(objectMapper, blankMisconception.getBackJson());
        back.setMisconception("   ");
        blankMisconception.setBackJson(back.toJson(objectMapper));
        reviewCardMapper.updateById(blankMisconception);

        TutorReviewItem stageTwo = insertItem(user.getId(), point.getId(), blankMisconception.getId(), 2, null);
        ReviewResponses.ReviewItemDto hint = reviewService.getReviewItem(user.getId(), stageTwo.getId());
        assertThat(hint.getStage2Hint().getMisconception()).isEqualTo("索引叶子并不等于整行");
        assertThat(hint.getStage2Hint().getDiagram()).contains("flowchart");
        assertThat(hint.getFullBack()).isNull();

        TutorReviewItem stageThree = insertItem(user.getId(), point.getId(), blankMisconception.getId(), 3, "请复述因果链");
        ReviewResponses.ReviewItemDto firstRead = reviewService.getReviewItem(user.getId(), stageThree.getId());
        assertThat(firstRead.getFullBack().getUserWords()).isEqualTo("最初原话");
        assertThat(firstRead.getFullBack().getAiNote()).isEqualTo("最初纠正");
        assertThat(firstRead.getFullBack().getMisconception()).isEmpty();
        assertThat(firstRead.getFullBack().getStandard()).isEqualTo(SECRET);
        assertThat(firstRead.getWalkthrough()).isEqualTo("请复述因果链");

        point.setUserWords("刚刚更新的原话");
        point.setAiNote("刚刚更新的纠正");
        knowledgePointMapper.updateById(point);
        ReviewResponses.ReviewItemDto secondRead = reviewService.getReviewItem(user.getId(), stageThree.getId());
        assertThat(secondRead.getFullBack().getUserWords()).isEqualTo("刚刚更新的原话");
        assertThat(secondRead.getFullBack().getAiNote()).isEqualTo("刚刚更新的纠正");
    }

    @Test
    void illegalStartRequestsCreateNothing() {
        TutorUser owner = createUser("review_owner");
        TutorUser other = createUser("review_other");
        TutorReviewCard owned = card(owner, point(owner, "已学会", "learned", List.of("code"), 1,
                today, "solid", today.minusDays(2)), "owned", "合法卡");
        TutorReviewCard blocked = card(owner, point(owner, "卡住", "blocked", List.of("code"), 1,
                null, null, null), "blocked", "卡住卡");
        TutorReviewCard parked = card(owner, point(owner, "搁置", "parked", List.of("code"), 1,
                null, null, null), "parked", "搁置卡");
        TutorReviewCard foreign = card(other, point(other, "别人的卡", "learned", List.of("network"), 1,
                today, "solid", today), "foreign", "他人卡片");

        assertStartRejected(owner.getId(), null, HttpStatus.BAD_REQUEST, "1 到 20");
        assertStartRejected(owner.getId(), List.of(), HttpStatus.BAD_REQUEST, "1 到 20");
        assertStartRejected(owner.getId(), tooManyIds(), HttpStatus.BAD_REQUEST, "1 到 20");
        assertStartRejected(owner.getId(), List.of(9_999_999L), HttpStatus.NOT_FOUND, "卡片不存在");
        assertStartRejected(owner.getId(), List.of(foreign.getId()), HttpStatus.NOT_FOUND, "卡片不存在");
        assertStartRejected(owner.getId(), List.of(blocked.getId()), HttpStatus.BAD_REQUEST, "尚未学会");
        assertStartRejected(owner.getId(), List.of(parked.getId()), HttpStatus.BAD_REQUEST, "尚未掌握");
        assertStartRejected(owner.getId(), List.of(owned.getId(), 9_999_999L), HttpStatus.NOT_FOUND, "卡片不存在");

        assertThat(itemCount(owner.getId())).isZero();
        assertThat(itemCount(other.getId())).isZero();

        TutorReviewItem foreignItem = insertItem(other.getId(), foreign.getPrimaryPointId(), foreign.getId(), 1, null);
        assertThatThrownBy(() -> reviewService.unlockNextStage(owner.getId(), foreignItem.getId()))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(reviewItemMapper.selectById(foreignItem.getId()).getStage()).isEqualTo(1);
        assertThatThrownBy(() -> reviewService.getReviewItem(other.getId(), 9_999_999L))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getMessage()).contains("复习项不存在");
                });
    }

    @Test
    void solidRustyForgottenAndBlockedOutcomesAreSavedImmediately() {
        TutorUser user = createUser("review_outcomes");
        TutorUser other = createUser("review_outcomes_other");

        TutorKnowledgePoint overnight = point(user, "隔天学会", "learned", List.of("database"), 1,
                today, "solid", today.minusDays(1));
        TutorReviewCard overnightCard = card(user, overnight, "overnight", "隔天卡");
        TutorReviewItem overnightItem = insertItem(user.getId(), overnight.getId(), overnightCard.getId(), 1, null);
        reviewLogMapper.insert(TutorReviewLog.builder()
                .userId(user.getId())
                .pointId(overnight.getId())
                .result("solid")
                .via("session")
                .note("旧会话日志")
                .reviewedAt(OffsetDateTime.now().minusHours(2))
                .build());
        stubTutorLlmGateway.setNextReviewGrade(passGrade());
        ReviewResponses.SubmitResponse solid = reviewService.submitReviewAnswer(user.getId(), overnightItem.getId(),
                ReviewRequests.SubmitRequest.builder().answer("覆盖了核心因果").build());
        TutorKnowledgePoint solidPoint = knowledgePointMapper.selectById(overnight.getId());
        assertThat(solid.isCompleted()).isTrue();
        assertThat(solid.getResult()).isEqualTo("solid");
        assertThat(solid.isBlocked()).isFalse();
        assertThat(solid.getItem().getStatus()).isEqualTo("completed");
        assertThat(solid.getItem().getFullBack()).isNotNull();
        assertThat(solid.getItem().getFullBack().getStandard()).isEqualTo("标准说法");
        assertThat(solidPoint.getStatus()).isEqualTo("mastered");
        assertThat(solidPoint.getBox()).isEqualTo(2);
        assertThat(solidPoint.getNextReviewDate()).isEqualTo(today.plusDays(3));
        assertThat(solidPoint.getLastReviewResult()).isEqualTo("solid");
        assertThat(solidPoint.getLearnedAt()).isEqualTo(today.minusDays(1));
        assertThat(knowledgeVectorGateway.countPersonalPoints(user.getId())).isEqualTo(1);
        ReviewResponses.ReviewLogDto reviewLog = reviewService.listReviewLogs(user.getId(), null).getLogs().get(0);
        assertThat(reviewLog.getResult()).isEqualTo("solid");
        assertThat(reviewLog.getVia()).isEqualTo("review");
        assertThat(reviewLog.getPointName()).isEqualTo("隔天学会");
        assertThat(reviewLog.getBoxBefore()).isEqualTo(1);
        assertThat(reviewLog.getBoxAfter()).isEqualTo(2);
        assertThat(reviewLog.getStatusBefore()).isEqualTo("learned");
        assertThat(reviewLog.getStatusAfter()).isEqualTo("mastered");
        assertThat(reviewLog.getStageReached()).isEqualTo(1);
        assertThat(reviewService.listReviewLogs(user.getId(), 1).getLogs()).hasSize(1);
        assertThat(reviewService.listReviewLogs(user.getId(), null).getLogs()).extracting(ReviewResponses.ReviewLogDto::getVia)
                .containsExactly("review", "session");
        assertThat(reviewService.listReviewLogs(other.getId(), null).getLogs()).isEmpty();
        stubTutorLlmGateway.setThrowParseError(true);
        assertThatThrownBy(() -> reviewService.submitReviewAnswer(user.getId(), overnightItem.getId(),
                ReviewRequests.SubmitRequest.builder().answer("再答一次").build()))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getMessage()).contains("已完成");
                });
        assertThat(logCount(user.getId(), "review")).isEqualTo(1);
        assertThat(knowledgePointMapper.selectById(overnight.getId()).getBox()).isEqualTo(2);

        stubTutorLlmGateway.reset();
        TutorKnowledgePoint sameDay = point(user, "当天学会", "learned", List.of("code"), 1,
                today, null, today);
        TutorReviewItem sameDayItem = insertItem(user.getId(), sameDay.getId(),
                card(user, sameDay, "same-day", "当天卡").getId(), 1, null);
        stubTutorLlmGateway.setNextReviewGrade(passGrade());
        reviewService.submitReviewAnswer(user.getId(), sameDayItem.getId(),
                ReviewRequests.SubmitRequest.builder().answer("当天答对").build());
        TutorKnowledgePoint sameDaySaved = knowledgePointMapper.selectById(sameDay.getId());
        assertThat(sameDaySaved.getStatus()).isEqualTo("learned");
        assertThat(sameDaySaved.getBox()).isEqualTo(2);
        assertThat(sameDaySaved.getNextReviewDate()).isEqualTo(today.plusDays(3));
        assertThat(sameDaySaved.getLearnedAt()).isEqualTo(today);

        stubTutorLlmGateway.reset();
        LocalDate oldLearnedAt = today.minusDays(20);
        TutorKnowledgePoint rustyPoint = point(user, "看提示", "mastered", List.of("systems"), 4,
                today, "solid", oldLearnedAt);
        TutorReviewItem rustyItem = insertItem(user.getId(), rustyPoint.getId(),
                card(user, rustyPoint, "rusty", "提示卡").getId(), 2, null);
        stubTutorLlmGateway.setNextReviewGrade(passGrade());
        ReviewResponses.SubmitResponse rusty = reviewService.submitReviewAnswer(user.getId(), rustyItem.getId(),
                ReviewRequests.SubmitRequest.builder().answer("看了图才想起").build());
        TutorKnowledgePoint rustySaved = knowledgePointMapper.selectById(rustyPoint.getId());
        assertThat(rusty.getResult()).isEqualTo("rusty");
        assertThat(rusty.getItem().getFullBack()).isNotNull();
        assertThat(rustySaved.getStatus()).isEqualTo("mastered");
        assertThat(rustySaved.getBox()).isEqualTo(3);
        assertThat(rustySaved.getNextReviewDate()).isEqualTo(today.plusDays(7));
        assertThat(rustySaved.getLastReviewResult()).isEqualTo("rusty");
        assertThat(rustySaved.getLearnedAt()).isEqualTo(oldLearnedAt);

        stubTutorLlmGateway.reset();
        TutorKnowledgePoint forgottenPoint = point(user, "重讲后记住", "mastered", List.of("network"), 5,
                today, "solid", oldLearnedAt);
        TutorReviewItem forgottenItem = insertItem(user.getId(), forgottenPoint.getId(),
                card(user, forgottenPoint, "forgotten", "重讲卡").getId(), 3, "请复述");
        stubTutorLlmGateway.setNextReviewGrade(passGrade());
        ReviewResponses.SubmitResponse forgotten = reviewService.submitReviewAnswer(user.getId(), forgottenItem.getId(),
                ReviewRequests.SubmitRequest.builder().answer("我能复述因果链").build());
        TutorKnowledgePoint forgottenSaved = knowledgePointMapper.selectById(forgottenPoint.getId());
        assertThat(forgotten.getResult()).isEqualTo("forgotten");
        assertThat(forgotten.isBlocked()).isFalse();
        assertThat(forgottenSaved.getStatus()).isEqualTo("learned");
        assertThat(forgottenSaved.getBox()).isEqualTo(1);
        assertThat(forgottenSaved.getLearnedAt()).isEqualTo(today);
        assertThat(forgottenSaved.getNextReviewDate()).isEqualTo(today.plusDays(1));
        assertThat(forgottenSaved.getLastReviewResult()).isEqualTo("forgotten");

        stubTutorLlmGateway.reset();
        TutorKnowledgePoint blockedPoint = point(user, "重讲后仍忘", "learned", List.of("dsa"), 2,
                today, "solid", today.minusDays(3));
        TutorReviewItem blockedItem = insertItem(user.getId(), blockedPoint.getId(),
                card(user, blockedPoint, "blocked", "卡住卡").getId(), 3, "请复述");
        stubTutorLlmGateway.setNextReviewGrade(failGrade());
        ReviewResponses.SubmitResponse blocked = reviewService.submitReviewAnswer(user.getId(), blockedItem.getId(),
                ReviewRequests.SubmitRequest.builder().answer("我还是说不清").build());
        TutorKnowledgePoint blockedSaved = knowledgePointMapper.selectById(blockedPoint.getId());
        assertThat(blocked.isCompleted()).isTrue();
        assertThat(blocked.getResult()).isEqualTo("blocked");
        assertThat(blocked.isBlocked()).isTrue();
        assertThat(blockedSaved.getStatus()).isEqualTo("blocked");
        assertThat(blockedSaved.getBox()).isEqualTo(1);
        assertThat(blockedSaved.getNextReviewDate()).isNull();
        assertThat(blockedSaved.getLastReviewResult()).isEqualTo("forgotten");
        assertThat(blockedSaved.getStuckReason()).isEqualTo(ReviewStateMachine.DEFAULT_STUCK_REASON);
        assertThat(blockedSaved.getLearnedAt()).isEqualTo(today.minusDays(3));
        TutorReviewLog blockedLog = latestLog(user.getId(), blockedPoint.getId());
        assertThat(blockedLog.getResult()).isEqualTo("forgotten");
        assertThat(blockedLog.getVia()).isEqualTo("review");
        assertThat(blockedLog.getStatusAfter()).isEqualTo("blocked");
        assertThat(blockedLog.getNote()).contains("blocked");
    }

    @Test
    void missedAnswersStayOnTheCurrentStageAndBlankOrRepeatSubmitsAreRejected() {
        TutorUser user = createUser("review_miss");
        TutorKnowledgePoint stageOne = point(user, "一阶答偏", "learned", List.of("code"), 2,
                today, "solid", today.minusDays(4));
        TutorReviewCard stageOneCard = secretCard(user, stageOne, "miss-1");
        TutorReviewItem stageOneItem = insertItem(user.getId(), stageOne.getId(), stageOneCard.getId(), 1, null);
        stubTutorLlmGateway.setNextReviewGrade(failGrade());
        ReviewResponses.SubmitResponse missed = reviewService.submitReviewAnswer(user.getId(), stageOneItem.getId(),
                ReviewRequests.SubmitRequest.builder().answer("只说到了一半").build());
        assertThat(missed.isCompleted()).isFalse();
        assertThat(missed.getResult()).isNull();
        assertThat(missed.getItem().getStage()).isEqualTo(1);
        assertThat(missed.getItem().getFullBack()).isNull();
        assertThat(missed.getItem().getStage2Hint()).isNull();
        assertThat(missed.getItem().getFeedback().getMissingPoints()).containsExactly("结果没说完");
        assertThat(missed.getItem().getFeedback().getFeedback()).contains("还差最后一环");
        TutorKnowledgePoint unchanged = knowledgePointMapper.selectById(stageOne.getId());
        assertThat(unchanged.getStatus()).isEqualTo("learned");
        assertThat(unchanged.getBox()).isEqualTo(2);
        assertThat(unchanged.getNextReviewDate()).isEqualTo(today);
        assertThat(logCount(user.getId(), "review")).isZero();
        assertThat(knowledgeVectorGateway.countPersonalPoints(user.getId())).isZero();
        ReviewResponses.ReviewItemDto reloaded = reviewService.getReviewItem(user.getId(), stageOneItem.getId());
        assertThat(reloaded.getStage()).isEqualTo(1);
        assertThat(reloaded.getFullBack()).isNull();
        assertThat(reloaded.getFeedback().getMatchedPoints()).containsExactly("触发");

        stubTutorLlmGateway.reset();
        TutorKnowledgePoint stageTwo = point(user, "二阶答偏", "mastered", List.of("network"), 3,
                today, "solid", today.minusDays(6));
        TutorReviewItem stageTwoItem = insertItem(user.getId(), stageTwo.getId(),
                card(user, stageTwo, "miss-2", "二阶卡").getId(), 2, null);
        stubTutorLlmGateway.setNextReviewGrade(failGrade());
        ReviewResponses.SubmitResponse secondMiss = reviewService.submitReviewAnswer(user.getId(), stageTwoItem.getId(),
                ReviewRequests.SubmitRequest.builder().answer("图看了还是没串起来").build());
        assertThat(secondMiss.isCompleted()).isFalse();
        assertThat(secondMiss.getItem().getStage()).isEqualTo(2);
        assertThat(secondMiss.getItem().getStage2Hint()).isNotNull();
        assertThat(secondMiss.getItem().getFullBack()).isNull();
        assertThat(knowledgePointMapper.selectById(stageTwo.getId()).getBox()).isEqualTo(3);

        stubTutorLlmGateway.reset();
        stubTutorLlmGateway.setThrowParseError(true);
        assertThatThrownBy(() -> reviewService.submitReviewAnswer(user.getId(), stageOneItem.getId(),
                ReviewRequests.SubmitRequest.builder().answer("   \n").build()))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getMessage()).contains("不能为空");
                });
        assertThat(knowledgePointMapper.selectById(stageOne.getId()).getBox()).isEqualTo(2);
        assertThat(logCount(user.getId(), "review")).isZero();

        stubTutorLlmGateway.reset();
        TutorReviewItem stageOneOnly = insertItem(user.getId(), stageOne.getId(), stageOneCard.getId(), 1, null);
        assertThatThrownBy(() -> reviewService.markBlocked(user.getId(), stageOneOnly.getId(),
                ReviewRequests.MarkBlockedRequest.builder().stuckReason("太早").build()))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getMessage()).contains("第三阶"));
    }

    @Test
    void markBlockedStoresCustomReasonAndUnlockRevealsStagesInOrder() throws Exception {
        TutorUser user = createUser("review_unlock");
        TutorKnowledgePoint point = secretPoint(user, "mastered");
        point.setBox(6);
        point.setLearnedAt(today.minusDays(8));
        knowledgePointMapper.updateById(point);
        TutorReviewCard reviewCard = secretCard(user, point, "unlock-card");
        TutorReviewItem item = insertItem(user.getId(), point.getId(), reviewCard.getId(), 1, "隐藏的" + SECRET);

        ReviewResponses.ReviewItemDto stageTwo = reviewService.unlockNextStage(user.getId(), item.getId());
        assertThat(stageTwo.getStage()).isEqualTo(2);
        assertThat(stageTwo.getStage2Hint()).isNotNull();
        assertThat(stageTwo.getStage2Hint().getDiagram()).contains("flowchart");
        assertThat(stageTwo.getFullBack()).isNull();
        assertThat(stageTwo.getWalkthrough()).isNull();
        assertThat(objectMapper.writeValueAsString(stageTwo)).doesNotContain("隐藏的" + SECRET);

        point.setUserWords("刚刚改过的原话");
        point.setAiNote("刚刚改过的纠正");
        knowledgePointMapper.updateById(point);
        ReviewResponses.ReviewItemDto stageThree = reviewService.unlockNextStage(user.getId(), item.getId());
        assertThat(stageThree.getStage()).isEqualTo(3);
        assertThat(stageThree.getWalkthrough()).contains("复述");
        assertThat(stageThree.getFullBack().getUserWords()).isEqualTo("刚刚改过的原话");
        assertThat(stageThree.getFullBack().getAiNote()).isEqualTo("刚刚改过的纠正");
        assertThat(knowledgePointMapper.selectById(point.getId()).getBox()).isEqualTo(6);
        assertThatThrownBy(() -> reviewService.unlockNextStage(user.getId(), item.getId()))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getMessage()).contains("无法继续解锁"));

        stubTutorLlmGateway.setThrowParseError(true);
        ReviewResponses.SubmitResponse marked = reviewService.markBlocked(user.getId(), item.getId(),
                ReviewRequests.MarkBlockedRequest.builder().stuckReason("  因果链还是断的  ").build());
        TutorKnowledgePoint saved = knowledgePointMapper.selectById(point.getId());
        assertThat(marked.getResult()).isEqualTo("blocked");
        assertThat(marked.isBlocked()).isTrue();
        assertThat(saved.getStatus()).isEqualTo("blocked");
        assertThat(saved.getBox()).isEqualTo(1);
        assertThat(saved.getNextReviewDate()).isNull();
        assertThat(saved.getStuckReason()).isEqualTo("因果链还是断的");
        assertThat(saved.getLastReviewResult()).isEqualTo("forgotten");
        assertThat(latestLog(user.getId(), point.getId()).getResult()).isEqualTo("forgotten");
        assertThat(latestLog(user.getId(), point.getId()).getNote()).contains("因果链还是断的");
        assertThatThrownBy(() -> reviewService.markBlocked(user.getId(), item.getId(),
                ReviewRequests.MarkBlockedRequest.builder().stuckReason("再记一次").build()))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getMessage()).contains("已完成"));
        assertThat(logCount(user.getId(), "review")).isEqualTo(1);
        assertThat(knowledgePointMapper.selectById(point.getId()).getBox()).isEqualTo(1);
    }

    private TutorLlmGateway.ReviewGradeResult passGrade() {
        return new TutorLlmGateway.ReviewGradeResult(true, List.of("因果完整"), List.of(), "说清楚了");
    }

    private TutorLlmGateway.ReviewGradeResult failGrade() {
        return new TutorLlmGateway.ReviewGradeResult(false, List.of("触发"), List.of("结果没说完"), "还差最后一环");
    }

    private TutorReviewLog latestLog(Long userId, Long pointId) {
        return reviewLogMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<TutorReviewLog>()
                        .eq(TutorReviewLog::getUserId, userId)
                        .eq(TutorReviewLog::getPointId, pointId)
                        .orderByDesc(TutorReviewLog::getId))
                .get(0);
    }

    private int logCount(Long userId, String via) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_review_logs WHERE user_id = ? AND via = ?",
                Integer.class,
                userId,
                via
        );
        return count == null ? 0 : count;
    }

    private void assertStartRejected(Long userId, List<Long> cardIds, HttpStatus status, String messagePart) {
        assertThatThrownBy(() -> reviewService.startReview(userId,
                ReviewRequests.StartRequest.builder().cardIds(cardIds).build()))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(status);
                    assertThat(ex.getMessage()).contains(messagePart);
                });
    }

    private List<Long> tooManyIds() {
        List<Long> ids = new ArrayList<>();
        for (long id = 1; id <= 21; id++) {
            ids.add(id);
        }
        return ids;
    }

    private Map<String, ReviewResponses.DomainSummaryDto> domainMap(ReviewResponses.BoardResponse board) {
        return board.getByDomain().stream()
                .collect(Collectors.toMap(ReviewResponses.DomainSummaryDto::getDomain, Function.identity()));
    }

    private TutorUser createUser(String username) {
        TutorUser user = TutorUser.builder()
                .username(username)
                .passwordHash("hash")
                .isGuest(false)
                .createdAt(OffsetDateTime.now())
                .build();
        tutorUserMapper.insert(user);
        return user;
    }

    private TutorKnowledgePoint point(TutorUser user,
                                      String name,
                                      String status,
                                      List<String> domains,
                                      int box,
                                      LocalDate nextReviewDate,
                                      String lastReviewResult,
                                      LocalDate learnedAt) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorKnowledgePoint point = TutorKnowledgePoint.builder()
                .userId(user.getId())
                .name(name)
                .domainsJson(toJson(domains))
                .status(status)
                .stickingPoint(name + " 的卡点")
                .keyMaterialJson("[]")
                .signalsJson("[]")
                .box(box)
                .learnedAt(learnedAt)
                .nextReviewDate(nextReviewDate)
                .lastReviewResult(lastReviewResult)
                .createdAt(now)
                .updatedAt(now)
                .build();
        knowledgePointMapper.insert(point);
        return point;
    }

    private TutorKnowledgePoint secretPoint(TutorUser user, String status) {
        TutorKnowledgePoint point = point(user, "保密知识点", status, List.of("database"), 1,
                today.minusDays(1), "solid", today.minusDays(2));
        point.setUserWords(SECRET + "_WORDS");
        point.setAiNote(SECRET + "_NOTE");
        point.setStickingPoint(SECRET + "_STICK");
        knowledgePointMapper.updateById(point);
        return point;
    }

    private TutorReviewCard card(TutorUser user, TutorKnowledgePoint point, String slug, String title) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorReviewCard card = TutorReviewCard.builder()
                .userId(user.getId())
                .primaryPointId(point.getId())
                .relatedPointIdsJson("[]")
                .slug(slug)
                .title(title)
                .front(title + " 的场景题")
                .backJson(new CardBackContent(
                        "标准说法",
                        List.of("因果一步"),
                        "flowchart LR\n  A --> B",
                        "原误区",
                        "真实情况",
                        List.of("信号")
                ).toJson(objectMapper))
                .createdAt(now)
                .updatedAt(now)
                .build();
        reviewCardMapper.insert(card);
        return card;
    }

    private TutorReviewCard secretCard(TutorUser user, TutorKnowledgePoint point, String slug) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorReviewCard card = TutorReviewCard.builder()
                .userId(user.getId())
                .primaryPointId(point.getId())
                .relatedPointIdsJson("[]")
                .slug(slug)
                .title("正面标题")
                .front("只看这道场景题")
                .backJson(new CardBackContent(
                        SECRET,
                        List.of(SECRET + "_CHAIN"),
                        "flowchart LR\n  A[\"" + SECRET + "\"] --> B",
                        SECRET,
                        SECRET + "_REALITY",
                        List.of(SECRET + "_SIGNAL")
                ).toJson(objectMapper))
                .createdAt(now)
                .updatedAt(now)
                .build();
        reviewCardMapper.insert(card);
        return card;
    }

    private TutorReviewItem insertItem(Long userId, Long pointId, Long cardId, int stage, String walkthrough) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorReviewItem item = TutorReviewItem.builder()
                .userId(userId)
                .pointId(pointId)
                .cardId(cardId)
                .stage(stage)
                .status("active")
                .walkthroughText(walkthrough)
                .lastFeedbackJson("{}")
                .createdAt(now)
                .updatedAt(now)
                .build();
        reviewItemMapper.insert(item);
        return item;
    }

    private int itemCount(Long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_review_items WHERE user_id = ?",
                Integer.class,
                userId
        );
        return count == null ? 0 : count;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
