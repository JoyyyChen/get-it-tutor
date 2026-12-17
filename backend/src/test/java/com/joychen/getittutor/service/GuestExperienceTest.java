package com.joychen.getittutor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.joychen.getittutor.ai.StubTutorLlmGateway;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.model.CardBackContent;
import com.joychen.getittutor.security.JwtUtil;
import com.joychen.getittutor.vector.InMemoryKnowledgeVectorGateway;
import com.joychen.getittutor.vector.KnowledgeVectorGateway;
import com.joychen.getittutor.vector.PublicKbIngestionRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GuestExperienceTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private GuestRateLimiter guestRateLimiter;

    @Autowired
    private GuestCleanupService guestCleanupService;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorKnowledgePointMapper tutorKnowledgePointMapper;

    @Autowired
    private TutorReviewCardMapper tutorReviewCardMapper;

    @Autowired
    private StubTutorLlmGateway stubTutorLlmGateway;

    @Autowired
    private KnowledgeVectorGateway knowledgeVectorGateway;

    @Autowired
    private InMemoryKnowledgeVectorGateway inMemoryKnowledgeVectorGateway;

    @Autowired
    private PublicKbIngestionRunner publicKbIngestionRunner;

    @Autowired
    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        guestRateLimiter.reset();
        inMemoryKnowledgeVectorGateway.clearAll();
        stubTutorLlmGateway.reset();
    }

    @Test
    void concurrentGuestCreationProducesDistinctIsolatedAccountsAndCompleteSeedData() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<JsonNode> task1 = () -> createGuestViaApi("10.0.0.1");
            Callable<JsonNode> task2 = () -> createGuestViaApi("10.0.0.2");

            Future<JsonNode> f1 = executor.submit(task1);
            Future<JsonNode> f2 = executor.submit(task2);

            JsonNode g1 = f1.get();
            JsonNode g2 = f2.get();

            long id1 = g1.path("user").path("id").asLong();
            long id2 = g2.path("user").path("id").asLong();
            String username1 = g1.path("user").path("username").asText();
            String username2 = g2.path("user").path("username").asText();
            String token1 = g1.path("token").asText();
            String token2 = g2.path("token").asText();

            assertThat(id1).isNotEqualTo(id2);
            assertThat(username1).startsWith("guest_").isNotEqualTo(username2);
            assertThat(username2).startsWith("guest_");
            assertThat(token1).isNotEqualTo(token2);
            assertThat(g1.path("user").path("isGuest").asBoolean()).isTrue();
            assertThat(g1.path("user").path("profileInitialized").asBoolean()).isTrue();
            assertThat(g1.path("user").path("expiresAt").asText()).isNotBlank();

            verifySeedDataForUser(id1);
            verifySeedDataForUser(id2);

            // Verify isolation: deleting one point from guest 1 does not affect guest 2
            jdbcTemplate.update("DELETE FROM tutor_knowledge_points WHERE user_id = ? AND status = 'blocked'", id1);
            Integer g1Points = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tutor_knowledge_points WHERE user_id = ?", Integer.class, id1);
            Integer g2Points = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tutor_knowledge_points WHERE user_id = ?", Integer.class, id2);
            assertThat(g1Points).isEqualTo(4);
            assertThat(g2Points).isEqualTo(5);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void sameIpExceedingRateLimitReturns429() throws Exception {
        String ip = "192.168.10.99";
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/api/auth/guest")
                            .header("X-Forwarded-For", ip))
                    .andExpect(status().isOk());
        }

        Integer countBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tutor_users", Integer.class);
        assertThat(countBefore).isEqualTo(10);

        mockMvc.perform(post("/api/auth/guest")
                        .header("X-Forwarded-For", ip))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(429));

        Integer countAfter = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tutor_users", Integer.class);
        assertThat(countAfter).isEqualTo(10);
    }

    @Test
    void cleanupExpiredGuestsDeletesAllChildRecordsAndInvalidatesOldJwtWhileKeepingActiveAndFormalUsers() throws Exception {
        // 1. Create guest G1 (will be expired)
        JsonNode g1 = createGuestViaApi("10.0.1.1");
        long g1Id = g1.path("user").path("id").asLong();
        String g1Username = g1.path("user").path("username").asText();
        // Issue a non-expired JWT for G1 to verify DB existence check rejects it after cleanup
        String g1ValidToken = jwtUtil.generateToken(g1Id, g1Username, true, Instant.now().plus(2, ChronoUnit.HOURS));

        // Add session, message, and review_log for G1 so all 6 child tables are tested for cascade delete
        Long g1PointId = jdbcTemplate.queryForObject(
                "SELECT id FROM tutor_knowledge_points WHERE user_id = ? LIMIT 1", Long.class, g1Id);
        jdbcTemplate.update(
                "INSERT INTO tutor_study_sessions (user_id, point_id, phase, question, status) VALUES (?, ?, 'diagnose', '测试会话问题', 'active')",
                g1Id, g1PointId);
        Long g1SessionId = jdbcTemplate.queryForObject(
                "SELECT id FROM tutor_study_sessions WHERE user_id = ? LIMIT 1", Long.class, g1Id);
        jdbcTemplate.update(
                "INSERT INTO tutor_session_messages (session_id, user_id, role, content) VALUES (?, ?, 'user', '测试消息内容')",
                g1SessionId, g1Id);
        jdbcTemplate.update(
                "INSERT INTO tutor_review_logs (user_id, point_id, result, via, note) VALUES (?, ?, 'solid', 'card', '复习日志')",
                g1Id, g1PointId);

        // Mark G1 as expired in DB
        TutorUser g1Entity = tutorUserMapper.selectById(g1Id);
        g1Entity.setExpiresAt(OffsetDateTime.now().minusHours(1));
        tutorUserMapper.updateById(g1Entity);

        // 2. Create active guest G2 (not expired)
        JsonNode g2 = createGuestViaApi("10.0.1.2");
        long g2Id = g2.path("user").path("id").asLong();
        String g2Token = g2.path("token").asText();

        // 3. Register formal user U1
        String registerBody = objectMapper.writeValueAsString(Map.of(
                "username", "formal_user",
                "password", "Password123"
        ));
        MvcResult u1Res = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode u1 = objectMapper.readTree(u1Res.getResponse().getContentAsString()).path("data");
        long u1Id = u1.path("user").path("id").asLong();
        String u1Token = u1.path("token").asText();

        // Populate public_kb and personal_point vectors for G1, G2, and formal user U1
        publicKbIngestionRunner.ingestAll();
        long publicKbBefore = knowledgeVectorGateway.countPublicKbChunks();
        assertThat(publicKbBefore).isGreaterThan(0);

        knowledgeVectorGateway.searchPersonalPoints(g1Id, "TIME_WAIT", 5);
        knowledgeVectorGateway.searchPersonalPoints(g2Id, "TIME_WAIT", 5);
        TutorKnowledgePoint u1Point = TutorKnowledgePoint.builder()
                .userId(u1Id)
                .name("B+ 树索引与回表")
                .domainsJson("[\"database\"]")
                .status("learned")
                .keyMaterialJson("[]")
                .signalsJson("[]")
                .box(1)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
        tutorKnowledgePointMapper.insert(u1Point);
        knowledgeVectorGateway.upsertPersonalPoint(u1Point);

        assertThat(knowledgeVectorGateway.countPersonalPoints(g1Id)).isEqualTo(5);
        assertThat(knowledgeVectorGateway.countPersonalPoints(g2Id)).isEqualTo(5);
        assertThat(knowledgeVectorGateway.countPersonalPoints(u1Id)).isEqualTo(1);

        // Execute cleanup
        int cleaned = guestCleanupService.cleanupExpiredGuests();
        assertThat(cleaned).isEqualTo(1);

        // Verify G1 personal_point vectors are deleted while G2, U1, and public_kb remain intact
        assertThat(knowledgeVectorGateway.countPersonalPoints(g1Id)).isZero();
        assertThat(knowledgeVectorGateway.countPersonalPoints(g2Id)).isEqualTo(5);
        assertThat(knowledgeVectorGateway.countPersonalPoints(u1Id)).isEqualTo(1);
        assertThat(knowledgeVectorGateway.countPublicKbChunks()).isEqualTo(publicKbBefore);

        // Verify G1 and all 6 child tables are completely gone
        assertThat(countRows("tutor_users", "id", g1Id)).isZero();
        assertThat(countRows("tutor_profiles", "user_id", g1Id)).isZero();
        assertThat(countRows("tutor_knowledge_points", "user_id", g1Id)).isZero();
        assertThat(countRows("tutor_review_cards", "user_id", g1Id)).isZero();
        assertThat(countRows("tutor_study_sessions", "user_id", g1Id)).isZero();
        assertThat(countRows("tutor_session_messages", "user_id", g1Id)).isZero();
        assertThat(countRows("tutor_review_logs", "user_id", g1Id)).isZero();

        // G1's old JWT must now return 401
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + g1ValidToken))
                .andExpect(status().isUnauthorized());

        // G2 and U1 remain intact
        assertThat(countRows("tutor_users", "id", g2Id)).isEqualTo(1);
        assertThat(countRows("tutor_knowledge_points", "user_id", g2Id)).isEqualTo(5);
        assertThat(countRows("tutor_review_cards", "user_id", g2Id)).isEqualTo(3);
        assertThat(countRows("tutor_users", "id", u1Id)).isEqualTo(1);

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + g2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(g2Id));

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("formal_user"));
    }

    @Test
    void concurrentGuestReviewsStayIsolatedAndExpiredCleanupDeletesReviewItemsAndLogs() throws Exception {
        JsonNode g1 = createGuestViaApi("10.0.3.1");
        long g1Id = g1.path("user").path("id").asLong();
        String g1Token = g1.path("token").asText();
        JsonNode g2 = createGuestViaApi("10.0.3.2");
        long g2Id = g2.path("user").path("id").asLong();
        String g2Token = g2.path("token").asText();

        MvcResult u1Res = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "review_formal_user",
                                "password", "Password123"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode u1 = objectMapper.readTree(u1Res.getResponse().getContentAsString()).path("data");
        long u1Id = u1.path("user").path("id").asLong();
        String u1Token = u1.path("token").asText();
        TutorKnowledgePoint u1Point = insertLearnedPoint(u1Id, "正式用户的间隔复习点");
        TutorReviewCard u1Card = insertCard(u1Id, u1Point.getId(), "formal-review", "正式用户的复习卡");

        long g1CardId = firstReviewCardId(g1Token);
        long g2CardId = firstReviewCardId(g2Token);
        assertThat(g1CardId).isNotEqualTo(g2CardId);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        long g1ItemId;
        long g2ItemId;
        try {
            Future<Long> g1Review = executor.submit(() -> reviewCard(g1Token, g1CardId));
            Future<Long> g2Review = executor.submit(() -> reviewCard(g2Token, g2CardId));
            g1ItemId = g1Review.get();
            g2ItemId = g2Review.get();
        } finally {
            executor.shutdownNow();
        }
        long u1ItemId = reviewCard(u1Token, u1Card.getId());

        assertThat(itemOwner(g1ItemId)).isEqualTo(g1Id);
        assertThat(itemOwner(g2ItemId)).isEqualTo(g2Id);
        assertThat(itemOwner(u1ItemId)).isEqualTo(u1Id);
        assertThat(countRows("tutor_review_items", "user_id", g1Id)).isEqualTo(1);
        assertThat(countRows("tutor_review_logs", "user_id", g1Id)).isEqualTo(1);
        assertThat(countRows("tutor_review_items", "user_id", g2Id)).isEqualTo(1);
        assertThat(countRows("tutor_review_logs", "user_id", g2Id)).isEqualTo(1);

        MvcResult leaked = mockMvc.perform(get("/api/reviews/items/" + g1ItemId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + g2Token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("复习项不存在"))
                .andReturn();
        assertThat(leaked.getResponse().getContentAsString()).doesNotContain("主动断开");
        mockMvc.perform(post("/api/reviews/items/" + g1ItemId + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + g2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"偷看游客 A 的作答\"}"))
                .andExpect(status().isNotFound());
        assertThat(countRows("tutor_review_logs", "user_id", g1Id)).isEqualTo(1);

        TutorUser expired = tutorUserMapper.selectById(g1Id);
        expired.setExpiresAt(OffsetDateTime.now().minusHours(1));
        tutorUserMapper.updateById(expired);
        assertThat(guestCleanupService.cleanupExpiredGuests()).isEqualTo(1);

        assertThat(countRows("tutor_users", "id", g1Id)).isZero();
        assertThat(countRows("tutor_review_items", "user_id", g1Id)).isZero();
        assertThat(countRows("tutor_review_logs", "user_id", g1Id)).isZero();
        assertThat(countRows("tutor_review_items", "user_id", g2Id)).isEqualTo(1);
        assertThat(countRows("tutor_review_logs", "user_id", g2Id)).isEqualTo(1);
        assertThat(countRows("tutor_review_items", "user_id", u1Id)).isEqualTo(1);
        assertThat(countRows("tutor_review_logs", "user_id", u1Id)).isEqualTo(1);
        mockMvc.perform(get("/api/reviews/items/" + g2ItemId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + g2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("completed"))
                .andExpect(jsonPath("$.data.pointName").isNotEmpty());
        mockMvc.perform(get("/api/reviews/logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.logs.length()").value(1))
                .andExpect(jsonPath("$.data.logs[0].pointName").value("正式用户的间隔复习点"));
    }

    @Test
    void guestCardIsolationAndCleanupDeletesAllGuestCardsWhileKeepingOtherGuestAndFormalCards() throws Exception {
        JsonNode g1 = createGuestViaApi("10.0.2.1");
        long g1Id = g1.path("user").path("id").asLong();
        String g1Token = g1.path("token").asText();
        JsonNode g2 = createGuestViaApi("10.0.2.2");
        long g2Id = g2.path("user").path("id").asLong();
        String g2Token = g2.path("token").asText();

        // A formal user with one own card must stay completely untouched by guest cleanup.
        MvcResult u1Res = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "card_formal_user",
                                "password", "Password123"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode u1 = objectMapper.readTree(u1Res.getResponse().getContentAsString()).path("data");
        long u1Id = u1.path("user").path("id").asLong();
        String u1Token = u1.path("token").asText();
        TutorKnowledgePoint u1Point = insertLearnedPoint(u1Id, "正式用户的私有知识点");
        insertCard(u1Id, u1Point.getId(), "formal-user-card", "正式用户的保留卡片");

        // Guest A has a seed card to update plus a newly learned point with no card yet.
        Long seedPointId = jdbcTemplate.queryForObject(
                "SELECT id FROM tutor_knowledge_points WHERE user_id = ? AND name = ?",
                Long.class, g1Id, "TCP TIME_WAIT 与四次挥手");
        Long seedCardId = jdbcTemplate.queryForObject(
                "SELECT id FROM tutor_review_cards WHERE user_id = ? AND primary_point_id = ?",
                Long.class, g1Id, seedPointId);
        JsonNode seedPreview = previewCard(g1Token, seedPointId);
        assertThat(seedPreview.path("action").asText()).isEqualTo("update");
        assertThat(seedPreview.path("existingCardId").asLong()).isEqualTo(seedCardId);

        JsonNode updatedSeed = confirmPreview(g1Token, seedPreview, "游客 A 更新后的预置卡片");
        assertThat(updatedSeed.path("id").asLong()).isEqualTo(seedCardId);
        assertThat(updatedSeed.path("title").asText()).isEqualTo("游客 A 更新后的预置卡片");
        assertThat(countRows("tutor_review_cards", "user_id", g1Id)).isEqualTo(3);

        TutorKnowledgePoint newPoint = insertLearnedPoint(g1Id, "游客 A 新学会的知识点");
        JsonNode newPreview = previewCard(g1Token, newPoint.getId());
        assertThat(newPreview.path("action").asText()).isEqualTo("create");
        assertThat(newPreview.path("existingCardId").isNull()).isTrue();
        JsonNode newCard = confirmPreview(g1Token, newPreview, "游客 A 新确认的知识卡");
        long newCardId = newCard.path("id").asLong();
        assertThat(newCardId).isPositive().isNotEqualTo(seedCardId);
        assertThat(countRows("tutor_review_cards", "user_id", g1Id)).isEqualTo(4);

        // Guest B must not read or reuse Guest A's cards, points, or confirmation payload.
        mockMvc.perform(get("/api/cards/" + newCardId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + g2Token))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/cards/" + seedCardId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + g2Token))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/cards/preview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + g2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("pointIds", List.of(newPoint.getId())))))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/cards/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + g2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBodyFromPreview(newPreview, "冒用游客 A 的知识卡")))
                .andExpect(status().isNotFound());

        JsonNode g2CardsBeforeCleanup = getCards(g2Token);
        assertThat(g2CardsBeforeCleanup).hasSize(3);
        assertThat(g2CardsBeforeCleanup.toString()).doesNotContain("游客 A 新确认的知识卡");
        assertThat(getCards(u1Token)).hasSize(1);

        // Expire Guest A and run the scheduled cleanup path.
        TutorUser g1Entity = tutorUserMapper.selectById(g1Id);
        g1Entity.setExpiresAt(OffsetDateTime.now().minusMinutes(1));
        tutorUserMapper.updateById(g1Entity);
        assertThat(guestCleanupService.cleanupExpiredGuests()).isEqualTo(1);

        assertThat(countRows("tutor_review_cards", "user_id", g1Id)).isZero();
        assertThat(countRows("tutor_knowledge_points", "user_id", g1Id)).isZero();
        assertThat(countRows("tutor_users", "id", g1Id)).isZero();

        assertThat(countRows("tutor_review_cards", "user_id", g2Id)).isEqualTo(3);
        assertThat(countRows("tutor_review_cards", "user_id", u1Id)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_review_cards WHERE user_id = ? AND title = ?",
                Integer.class, u1Id, "正式用户的保留卡片")).isEqualTo(1);
        assertThat(getCards(g2Token)).hasSize(3);
        assertThat(getCards(u1Token)).hasSize(1);
    }

    private JsonNode previewCard(String token, Long pointId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/cards/preview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("pointIds", List.of(pointId)))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("cards").get(0);
    }

    private JsonNode confirmPreview(String token, JsonNode preview, String newTitle) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/cards/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBodyFromPreview(preview, newTitle)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("cards").get(0);
    }

    private String confirmBodyFromPreview(JsonNode preview, String title) throws Exception {
        ObjectNode item = objectMapper.createObjectNode();
        item.put("primaryPointId", preview.path("primaryPointId").asLong());
        item.set("relatedPointIds", preview.path("relatedPointIds"));
        item.put("slug", preview.path("slug").asText());
        item.put("title", title);
        item.put("front", preview.path("front").asText());
        item.set("back", preview.path("back"));
        ObjectNode body = objectMapper.createObjectNode();
        body.set("cards", objectMapper.createArrayNode().add(item));
        return objectMapper.writeValueAsString(body);
    }

    private JsonNode getCards(String token) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/cards")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data").path("cards");
    }

    private TutorKnowledgePoint insertLearnedPoint(long userId, String name) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorKnowledgePoint point = TutorKnowledgePoint.builder()
                .userId(userId)
                .name(name)
                .domainsJson("[\"tooling\"]")
                .status("learned")
                .evidence("能够用自己的话讲清「" + name + "」的完整因果链")
                .stickingPoint("只背结论，忽略触发条件")
                .userWords("这是实时保存在知识点记录里的学习者原话")
                .aiNote("这是实时保存在知识点记录里的 AI 纠正")
                .keyMaterialJson("[\"关键材料一\", \"关键材料二\"]")
                .signalsJson("[\"同类题信号一\"]")
                .box(1)
                .learnedAt(LocalDate.now())
                .nextReviewDate(LocalDate.now().plusDays(1))
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorKnowledgePointMapper.insert(point);
        return point;
    }

    private TutorReviewCard insertCard(long userId, Long pointId, String slug, String title) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorReviewCard card = TutorReviewCard.builder()
                .userId(userId)
                .primaryPointId(pointId)
                .relatedPointIdsJson("[]")
                .slug(slug)
                .title(title)
                .front("正式用户的场景题")
                .backJson(new CardBackContent(
                        "正式用户的标准说法",
                        List.of("正式用户的步骤一", "正式用户的步骤二"),
                        "flowchart LR\n  A --> B",
                        "正式用户的误区",
                        "正式用户的现实",
                        List.of("正式用户的信号")
                ).toJson(objectMapper))
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorReviewCardMapper.insert(card);
        return card;
    }

    private JsonNode createGuestViaApi(String ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/guest")
                        .header("X-Forwarded-For", ip))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private void verifySeedDataForUser(long userId) {
        assertThat(countRows("tutor_profiles", "user_id", userId)).isEqualTo(1);
        Boolean initialized = jdbcTemplate.queryForObject(
                "SELECT initialized FROM tutor_profiles WHERE user_id = ?", Boolean.class, userId);
        assertThat(initialized).isTrue();

        assertThat(countRows("tutor_knowledge_points", "user_id", userId)).isEqualTo(5);
        List<String> statuses = jdbcTemplate.queryForList(
                "SELECT status FROM tutor_knowledge_points WHERE user_id = ?", String.class, userId);
        assertThat(Set.copyOf(statuses)).contains("mastered", "learned", "parked", "blocked");

        Integer dueCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_knowledge_points WHERE user_id = ? AND next_review_date <= ?",
                Integer.class, userId, LocalDate.now());
        assertThat(dueCount).isGreaterThanOrEqualTo(2);

        assertThat(countRows("tutor_review_cards", "user_id", userId)).isEqualTo(3);

        List<String> backJsons = jdbcTemplate.queryForList(
                "SELECT back_json FROM tutor_review_cards WHERE user_id = ?", String.class, userId);
        assertThat(backJsons).hasSize(3);
        for (String backJson : backJsons) {
            try {
                JsonNode back = objectMapper.readTree(backJson);
                assertThat(back.path("standard").asText()).isNotBlank();
                assertThat(back.path("causalChain").isArray()).isTrue();
                assertThat(back.path("causalChain").size()).isGreaterThan(0);
                assertThat(back.path("diagram").asText()).isNotBlank();
                assertThat(back.path("misconception").asText()).isNotBlank();
                assertThat(back.path("reality").asText()).isNotBlank();
                assertThat(back.path("signals").isArray()).isTrue();
                assertThat(back.path("signals").size()).isGreaterThan(0);
                assertThat(back.has("userWords")).isFalse();
                assertThat(back.has("aiNote")).isFalse();
            } catch (Exception ex) {
                throw new AssertionError("Seed card back_json is not valid JSON", ex);
            }
        }
    }

    private long firstReviewCardId(String token) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/reviews/board")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        JsonNode urgent = data.path("urgent");
        JsonNode source = urgent.size() > 0 ? urgent : data.path("due");
        return source.get(0).path("cardId").asLong();
    }

    private long reviewCard(String token, long cardId) throws Exception {
        MvcResult start = mockMvc.perform(post("/api/reviews/start")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("cardIds", List.of(cardId)))))
                .andExpect(status().isOk())
                .andReturn();
        long itemId = objectMapper.readTree(start.getResponse().getContentAsString())
                .path("data").path("items").get(0).path("id").asLong();
        mockMvc.perform(post("/api/reviews/items/" + itemId + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "answer", "我把触发条件、状态变化和最后的结果按因果顺序讲清楚了。"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completed").value(true))
                .andExpect(jsonPath("$.data.result").value("solid"));
        return itemId;
    }

    private long itemOwner(long itemId) {
        return jdbcTemplate.queryForObject(
                "SELECT user_id FROM tutor_review_items WHERE id = ?",
                Long.class,
                itemId
        );
    }

    private int countRows(String table, String column, long id) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, id);
        return count == null ? 0 : count;
    }
}
