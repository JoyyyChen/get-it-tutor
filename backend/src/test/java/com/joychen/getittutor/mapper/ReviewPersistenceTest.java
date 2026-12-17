package com.joychen.getittutor.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorReviewItem;
import com.joychen.getittutor.entity.TutorReviewLog;
import com.joychen.getittutor.entity.TutorUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ReviewPersistenceTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorKnowledgePointMapper tutorKnowledgePointMapper;

    @Autowired
    private TutorReviewCardMapper tutorReviewCardMapper;

    @Autowired
    private TutorReviewItemMapper tutorReviewItemMapper;

    @Autowired
    private TutorReviewLogMapper tutorReviewLogMapper;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
    }

    @Test
    void persistsReviewItemAndExtendedReviewLog() {
        OffsetDateTime now = OffsetDateTime.now();
        TutorUser user = insertUser("review_persist", now);
        TutorKnowledgePoint point = insertPoint(user.getId(), "TCP TIME_WAIT", now);
        TutorReviewCard card = insertCard(user.getId(), point.getId(), "tcp-time-wait", now);

        TutorReviewItem item = TutorReviewItem.builder()
                .userId(user.getId())
                .pointId(point.getId())
                .cardId(card.getId())
                .stage(2)
                .status("active")
                .walkthroughText(null)
                .lastFeedbackJson("{\"matchedPoints\":[\"主动关闭后进入 TIME_WAIT\"],\"missingPoints\":[]}")
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorReviewItemMapper.insert(item);
        assertThat(item.getId()).isNotNull();

        TutorReviewItem loaded = tutorReviewItemMapper.selectById(item.getId());
        assertThat(loaded).isNotNull();
        assertThat(loaded.getStage()).isEqualTo(2);
        assertThat(loaded.getStatus()).isEqualTo("active");
        assertThat(loaded.getResult()).isNull();
        assertThat(loaded.getWalkthroughText()).isNull();
        assertThat(loaded.getLastFeedbackJson()).contains("主动关闭后进入 TIME_WAIT");

        loaded.setStage(3);
        loaded.setWalkthroughText("主动关闭后双方都要确认对方收齐了数据。");
        loaded.setLastFeedbackJson("{\"feedback\":\"还差最后一次确认\"}");
        loaded.setUpdatedAt(now.plusSeconds(5));
        tutorReviewItemMapper.updateById(loaded);

        TutorReviewItem updated = tutorReviewItemMapper.selectById(item.getId());
        assertThat(updated.getStage()).isEqualTo(3);
        assertThat(updated.getWalkthroughText()).contains("主动关闭");
        assertThat(updated.getLastFeedbackJson()).contains("还差最后一次确认");

        TutorReviewLog legacy = TutorReviewLog.builder()
                .userId(user.getId())
                .pointId(point.getId())
                .result("solid")
                .via("session")
                .note("会话迁移题")
                .reviewedAt(now)
                .build();
        tutorReviewLogMapper.insert(legacy);

        TutorReviewLog review = TutorReviewLog.builder()
                .userId(user.getId())
                .pointId(point.getId())
                .result("rusty")
                .via("review")
                .note("看了提示才想起")
                .reviewedAt(now.plusSeconds(1))
                .cardId(card.getId())
                .boxBefore(3)
                .boxAfter(2)
                .statusBefore("mastered")
                .statusAfter("mastered")
                .stageReached(2)
                .build();
        tutorReviewLogMapper.insert(review);

        TutorReviewLog loadedLegacy = tutorReviewLogMapper.selectById(legacy.getId());
        assertThat(loadedLegacy.getVia()).isEqualTo("session");
        assertThat(loadedLegacy.getCardId()).isNull();
        assertThat(loadedLegacy.getBoxBefore()).isNull();
        assertThat(loadedLegacy.getStageReached()).isNull();

        TutorReviewLog loadedReview = tutorReviewLogMapper.selectById(review.getId());
        assertThat(loadedReview.getVia()).isEqualTo("review");
        assertThat(loadedReview.getCardId()).isEqualTo(card.getId());
        assertThat(loadedReview.getBoxBefore()).isEqualTo(3);
        assertThat(loadedReview.getBoxAfter()).isEqualTo(2);
        assertThat(loadedReview.getStatusBefore()).isEqualTo("mastered");
        assertThat(loadedReview.getStatusAfter()).isEqualTo("mastered");
        assertThat(loadedReview.getStageReached()).isEqualTo(2);
    }

    @Test
    void cascadeDeletesReviewItemsAndLogs() {
        OffsetDateTime now = OffsetDateTime.now();
        TutorUser user = insertUser("review_cascade", now);
        TutorKnowledgePoint point = insertPoint(user.getId(), "B+ 树索引", now);
        TutorReviewCard card = insertCard(user.getId(), point.getId(), "bplus-index", now);
        TutorReviewItem item = insertItem(user.getId(), point.getId(), card.getId(), now);
        TutorReviewLog log = insertLog(user.getId(), point.getId(), card.getId(), now);

        tutorReviewCardMapper.deleteById(card.getId());
        assertThat(tutorReviewItemMapper.selectById(item.getId())).isNull();
        assertThat(tutorReviewLogMapper.selectById(log.getId())).isNotNull();
        assertThat(tutorKnowledgePointMapper.selectById(point.getId())).isNotNull();

        TutorReviewCard recreatedCard = insertCard(user.getId(), point.getId(), "bplus-index-2", now);
        TutorReviewItem recreatedItem = insertItem(user.getId(), point.getId(), recreatedCard.getId(), now);
        tutorKnowledgePointMapper.deleteById(point.getId());
        assertThat(tutorReviewItemMapper.selectById(recreatedItem.getId())).isNull();
        assertThat(tutorReviewLogMapper.selectById(log.getId())).isNull();
        assertThat(tutorReviewCardMapper.selectById(recreatedCard.getId())).isNull();

        TutorKnowledgePoint anotherPoint = insertPoint(user.getId(), "页表只读标记", now);
        TutorReviewCard anotherCard = insertCard(user.getId(), anotherPoint.getId(), "cow-page", now);
        insertItem(user.getId(), anotherPoint.getId(), anotherCard.getId(), now);
        insertLog(user.getId(), anotherPoint.getId(), anotherCard.getId(), now);

        tutorUserMapper.deleteById(user.getId());
        assertThat(count("tutor_review_items", user.getId())).isZero();
        assertThat(count("tutor_review_logs", user.getId())).isZero();
        assertThat(count("tutor_review_cards", user.getId())).isZero();
        assertThat(count("tutor_knowledge_points", user.getId())).isZero();
    }

    private TutorUser insertUser(String username, OffsetDateTime now) {
        TutorUser user = TutorUser.builder()
                .username(username)
                .passwordHash("hash")
                .isGuest(false)
                .createdAt(now)
                .build();
        tutorUserMapper.insert(user);
        return user;
    }

    private TutorKnowledgePoint insertPoint(Long userId, String name, OffsetDateTime now) {
        TutorKnowledgePoint point = TutorKnowledgePoint.builder()
                .userId(userId)
                .name(name)
                .domainsJson("[\"network\"]")
                .status("learned")
                .keyMaterialJson("[]")
                .signalsJson("[]")
                .box(2)
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorKnowledgePointMapper.insert(point);
        return point;
    }

    private TutorReviewCard insertCard(Long userId, Long pointId, String slug, OffsetDateTime now) {
        TutorReviewCard card = TutorReviewCard.builder()
                .userId(userId)
                .primaryPointId(pointId)
                .relatedPointIdsJson("[]")
                .slug(slug)
                .title(slug)
                .front("为什么连接关闭后还要等一会儿？")
                .backJson("{\"standard\":\"等待迟到报文\",\"causalChain\":[\"主动关闭\"],\"diagram\":\"\",\"misconception\":\"\",\"reality\":\"\",\"signals\":[]}")
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorReviewCardMapper.insert(card);
        return card;
    }

    private TutorReviewItem insertItem(Long userId, Long pointId, Long cardId, OffsetDateTime now) {
        TutorReviewItem item = TutorReviewItem.builder()
                .userId(userId)
                .pointId(pointId)
                .cardId(cardId)
                .stage(1)
                .status("active")
                .lastFeedbackJson("{}")
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorReviewItemMapper.insert(item);
        assertThat(tutorReviewItemMapper.selectCount(new LambdaQueryWrapper<TutorReviewItem>()
                .eq(TutorReviewItem::getId, item.getId()))).isEqualTo(1);
        return item;
    }

    private TutorReviewLog insertLog(Long userId, Long pointId, Long cardId, OffsetDateTime now) {
        TutorReviewLog log = TutorReviewLog.builder()
                .userId(userId)
                .pointId(pointId)
                .result("solid")
                .via("review")
                .note("级联")
                .reviewedAt(now)
                .cardId(cardId)
                .boxBefore(1)
                .boxAfter(2)
                .statusBefore("learned")
                .statusAfter("learned")
                .stageReached(1)
                .build();
        tutorReviewLogMapper.insert(log);
        return log;
    }

    private int count(String table, Long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE user_id = ?",
                Integer.class,
                userId
        );
        return count == null ? 0 : count;
    }
}
