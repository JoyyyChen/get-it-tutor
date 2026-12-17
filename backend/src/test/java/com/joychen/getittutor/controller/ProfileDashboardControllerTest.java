package com.joychen.getittutor.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.security.JwtUtil;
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

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfileDashboardControllerTest {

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
    private GuestCleanupService guestCleanupService;

    @Autowired
    private GuestRateLimiter guestRateLimiter;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        guestRateLimiter.reset();
    }

    @Test
    void authenticatedUserReceivesDashboardFields() throws Exception {
        TutorUser user = createUser("dash_http");
        LocalDate today = LocalDate.now();
        TutorKnowledgePoint learned = point(user, "已学会", "learned", List.of("code"), 2, today);
        TutorKnowledgePoint mastered = point(user, "已掌握", "mastered", List.of("database"), 3, today.plusDays(10));
        card(user, learned, "learned-card", toJson(List.of(mastered.getId())));

        mockMvc.perform(get("/api/profile/dashboard")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtUtil.generateToken(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.initialized").value(false))
                .andExpect(jsonPath("$.data.radar.axes.length()").value(6))
                .andExpect(jsonPath("$.data.radar.axes[0].key").value("code"))
                .andExpect(jsonPath("$.data.radar.axes[0].name").value("编程与代码"))
                .andExpect(jsonPath("$.data.radar.axes[1].key").value("dsa"))
                .andExpect(jsonPath("$.data.radar.axes[1].name").value("数据结构与算法"))
                .andExpect(jsonPath("$.data.radar.axes[2].key").value("systems"))
                .andExpect(jsonPath("$.data.radar.axes[2].name").value("操作系统与底层"))
                .andExpect(jsonPath("$.data.radar.axes[3].key").value("network"))
                .andExpect(jsonPath("$.data.radar.axes[3].name").value("计算机网络"))
                .andExpect(jsonPath("$.data.radar.axes[4].key").value("database"))
                .andExpect(jsonPath("$.data.radar.axes[4].name").value("数据库与存储"))
                .andExpect(jsonPath("$.data.radar.axes[5].key").value("tooling"))
                .andExpect(jsonPath("$.data.radar.axes[5].name").value("工程工具与部署"))
                .andExpect(jsonPath("$.data.radar.series.length()").value(6))
                .andExpect(jsonPath("$.data.radar.series[0].status").value("unknown"))
                .andExpect(jsonPath("$.data.radar.series[0].name").value("未知"))
                .andExpect(jsonPath("$.data.radar.series[1].status").value("in_progress"))
                .andExpect(jsonPath("$.data.radar.series[1].name").value("学习中"))
                .andExpect(jsonPath("$.data.radar.series[2].status").value("learned"))
                .andExpect(jsonPath("$.data.radar.series[2].name").value("新学会"))
                .andExpect(jsonPath("$.data.radar.series[2].values[0]").value(1))
                .andExpect(jsonPath("$.data.radar.series[3].status").value("mastered"))
                .andExpect(jsonPath("$.data.radar.series[3].name").value("已掌握"))
                .andExpect(jsonPath("$.data.radar.series[3].values[4]").value(1))
                .andExpect(jsonPath("$.data.radar.series[4].status").value("parked"))
                .andExpect(jsonPath("$.data.radar.series[4].name").value("已搁置"))
                .andExpect(jsonPath("$.data.radar.series[5].status").value("blocked"))
                .andExpect(jsonPath("$.data.radar.series[5].name").value("卡住"))
                .andExpect(jsonPath("$.data.radar.scaleMax").value(1))
                .andExpect(jsonPath("$.data.statusCounts.unknown").value(0))
                .andExpect(jsonPath("$.data.statusCounts.in_progress").value(0))
                .andExpect(jsonPath("$.data.statusCounts.learned").value(1))
                .andExpect(jsonPath("$.data.statusCounts.mastered").value(1))
                .andExpect(jsonPath("$.data.statusCounts.parked").value(0))
                .andExpect(jsonPath("$.data.statusCounts.blocked").value(0))
                .andExpect(jsonPath("$.data.cardCount").value(2))
                .andExpect(jsonPath("$.data.dueTodayCount").value(1));
    }

    @Test
    void missingOrInvalidJwtReturns401WithoutCounts() throws Exception {
        assertUnauthorized(mockMvc.perform(get("/api/profile/dashboard")).andReturn());

        MvcResult invalid = mockMvc.perform(get("/api/profile/dashboard")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-real-jwt"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertUnauthorized(invalid);
    }

    @Test
    void twoUsersCannotSeeEachOthersDashboardCounts() throws Exception {
        TutorUser alice = createUser("alice");
        TutorUser bob = createUser("bob");
        LocalDate later = LocalDate.now().plusDays(4);
        point(alice, "A1", "mastered", List.of("network"), 2, later);
        point(alice, "A2", "mastered", List.of("network"), 3, later);
        point(bob, "B1", "learned", List.of("database"), 1, later);

        JsonNode aliceData = dashboardData(jwtUtil.generateToken(alice));
        JsonNode bobData = dashboardData(jwtUtil.generateToken(bob));

        assertThat(cell(aliceData, "mastered", "network")).isEqualTo(2);
        assertThat(cell(aliceData, "learned", "database")).isZero();
        assertThat(aliceData.path("statusCounts").path("mastered").asInt()).isEqualTo(2);
        assertThat(aliceData.path("statusCounts").path("learned").asInt()).isZero();

        assertThat(cell(bobData, "learned", "database")).isEqualTo(1);
        assertThat(cell(bobData, "mastered", "network")).isZero();
        assertThat(bobData.path("statusCounts").path("learned").asInt()).isEqualTo(1);
        assertThat(bobData.path("statusCounts").path("mastered").asInt()).isZero();
    }

    @Test
    void expiredGuestCleanupHidesOnlyThatGuestsDashboard() throws Exception {
        JsonNode guestA = createGuest("10.8.0.1");
        JsonNode guestB = createGuest("10.8.0.2");
        long guestAId = guestA.path("user").path("id").asLong();
        long guestBId = guestB.path("user").path("id").asLong();
        String tokenA = guestA.path("token").asText();
        String tokenB = guestB.path("token").asText();

        MvcResult registered = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "dash_formal",
                                "password", "Password123"))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode formal = objectMapper.readTree(registered.getResponse().getContentAsString()).path("data");
        long formalId = formal.path("user").path("id").asLong();
        String formalToken = formal.path("token").asText();

        LocalDate later = LocalDate.now().plusDays(2);
        point(tutorUserMapper.selectById(guestBId), "游客B的额外记录", "learned", List.of("tooling"), 1, later);
        point(tutorUserMapper.selectById(formalId), "正式用户记录", "mastered", List.of("code"), 2, later);

        JsonNode beforeA = dashboardData(tokenA);
        JsonNode beforeB = dashboardData(tokenB);
        JsonNode beforeFormal = dashboardData(formalToken);
        assertThat(beforeA.path("cardCount").asInt()).isPositive();
        assertThat(cell(beforeB, "learned", "tooling")).isEqualTo(1);
        assertThat(cell(beforeFormal, "mastered", "code")).isEqualTo(1);

        TutorUser expired = tutorUserMapper.selectById(guestAId);
        expired.setExpiresAt(OffsetDateTime.now().minusMinutes(5));
        tutorUserMapper.updateById(expired);
        assertThat(guestCleanupService.cleanupExpiredGuests()).isEqualTo(1);

        MvcResult rejected = mockMvc.perform(get("/api/profile/dashboard")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertUnauthorized(rejected);
        assertThat(dashboardData(tokenB)).isEqualTo(beforeB);
        assertThat(dashboardData(formalToken)).isEqualTo(beforeFormal);
    }

    private JsonNode dashboardData(String token) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/profile/dashboard")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private JsonNode createGuest(String ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/guest")
                        .header("X-Forwarded-For", ip))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private int cell(JsonNode data, String status, String domain) {
        JsonNode axes = data.path("radar").path("axes");
        int axisIndex = -1;
        for (int i = 0; i < axes.size(); i++) {
            if (domain.equals(axes.get(i).path("key").asText())) {
                axisIndex = i;
                break;
            }
        }
        assertThat(axisIndex).isGreaterThanOrEqualTo(0);
        for (JsonNode series : data.path("radar").path("series")) {
            if (status.equals(series.path("status").asText())) {
                return series.path("values").get(axisIndex).asInt();
            }
        }
        throw new AssertionError("缺少状态序列: " + status);
    }

    private void assertUnauthorized(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("radar", "statusCounts", "cardCount", "dueTodayCount", "scaleMax");
        JsonNode json = objectMapper.readTree(body);
        assertThat(json.path("code").asInt()).isEqualTo(401);
        assertThat(json.has("data")).isFalse();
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
                                      LocalDate nextReviewDate) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorKnowledgePoint point = TutorKnowledgePoint.builder()
                .userId(user.getId())
                .name(name)
                .domainsJson(toJson(domains))
                .status(status)
                .keyMaterialJson("[]")
                .signalsJson("[]")
                .box(box)
                .nextReviewDate(nextReviewDate)
                .createdAt(now)
                .updatedAt(now)
                .build();
        knowledgePointMapper.insert(point);
        return point;
    }

    private TutorReviewCard card(TutorUser user, TutorKnowledgePoint point, String slug, String relatedJson) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorReviewCard card = TutorReviewCard.builder()
                .userId(user.getId())
                .primaryPointId(point.getId())
                .relatedPointIdsJson(relatedJson)
                .slug(slug)
                .title(slug)
                .front(slug + " 的场景题")
                .backJson("{}")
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
