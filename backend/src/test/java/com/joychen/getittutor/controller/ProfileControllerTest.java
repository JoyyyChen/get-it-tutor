package com.joychen.getittutor.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.service.GuestCleanupService;
import com.joychen.getittutor.service.GuestRateLimiter;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfileControllerTest {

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

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        guestRateLimiter.reset();
    }

    @Test
    void metadataAndCumulativeVocabPreviewWorkAndRejectInvalidInput() throws Exception {
        AuthSession alice = registerUser("alice", "Password123");

        mockMvc.perform(get("/api/profile/metadata")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.domains", hasSize(6)))
                .andExpect(jsonPath("$.data.languageOptions", hasItem("Python")))
                .andExpect(jsonPath("$.data.scaffoldOptions", hasSize(3)))
                .andExpect(jsonPath("$.data.scaffoldOptions[0].code").value("analogy"))
                .andExpect(jsonPath("$.data.defaultBannedWords").isArray());

        Map<String, String> tiers = new LinkedHashMap<>();
        tiers.put("code", "L2");
        tiers.put("dsa", "L1");
        tiers.put("systems", "L0");
        tiers.put("network", "L3");
        tiers.put("database", "L1");
        tiers.put("tooling", "L1");

        MvcResult previewRes = mockMvc.perform(post("/api/profile/vocab-preview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("tiers", tiers))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.domains.systems", hasSize(0)))
                .andExpect(jsonPath("$.data.domains.code", hasItem("变量")))
                .andExpect(jsonPath("$.data.domains.code", hasItem("泛型")))
                .andExpect(jsonPath("$.data.domains.network", hasItem("IP 地址")))
                .andExpect(jsonPath("$.data.domains.network", hasItem("TCP 与 UDP")))
                .andExpect(jsonPath("$.data.domains.network", hasItem("TIME_WAIT 与 2MSL")))
                .andReturn();
        assertThat(previewRes.getResponse().getStatus()).isEqualTo(200);

        // Invalid domain -> 400
        mockMvc.perform(post("/api/profile/vocab-preview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("tiers", Map.of("unknown", "L1")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // Invalid tier -> 400
        mockMvc.perform(post("/api/profile/vocab-preview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("tiers", Map.of("code", "L9")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void uninitializedUserGetsDefaultBaselineAndCannotPatchTierOrPutRules() throws Exception {
        AuthSession alice = registerUser("alice", "Password123");

        mockMvc.perform(get("/api/profile/baseline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.initialized").value(false))
                .andExpect(jsonPath("$.data.bannedWords").isArray())
                .andExpect(jsonPath("$.data.tiers.code").value("L1"));

        mockMvc.perform(patch("/api/profile/tier")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("domain", "network", "tier", "L2"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(put("/api/profile/rules")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bannedWords", List.of(Map.of("bad", "显然", "good", "可以推导出", "except", "")),
                                "boundaries", List.of("会用不等于理解底层")
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void firstTimeSaveBaselineInitializesProfileCreatesUnknownPointsAndRejectsInvalidPayloads() throws Exception {
        AuthSession alice = registerUser("alice", "Password123");

        // Missing domain -> 400
        mockMvc.perform(put("/api/profile/baseline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tiers", Map.of("code", "L2"),
                                "scaffolds", List.of("analogy")
                        ))))
                .andExpect(status().isBadRequest());

        // Invalid scaffold -> 400
        mockMvc.perform(put("/api/profile/baseline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tiers", buildValidTiers("L2", "L1", "L0", "L1", "L2", "L1"),
                                "scaffolds", List.of("invalid_scaffold")
                        ))))
                .andExpect(status().isBadRequest());

        // Valid save baseline (systems is L0 so unchecked systems terms should be ignored)
        Map<String, Object> savePayload = new LinkedHashMap<>();
        savePayload.put("tiers", buildValidTiers("L2", "L1", "L0", "L1", "L2", "L1"));
        savePayload.put("languages", List.of("Java", "Python"));
        savePayload.put("scaffolds", List.of("analogy", "diagram"));
        savePayload.put("uncheckedVocab", Map.of(
                "database", List.of("事务"),
                "systems", List.of("内存")
        ));
        savePayload.put("bannedWords", List.of(
                Map.of("bad", "颗粒度", "good", "细致程度", "except", "粒度（如锁粒度）")
        ));
        savePayload.put("boundaries", List.of("会写 SQL 不等于理解 MVCC"));

        mockMvc.perform(put("/api/profile/baseline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(savePayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.initialized").value(true))
                .andExpect(jsonPath("$.data.tiers.database").value("L2"))
                .andExpect(jsonPath("$.data.uncheckedVocab.database[0]").value("事务"))
                .andExpect(jsonPath("$.data.uncheckedVocab.systems").doesNotExist());

        // /api/auth/me now returns profileInitialized = true
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profileInitialized").value(true));

        // Knowledge point "事务" was created with status = unknown and domain database
        Map<String, Object> kp = jdbcTemplate.queryForMap(
                "SELECT name, status, CAST(domains_json AS VARCHAR) AS domains_text FROM tutor_knowledge_points WHERE user_id = ? AND name = ?",
                alice.userId(), "事务");
        assertThat(kp.get("status")).isEqualTo("unknown");
        assertThat(kp.get("domains_text").toString()).contains("database");

        // Systems was L0 so "内存" must NOT have been inserted
        Integer memCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_knowledge_points WHERE user_id = ? AND name = ?",
                Integer.class, alice.userId(), "内存");
        assertThat(memCount).isZero();
    }

    @Test
    void reSavingBaselinePreservesMasteredPointsAndCardsAndCleansDeselectedUnknownPlaceholders() throws Exception {
        AuthSession guest = createGuest("10.10.0.1");

        // Verify guest starts with 5 seed points including mastered "写时复制 (Copy-on-Write)" and 3 cards
        Integer cardsBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_review_cards WHERE user_id = ?", Integer.class, guest.userId());
        assertThat(cardsBefore).isEqualTo(3);

        // First re-save: uncheck "写时复制 (Copy-on-Write)" (existing mastered!) and "事务" (new unknown)
        Map<String, Object> firstResave = new LinkedHashMap<>();
        firstResave.put("tiers", buildValidTiers("L2", "L2", "L3", "L2", "L2", "L2"));
        firstResave.put("languages", List.of("Java"));
        firstResave.put("scaffolds", List.of("analogy", "code_trace"));
        firstResave.put("uncheckedVocab", Map.of(
                "systems", List.of("写时复制 (Copy-on-Write)"),
                "database", List.of("事务")
        ));
        firstResave.put("bannedWords", List.of(Map.of("bad", "显然", "good", "可以推导出", "except", "")));
        firstResave.put("boundaries", List.of("边界一"));

        mockMvc.perform(put("/api/profile/baseline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guest.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(firstResave)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.initialized").value(true));

        // Mastered point MUST remain mastered and all 3 review cards MUST remain intact
        String cowStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM tutor_knowledge_points WHERE user_id = ? AND name = ?",
                String.class, guest.userId(), "写时复制 (Copy-on-Write)");
        assertThat(cowStatus).isEqualTo("mastered");
        Integer cardsAfter = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_review_cards WHERE user_id = ?", Integer.class, guest.userId());
        assertThat(cardsAfter).isEqualTo(3);

        // "事务" was created as unknown
        String txStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM tutor_knowledge_points WHERE user_id = ? AND name = ?",
                String.class, guest.userId(), "事务");
        assertThat(txStatus).isEqualTo("unknown");

        // Second re-save: deselect both "事务" and "写时复制 (Copy-on-Write)"
        firstResave.put("uncheckedVocab", Map.of());
        mockMvc.perform(put("/api/profile/baseline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guest.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(firstResave)))
                .andExpect(status().isOk());

        // "事务" (unknown placeholder) MUST be deleted
        Integer txCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_knowledge_points WHERE user_id = ? AND name = ?",
                Integer.class, guest.userId(), "事务");
        assertThat(txCount).isZero();

        // "写时复制 (Copy-on-Write)" (mastered) MUST NOT be deleted
        Integer cowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_knowledge_points WHERE user_id = ? AND name = ? AND status = 'mastered'",
                Integer.class, guest.userId(), "写时复制 (Copy-on-Write)");
        assertThat(cowCount).isEqualTo(1);
    }

    @Test
    void patchTierAndPutRulesWorkAndValidateInputs() throws Exception {
        AuthSession guest = createGuest("10.10.0.2");

        // Patch single domain tier
        mockMvc.perform(patch("/api/profile/tier")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guest.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("domain", "network", "tier", "L2"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tiers.network").value("L2"))
                .andExpect(jsonPath("$.data.tiers.code").value("L2"))
                .andExpect(jsonPath("$.data.tiers.systems").value("L1"));

        // Put rules with valid rules
        Map<String, Object> rulesPayload = Map.of(
                "bannedWords", List.of(
                        Map.of("bad", "心智负担", "good", "要记的东西多", "except", ""),
                        Map.of("bad", "颗粒度", "good", "细致程度", "except", "锁粒度")
                ),
                "boundaries", List.of("懂 TCP 握手不等于懂拥塞控制")
        );
        mockMvc.perform(put("/api/profile/rules")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guest.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(rulesPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bannedWords", hasSize(2)))
                .andExpect(jsonPath("$.data.boundaries[0]").value("懂 TCP 握手不等于懂拥塞控制"));

        // Verify persistence via GET
        mockMvc.perform(get("/api/profile/baseline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guest.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tiers.network").value("L2"))
                .andExpect(jsonPath("$.data.bannedWords[1].except").value("锁粒度"))
                .andExpect(jsonPath("$.data.boundaries[0]").value("懂 TCP 握手不等于懂拥塞控制"));

        // Put rules missing good -> 400
        mockMvc.perform(put("/api/profile/rules")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guest.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bannedWords", List.of(Map.of("bad", "喂给", "good", "")),
                                "boundaries", List.of()
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void twoGuestsModifyBaselinesIndependentlyAndExpiredGuestCascadesCleanly() throws Exception {
        AuthSession guestA = createGuest("10.10.0.10");
        AuthSession guestB = createGuest("10.10.0.11");

        // Guest A modifies systems tier to L3 and adds boundary + saves an unknown point
        mockMvc.perform(patch("/api/profile/tier")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guestA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("domain", "systems", "tier", "L3"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tiers.systems").value("L3"));

        mockMvc.perform(put("/api/profile/rules")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guestA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bannedWords", List.of(Map.of("bad", "赋能", "good", "帮助", "except", "")),
                                "boundaries", List.of("游客A自定义边界")
                        ))))
                .andExpect(status().isOk());

        // Guest B must remain completely unaffected
        mockMvc.perform(get("/api/profile/baseline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guestB.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tiers.systems").value("L1"))
                .andExpect(jsonPath("$.data.boundaries", hasItem("会写 SQL CRUD 不等于理解 InnoDB 间隙锁与 MVCC")));

        // Expire Guest A and run cleanup
        TutorUser guestAEntity = tutorUserMapper.selectById(guestA.userId());
        guestAEntity.setExpiresAt(OffsetDateTime.now().minusMinutes(5));
        tutorUserMapper.updateById(guestAEntity);

        int cleaned = guestCleanupService.cleanupExpiredGuests();
        assertThat(cleaned).isEqualTo(1);

        Integer aProfiles = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_profiles WHERE user_id = ?", Integer.class, guestA.userId());
        Integer aPoints = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_knowledge_points WHERE user_id = ?", Integer.class, guestA.userId());
        assertThat(aProfiles).isZero();
        assertThat(aPoints).isZero();

        // Guest B profile remains intact
        mockMvc.perform(get("/api/profile/baseline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + guestB.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.initialized").value(true));
    }

    private Map<String, String> buildValidTiers(
            String code, String dsa, String systems, String network, String database, String tooling
    ) {
        Map<String, String> tiers = new LinkedHashMap<>();
        tiers.put("code", code);
        tiers.put("dsa", dsa);
        tiers.put("systems", systems);
        tiers.put("network", network);
        tiers.put("database", database);
        tiers.put("tooling", tooling);
        return tiers;
    }

    private AuthSession registerUser(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        return new AuthSession(data.path("user").path("id").asLong(), data.path("token").asText());
    }

    private AuthSession createGuest(String ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/guest")
                        .header("X-Forwarded-For", ip))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        return new AuthSession(data.path("user").path("id").asLong(), data.path("token").asText());
    }

    private record AuthSession(long userId, String token) {
    }
}
