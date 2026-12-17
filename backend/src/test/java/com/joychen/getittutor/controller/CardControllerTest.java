package com.joychen.getittutor.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.joychen.getittutor.ai.StubTutorLlmGateway;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorStudySession;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorStudySessionMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.model.CardBackContent;
import com.joychen.getittutor.security.JwtUtil;
import com.joychen.getittutor.service.CardService;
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

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CardControllerTest {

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
    private TutorStudySessionMapper studySessionMapper;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private StubTutorLlmGateway stubTutorLlmGateway;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        stubTutorLlmGateway.reset();
    }

    @Test
    void unauthenticatedRequestsToAllCardEndpointsReturn401() throws Exception {
        mockMvc.perform(get("/api/cards")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/cards/candidates")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/cards/1")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/cards/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pointIds\":[1]}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/cards/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cards\":[]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void previewEditConfirmListAndDetailClosedLoopWorksThroughJwtEndpoints() throws Exception {
        TutorUser user = createUser("controller_e2e");
        String token = jwtUtil.generateToken(user);
        TutorKnowledgePoint point = createPoint(user.getId(), "控制器测试知识点", "learned",
                List.of("systems"), 2);
        point.setUserWords("控制器测试的学习者原话");
        point.setAiNote("控制器测试的 AI 纠正");
        knowledgePointMapper.updateById(point);

        JsonNode candidates = getJson("/api/cards/candidates", token, HttpStatus.OK).path("data");
        assertThat(candidates.path("candidates")).hasSize(1);
        JsonNode candidate = candidates.path("candidates").get(0);
        assertThat(candidate.path("eligible").asBoolean()).isTrue();
        assertThat(candidate.path("hasCard").asBoolean()).isFalse();
        assertThat(candidate.path("existingCardId").isNull()).isTrue();

        MvcResult previewResult = mockMvc.perform(post("/api/cards/preview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("pointIds", List.of(point.getId())))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode preview = objectMapper.readTree(previewResult.getResponse().getContentAsString())
                .path("data").path("cards").get(0);
        assertThat(preview.path("action").asText()).isEqualTo("create");
        assertThat(preview.path("existingCardId").isNull()).isTrue();
        assertThat(preview.path("title").asText()).isNotBlank();
        assertThat(preview.path("front").asText()).isNotBlank();
        assertThat(preview.path("back").path("standard").asText()).isNotBlank();
        assertThat(preview.path("back").path("causalChain").size()).isGreaterThan(0);
        assertThat(preview.path("back").path("userWords").asText()).isEqualTo("控制器测试的学习者原话");
        assertThat(preview.path("back").path("aiNote").asText()).isEqualTo("控制器测试的 AI 纠正");
        assertThat(dbCardCount(user.getId())).isZero();

        // Simulate a user editing the preview in the browser; the submitted back object
        // still contains read-only userWords/aiNote fields and those must never be persisted.
        ObjectNode editedPreview = (ObjectNode) preview.deepCopy();
        editedPreview.put("title", "用户在预览中修改后的标题");
        ((ObjectNode) editedPreview.path("back")).put("misconception", "用户在预览中修改后的误区");
        ObjectNode confirmItem = objectMapper.createObjectNode();
        confirmItem.put("primaryPointId", editedPreview.path("primaryPointId").asLong());
        confirmItem.set("relatedPointIds", editedPreview.path("relatedPointIds"));
        confirmItem.put("slug", editedPreview.path("slug").asText());
        confirmItem.put("title", editedPreview.path("title").asText());
        confirmItem.put("front", editedPreview.path("front").asText());
        confirmItem.set("back", editedPreview.path("back"));
        ObjectNode confirmBody = objectMapper.createObjectNode();
        confirmBody.set("cards", objectMapper.createArrayNode().add(confirmItem));

        MvcResult confirmResult = mockMvc.perform(post("/api/cards/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(confirmBody)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode saved = objectMapper.readTree(confirmResult.getResponse().getContentAsString())
                .path("data").path("cards").get(0);
        long cardId = saved.path("id").asLong();
        assertThat(cardId).isPositive();
        assertThat(saved.path("title").asText()).isEqualTo("用户在预览中修改后的标题");
        assertThat(saved.path("back").path("misconception").asText()).isEqualTo("用户在预览中修改后的误区");
        assertThat(saved.path("back").path("userWords").asText()).isEqualTo("控制器测试的学习者原话");
        assertThat(saved.path("back").path("aiNote").asText()).isEqualTo("控制器测试的 AI 纠正");
        assertThat(dbCardCount(user.getId())).isEqualTo(1);

        String storedBack = jdbcTemplate.queryForObject(
                "SELECT back_json FROM tutor_review_cards WHERE id = ?", String.class, cardId);
        assertThat(storedBack).doesNotContain("\"userWords\"").doesNotContain("\"aiNote\"");
        TutorKnowledgePoint afterSave = knowledgePointMapper.selectById(point.getId());
        assertThat(afterSave.getStatus()).isEqualTo("learned");
        assertThat(afterSave.getBox()).isEqualTo(2);

        JsonNode list = getJson("/api/cards?keyword=" + "控制器测试" + "&domain=systems",
                token, HttpStatus.OK).path("data");
        assertThat(list.path("cards")).hasSize(1);
        assertThat(list.path("cards").get(0).path("id").asLong()).isEqualTo(cardId);
        assertThat(list.path("cards").get(0).path("title").asText()).isEqualTo("用户在预览中修改后的标题");

        JsonNode detail = getJson("/api/cards/" + cardId, token, HttpStatus.OK).path("data");
        assertThat(detail.path("id").asLong()).isEqualTo(cardId);
        assertThat(detail.path("front").asText()).isNotBlank();
        assertThat(detail.path("back").path("standard").asText()).isNotBlank();
        assertThat(detail.path("back").path("userWords").asText()).isEqualTo("控制器测试的学习者原话");

        JsonNode candidatesAfterSave = getJson("/api/cards/candidates", token, HttpStatus.OK)
                .path("data").path("candidates");
        assertThat(candidatesAfterSave.get(0).path("hasCard").asBoolean()).isTrue();
        assertThat(candidatesAfterSave.get(0).path("existingCardId").asLong()).isEqualTo(cardId);

        TutorKnowledgePoint latestPoint = knowledgePointMapper.selectById(point.getId());
        latestPoint.setUserWords("控制器测试更新后的原话");
        latestPoint.setAiNote("控制器测试更新后的 AI 纠正");
        knowledgePointMapper.updateById(latestPoint);

        JsonNode updatedDetail = getJson("/api/cards/" + cardId, token, HttpStatus.OK).path("data");
        assertThat(updatedDetail.path("back").path("userWords").asText()).isEqualTo("控制器测试更新后的原话");
        assertThat(updatedDetail.path("back").path("aiNote").asText()).isEqualTo("控制器测试更新后的 AI 纠正");
    }

    @Test
    void ineligiblePointAndInvalidPointSelectionsReturn400WithoutWritingCards() throws Exception {
        TutorUser user = createUser("controller_validation");
        String token = jwtUtil.generateToken(user);
        TutorKnowledgePoint parked = createPoint(user.getId(), "尚未学会的知识点", "parked",
                List.of("systems"), 1);
        stubTutorLlmGateway.setThrowParseError(true);

        JsonNode previewError = postJson("/api/cards/preview",
                Map.of("pointIds", List.of(parked.getId())), token, HttpStatus.BAD_REQUEST);
        assertThat(previewError.path("message").asText()).contains(CardService.INELIGIBLE_MESSAGE);

        ObjectNode confirmBody = objectMapper.createObjectNode();
        confirmBody.set("cards", objectMapper.createArrayNode().add(validConfirmItem(
                parked.getId(), "未学会卡片", "正面", List.of())));
        JsonNode confirmError = postJson("/api/cards/confirm", confirmBody, token, HttpStatus.BAD_REQUEST);
        assertThat(confirmError.path("message").asText()).contains(CardService.INELIGIBLE_MESSAGE);

        postJson("/api/cards/preview", Map.of("pointIds", List.of()), token, HttpStatus.BAD_REQUEST);
        postJson("/api/cards/preview",
                Map.of("pointIds", List.of(1L, 2L, 3L, 4L, 5L, 6L)),
                token, HttpStatus.BAD_REQUEST);
        assertThat(dbCardCount(user.getId())).isZero();
    }

    @Test
    void crossUserReadPreviewConfirmRelatedPointAndSessionAreRejected() throws Exception {
        TutorUser userA = createUser("controller_owner");
        TutorUser userB = createUser("controller_intruder");
        String tokenA = jwtUtil.generateToken(userA);
        String tokenB = jwtUtil.generateToken(userB);
        TutorKnowledgePoint pointA = createPoint(userA.getId(), "用户 A 的知识点", "learned",
                List.of("systems"), 2);
        TutorKnowledgePoint pointB = createPoint(userB.getId(), "用户 B 的知识点", "learned",
                List.of("systems"), 2);
        TutorReviewCard cardA = insertCard(userA, pointA, "card-a");
        TutorStudySession sessionA = createSession(userA, pointA);

        stubTutorLlmGateway.setThrowParseError(true);

        getJson("/api/cards/" + cardA.getId(), tokenB, HttpStatus.NOT_FOUND);
        postJson("/api/cards/preview",
                Map.of("pointIds", List.of(pointA.getId())), tokenB, HttpStatus.NOT_FOUND);
        postJson("/api/cards/preview",
                Map.of("pointIds", List.of(pointB.getId()), "sessionId", sessionA.getId()),
                tokenB, HttpStatus.NOT_FOUND);

        ObjectNode foreignRelatedBody = objectMapper.createObjectNode();
        foreignRelatedBody.set("cards", objectMapper.createArrayNode().add(validConfirmItem(
                pointB.getId(), "冒用他人关联点", "正面", List.of(pointA.getId()))));
        postJson("/api/cards/confirm", foreignRelatedBody, tokenB, HttpStatus.NOT_FOUND);

        ObjectNode foreignPrimaryBody = objectMapper.createObjectNode();
        foreignPrimaryBody.set("cards", objectMapper.createArrayNode().add(validConfirmItem(
                pointA.getId(), "冒用他人主知识点", "正面", List.of())));
        postJson("/api/cards/confirm", foreignPrimaryBody, tokenB, HttpStatus.NOT_FOUND);

        JsonNode bCards = getJson("/api/cards", tokenB, HttpStatus.OK).path("data").path("cards");
        assertThat(bCards).isEmpty();
        assertThat(dbCardCount(userB.getId())).isZero();
        assertThat(dbCardCount(userA.getId())).isEqualTo(1);
        assertThat(getJson("/api/cards/" + cardA.getId(), tokenA, HttpStatus.OK)
                .path("data").path("id").asLong()).isEqualTo(cardA.getId());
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

    private ObjectNode validConfirmItem(Long primaryPointId,
                                        String title,
                                        String front,
                                        List<Long> relatedPointIds) {
        ObjectNode item = objectMapper.createObjectNode();
        item.put("primaryPointId", primaryPointId);
        item.set("relatedPointIds", objectMapper.valueToTree(relatedPointIds));
        item.put("slug", "controller-test-card");
        item.put("title", title);
        item.put("front", front);
        ObjectNode back = item.putObject("back");
        back.put("standard", "控制器测试标准说法");
        back.set("causalChain", objectMapper.valueToTree(List.of("控制器测试步骤一", "控制器测试步骤二")));
        back.put("diagram", "flowchart LR\n  A --> B");
        back.put("misconception", "控制器测试误区");
        back.put("reality", "控制器测试现实");
        back.set("signals", objectMapper.valueToTree(List.of("控制器测试信号")));
        return item;
    }

    private TutorUser createUser(String username) {
        TutorUser user = TutorUser.builder()
                .username(username)
                .passwordHash("not-a-real-password-hash")
                .isGuest(false)
                .createdAt(OffsetDateTime.now())
                .build();
        tutorUserMapper.insert(user);
        return user;
    }

    private TutorKnowledgePoint createPoint(Long userId,
                                            String name,
                                            String status,
                                            List<String> domains,
                                            int box) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorKnowledgePoint point = TutorKnowledgePoint.builder()
                .userId(userId)
                .name(name)
                .domainsJson(toJson(domains))
                .status(status)
                .evidence("能够解释「" + name + "」的触发条件与关键因果")
                .stickingPoint("只背结论，忽略触发条件")
                .keyMaterialJson(toJson(List.of("关键材料一", "关键材料二")))
                .signalsJson(toJson(List.of("同类题信号一")))
                .box(box)
                .createdAt(now)
                .updatedAt(now)
                .build();
        knowledgePointMapper.insert(point);
        return point;
    }

    private TutorReviewCard insertCard(TutorUser user, TutorKnowledgePoint point, String slug) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorReviewCard card = TutorReviewCard.builder()
                .userId(user.getId())
                .primaryPointId(point.getId())
                .relatedPointIdsJson("[]")
                .slug(slug)
                .title("用户 A 的私有卡片")
                .front("用户 A 的私有场景题")
                .backJson(new CardBackContent(
                        "用户 A 的标准说法",
                        List.of("用户 A 的步骤"),
                        "graph LR\n  A --> B",
                        "用户 A 的误区",
                        "用户 A 的真相",
                        List.of("用户 A 的信号")
                ).toJson(objectMapper))
                .createdAt(now)
                .updatedAt(now)
                .build();
        reviewCardMapper.insert(card);
        return card;
    }

    private TutorStudySession createSession(TutorUser user, TutorKnowledgePoint point) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorStudySession session = TutorStudySession.builder()
                .userId(user.getId())
                .pointId(point.getId())
                .phase("quiz")
                .question("用户 A 的私密会话问题")
                .contextJson("{}")
                .status("completed")
                .createdAt(now)
                .updatedAt(now)
                .build();
        studySessionMapper.insert(session);
        return session;
    }

    private int dbCardCount(Long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_review_cards WHERE user_id = ?", Integer.class, userId);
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
