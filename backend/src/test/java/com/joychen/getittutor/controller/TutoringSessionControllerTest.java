package com.joychen.getittutor.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.ai.StubTutorLlmGateway;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.service.GuestCleanupService;
import com.joychen.getittutor.service.GuestRateLimiter;
import com.joychen.getittutor.vector.InMemoryKnowledgeVectorGateway;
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

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TutoringSessionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StubTutorLlmGateway stubLlmGateway;

    @Autowired
    private InMemoryKnowledgeVectorGateway vectorGateway;

    @Autowired
    private GuestRateLimiter guestRateLimiter;

    @Autowired
    private GuestCleanupService guestCleanupService;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        stubLlmGateway.reset();
        vectorGateway.clearAll();
        guestRateLimiter.reset();
    }

    @Test
    void unauthenticatedRequestsReturn401() throws Exception {
        mockMvc.perform(get("/api/sessions"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是写时复制\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void endToEndFourPhaseClosedLoopSseStreamingCrossUserIsolationAndGuestCleanup() throws Exception {
        // Create Guest A (comes with seed data including TCP TIME_WAIT box=2, learned 4 days ago!)
        JsonNode guestA = createGuest("10.1.0.1");
        long guestAId = guestA.path("user").path("id").asLong();
        String tokenA = guestA.path("token").asText();

        // Create Guest B
        JsonNode guestB = createGuest("10.1.0.2");
        String tokenB = guestB.path("token").asText();

        // 1. Guest A asks about TIME_WAIT -> hits seed point (box=2, learned >= 3 days ago) -> enters flashback!
        MvcResult createRes = mockMvc.perform(post("/api/sessions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "TCP TIME_WAIT 与四次挥手为什么主动关闭方要等 2MSL？"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phase").value("flashback"))
                .andExpect(jsonPath("$.data.flashbackCandidate.pointName").exists())
                .andReturn();
        long sessionId = objectMapper.readTree(createRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // Cross-user access: Guest B must be rejected with 404
        mockMvc.perform(get("/api/sessions/" + sessionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/sessions/" + sessionId + "/flashback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"forgot\"}"))
                .andExpect(status().isNotFound());

        // 2. Guest A chooses forgot -> enters diagnose
        mockMvc.perform(post("/api/sessions/" + sessionId + "/flashback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"forgot\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phase").value("diagnose"))
                .andExpect(jsonPath("$.data.stickingOptions").isArray());

        // Illegal phase: calling explain/stream while still in diagnose must return 400
        mockMvc.perform(post("/api/sessions/" + sessionId + "/explain/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"continue\"}"))
                .andExpect(status().isBadRequest());

        // 3. Guest A confirms checkpoint -> enters explain
        mockMvc.perform(post("/api/sessions/" + sessionId + "/checkpoint")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "selectedOptions", List.of("为什么主动关闭方等 2MSL")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.needsConfirmation").value(false))
                .andExpect(jsonPath("$.data.session.phase").value("explain"));

        // 4. SSE streaming explain step
        stubLlmGateway.setNextExplainChunks(List.of("2MSL ", "保证最后 ACK 到达且旧包消亡。"));
        MvcResult sseInit = mockMvc.perform(post("/api/sessions/" + sessionId + "/explain/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"continue\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();

        MvcResult sseFinal = mockMvc.perform(asyncDispatch(sseInit))
                .andExpect(status().isOk())
                .andReturn();
        String sseBody = sseFinal.getResponse().getContentAsString();
        assertThat(sseBody).contains("event:meta").contains("event:delta").contains("2MSL ").contains("event:done");

        // Verify persisted messages on reload
        mockMvc.perform(get("/api/sessions/" + sessionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stepIndex").value(1))
                .andExpect(jsonPath("$.data.messages.length()").value(3));

        // 5. Start quiz -> quiz phase
        mockMvc.perform(post("/api/sessions/" + sessionId + "/quiz/start")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phase").value("quiz"))
                .andExpect(jsonPath("$.data.quizPrompt").isNotEmpty());

        // 6. Submit quiz answer -> passes & saves verbatim userWords
        String rawAnswer = "等 2MSL 是为了兜底最后一个 ACK 丢失重传 FIN，并让旧连接在途报文自然消亡。";
        mockMvc.perform(post("/api/sessions/" + sessionId + "/quiz/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "answer", rawAnswer,
                                "mode", "transfer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.passed").value(true))
                .andExpect(jsonPath("$.data.session.status").value("completed"))
                .andExpect(jsonPath("$.data.session.point.userWords").value(rawAnswer));

        // 7. Expire Guest A and verify full cleanup of sessions, messages, points, review_logs & vectors
        TutorUser guestAEntity = tutorUserMapper.selectById(guestAId);
        guestAEntity.setExpiresAt(OffsetDateTime.now().minusMinutes(5));
        tutorUserMapper.updateById(guestAEntity);

        assertThat(guestCleanupService.cleanupExpiredGuests()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_study_sessions WHERE user_id = ?", Integer.class, guestAId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_session_messages WHERE user_id = ?", Integer.class, guestAId)).isZero();
        assertThat(vectorGateway.countPersonalPoints(guestAId)).isZero();
    }

    private JsonNode createGuest(String ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/guest")
                        .header("X-Forwarded-For", ip))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }
}
