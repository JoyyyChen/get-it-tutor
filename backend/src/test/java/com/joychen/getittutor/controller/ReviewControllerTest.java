package com.joychen.getittutor.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.ai.TutorLlmGateway;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.model.CardBackContent;
import com.joychen.getittutor.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReviewControllerTest {

    private static final String SECRET = "SECRET_REVIEW_BACK";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorKnowledgePointMapper knowledgePointMapper;

    @Autowired
    private TutorReviewCardMapper reviewCardMapper;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private TutorLlmGateway tutorLlmGateway;

    private final LocalDate today = LocalDate.now();

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
    }

    @Test
    void unauthenticatedReviewEndpointsReturn401() throws Exception {
        mockMvc.perform(get("/api/reviews/board")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/reviews/start")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardIds\":[1]}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reviews/items/1")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/reviews/items/1/unlock")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/reviews/items/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"hello\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/reviews/items/1/mark-blocked")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reviews/logs")).andExpect(status().isUnauthorized());
    }

    @Test
    void stubModeCompletesBoardStartGradeUnlockAndLogLoop() throws Exception {
        assertThat(tutorLlmGateway).isInstanceOf(com.joychen.getittutor.ai.StubTutorLlmGateway.class);
        TutorUser user = createUser("review_http");
        String token = jwtUtil.generateToken(user);
        TutorKnowledgePoint solidPoint = point(user, "隔天复习点", "learned", List.of("database"), 1, today.minusDays(1));
        TutorReviewCard solidCard = card(user, solidPoint, "solid-card", "隔天场景", "标准说法甲", "普通误区");
        TutorKnowledgePoint blockedPoint = point(user, "三阶卡住点", "mastered", List.of("network"), 4, today.minusDays(6));
        blockedPoint.setUserWords("旧原话");
        blockedPoint.setAiNote("旧纠正");
        knowledgePointMapper.updateById(blockedPoint);
        TutorReviewCard blockedCard = card(user, blockedPoint, "blocked-card", "三阶场景", SECRET, "普通误区");

        JsonNode board = getJson("/api/reviews/board", token, HttpStatus.OK).path("data");
        assertThat(board.path("dueTodayCount").asInt()).isEqualTo(2);
        assertThat(board.path("urgent")).hasSize(1);
        assertThat(board.path("due")).hasSize(1);
        assertThat(board.toString()).doesNotContain(SECRET);
        JsonNode filtered = getJson("/api/reviews/board?domain=network", token, HttpStatus.OK).path("data");
        assertThat(filtered.path("dueTodayCount").asInt()).isEqualTo(2);
        assertThat(filtered.path("filteredDueCount").asInt()).isEqualTo(1);
        assertThat(filtered.path("due").get(0).path("cardId").asLong()).isEqualTo(blockedCard.getId());

        JsonNode started = postJson("/api/reviews/start", Map.of("cardIds", List.of(solidCard.getId())), token, HttpStatus.OK)
                .path("data").path("items").get(0);
        assertThat(started.path("stage").asInt()).isEqualTo(1);
        assertThat(started.path("front").asText()).contains("场景题");
        assertThat(started.path("stage2Hint").isNull()).isTrue();
        assertThat(started.path("fullBack").isNull()).isTrue();
        assertThat(started.path("walkthrough").isNull()).isTrue();
        long solidItemId = started.path("id").asLong();

        JsonNode blank = postJson("/api/reviews/items/" + solidItemId + "/submit",
                Map.of("answer", "   "), token, HttpStatus.BAD_REQUEST);
        assertThat(blank.path("message").asText()).contains("不能为空");
        assertThat(knowledgePointMapper.selectById(solidPoint.getId()).getBox()).isEqualTo(1);

        JsonNode missed = postJson("/api/reviews/items/" + solidItemId + "/submit",
                Map.of("answer", "不会"), token, HttpStatus.OK).path("data");
        assertThat(missed.path("completed").asBoolean()).isFalse();
        assertThat(missed.path("item").path("stage").asInt()).isEqualTo(1);
        assertThat(missed.path("item").path("fullBack").isNull()).isTrue();
        assertThat(missed.path("item").path("feedback").path("missingPoints").size()).isPositive();

        JsonNode passed = postJson("/api/reviews/items/" + solidItemId + "/submit",
                Map.of("answer", "主动关闭之后要等待，旧报文才不会串进新连接。"), token, HttpStatus.OK).path("data");
        assertThat(passed.path("completed").asBoolean()).isTrue();
        assertThat(passed.path("result").asText()).isEqualTo("solid");
        assertThat(passed.path("item").path("fullBack").path("standard").asText()).isEqualTo("标准说法甲");
        TutorKnowledgePoint solidSaved = knowledgePointMapper.selectById(solidPoint.getId());
        assertThat(solidSaved.getStatus()).isEqualTo("mastered");
        assertThat(solidSaved.getBox()).isEqualTo(2);
        assertThat(solidSaved.getNextReviewDate()).isEqualTo(today.plusDays(3));

        JsonNode repeated = postJson("/api/reviews/items/" + solidItemId + "/submit",
                Map.of("answer", "再答一次"), token, HttpStatus.BAD_REQUEST);
        assertThat(repeated.path("message").asText()).contains("已完成");

        JsonNode blockedStart = postJson("/api/reviews/start",
                Map.of("cardIds", List.of(blockedCard.getId())), token, HttpStatus.OK)
                .path("data").path("items").get(0);
        long blockedItemId = blockedStart.path("id").asLong();
        assertThat(blockedStart.toString()).doesNotContain(SECRET);

        JsonNode stageTwo = postJson("/api/reviews/items/" + blockedItemId + "/unlock", Map.of(), token, HttpStatus.OK)
                .path("data");
        assertThat(stageTwo.path("stage").asInt()).isEqualTo(2);
        assertThat(stageTwo.path("stage2Hint").path("diagram").asText()).contains("flowchart");
        assertThat(stageTwo.path("stage2Hint").path("misconception").asText()).isEqualTo("普通误区");
        assertThat(stageTwo.path("fullBack").isNull()).isTrue();
        assertThat(stageTwo.toString()).doesNotContain(SECRET);

        blockedPoint.setUserWords("刚刚更新的原话");
        blockedPoint.setAiNote("刚刚更新的纠正");
        knowledgePointMapper.updateById(blockedPoint);
        JsonNode stageThree = postJson("/api/reviews/items/" + blockedItemId + "/unlock", Map.of(), token, HttpStatus.OK)
                .path("data");
        assertThat(stageThree.path("stage").asInt()).isEqualTo(3);
        assertThat(stageThree.path("walkthrough").asText()).contains("复述");
        assertThat(stageThree.path("fullBack").path("standard").asText()).isEqualTo(SECRET);
        assertThat(stageThree.path("fullBack").path("userWords").asText()).isEqualTo("刚刚更新的原话");
        assertThat(stageThree.path("fullBack").path("aiNote").asText()).isEqualTo("刚刚更新的纠正");

        JsonNode blocked = postJson("/api/reviews/items/" + blockedItemId + "/mark-blocked",
                Map.of("stuckReason", "  还是复述不出来  "), token, HttpStatus.OK).path("data");
        assertThat(blocked.path("result").asText()).isEqualTo("blocked");
        assertThat(blocked.path("blocked").asBoolean()).isTrue();
        TutorKnowledgePoint blockedSaved = knowledgePointMapper.selectById(blockedPoint.getId());
        assertThat(blockedSaved.getStatus()).isEqualTo("blocked");
        assertThat(blockedSaved.getBox()).isEqualTo(1);
        assertThat(blockedSaved.getNextReviewDate()).isNull();
        assertThat(blockedSaved.getStuckReason()).isEqualTo("还是复述不出来");

        JsonNode logs = getJson("/api/reviews/logs", token, HttpStatus.OK).path("data").path("logs");
        assertThat(logs).hasSize(2);
        assertThat(logs.get(0).path("result").asText()).isEqualTo("forgotten");
        assertThat(logs.get(0).path("statusAfter").asText()).isEqualTo("blocked");
        assertThat(logs.get(1).path("result").asText()).isEqualTo("solid");
        assertThat(logs.get(1).path("via").asText()).isEqualTo("review");
        assertThat(logs.get(1).path("boxBefore").asInt()).isEqualTo(1);
        assertThat(logs.get(1).path("boxAfter").asInt()).isEqualTo(2);

        JsonNode after = getJson("/api/reviews/board", token, HttpStatus.OK).path("data");
        assertThat(after.path("dueTodayCount").asInt()).isZero();
        assertThat(after.path("unfinishedPoints").path("count").asInt()).isEqualTo(1);
    }

    @Test
    void crossUserReviewOperationsReturn404AndDoNotMutate() throws Exception {
        TutorUser owner = createUser("review_owner_http");
        TutorUser intruder = createUser("review_intruder_http");
        String ownerToken = jwtUtil.generateToken(owner);
        String intruderToken = jwtUtil.generateToken(intruder);
        TutorKnowledgePoint point = point(owner, "私有知识点", "learned", List.of("systems"), 2, today.minusDays(2));
        TutorReviewCard card = card(owner, point, "private", "私有卡", "私有标准说法", "私有误区");
        long itemId = postJson("/api/reviews/start", Map.of("cardIds", List.of(card.getId())), ownerToken, HttpStatus.OK)
                .path("data").path("items").get(0).path("id").asLong();

        assertThat(postJson("/api/reviews/start", Map.of("cardIds", List.of(card.getId())), intruderToken, HttpStatus.NOT_FOUND)
                .path("message").asText()).contains("卡片不存在");
        assertThat(getJson("/api/reviews/items/" + itemId, intruderToken, HttpStatus.NOT_FOUND)
                .path("message").asText()).contains("复习项不存在");
        postJson("/api/reviews/items/" + itemId + "/unlock", Map.of(), intruderToken, HttpStatus.NOT_FOUND);
        postJson("/api/reviews/items/" + itemId + "/submit", Map.of("answer", "偷看答案"), intruderToken, HttpStatus.NOT_FOUND);
        postJson("/api/reviews/items/" + itemId + "/mark-blocked", Map.of("stuckReason", "不是我的"), intruderToken, HttpStatus.NOT_FOUND);

        JsonNode ownerView = getJson("/api/reviews/items/" + itemId, ownerToken, HttpStatus.OK).path("data");
        assertThat(ownerView.path("stage").asInt()).isEqualTo(1);
        assertThat(ownerView.path("status").asText()).isEqualTo("active");
        assertThat(knowledgePointMapper.selectById(point.getId()).getBox()).isEqualTo(2);
        assertThat(getJson("/api/reviews/logs", intruderToken, HttpStatus.OK).path("data").path("logs")).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_review_items WHERE user_id = ?",
                Integer.class,
                intruder.getId())).isZero();
    }

    private JsonNode getJson(String path, String token, HttpStatus expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(get(path)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().is(expectedStatus.value()))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJson(String path, Object body, String token, HttpStatus expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().is(expectedStatus.value()))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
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
                                      LocalDate learnedAt) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorKnowledgePoint point = TutorKnowledgePoint.builder()
                .userId(user.getId())
                .name(name)
                .domainsJson(toJson(domains))
                .status(status)
                .stickingPoint(name + " 的卡点")
                .userWords("初始原话")
                .aiNote("初始纠正")
                .keyMaterialJson("[]")
                .signalsJson("[]")
                .box(box)
                .learnedAt(learnedAt)
                .nextReviewDate(today)
                .lastReviewResult("solid")
                .createdAt(now)
                .updatedAt(now)
                .build();
        knowledgePointMapper.insert(point);
        return point;
    }

    private TutorReviewCard card(TutorUser user,
                                 TutorKnowledgePoint point,
                                 String slug,
                                 String title,
                                 String standard,
                                 String misconception) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorReviewCard card = TutorReviewCard.builder()
                .userId(user.getId())
                .primaryPointId(point.getId())
                .relatedPointIdsJson("[]")
                .slug(slug)
                .title(title)
                .front(title + " 的场景题")
                .backJson(new CardBackContent(
                        standard,
                        List.of("主动关闭", "等待旧报文消失"),
                        "flowchart LR\n  A[\"主动关闭\"] --> B[\"等待\"]",
                        misconception,
                        "真实情况",
                        List.of("端口耗尽")
                ).toJson(objectMapper))
                .createdAt(now)
                .updatedAt(now)
                .build();
        reviewCardMapper.insert(card);
        return card;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
