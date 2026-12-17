package com.joychen.getittutor.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.ai.StubTutorLlmGateway;
import com.joychen.getittutor.dto.ProfileBaselineResponse;
import com.joychen.getittutor.dto.ProfileDashboardResponse;
import com.joychen.getittutor.dto.card.CardRequests;
import com.joychen.getittutor.dto.review.ReviewResponses;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorProfile;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorProfileMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest
@ActiveProfiles("test")
class ProfileDashboardServiceTest {

    @Autowired
    private ProfileDashboardService profileDashboardService;

    @Autowired
    private ProfileService profileService;

    @Autowired
    private CardService cardService;

    @Autowired
    private ReviewService reviewService;

    @Autowired
    private StubTutorLlmGateway stubTutorLlmGateway;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorProfileMapper tutorProfileMapper;

    @Autowired
    private TutorKnowledgePointMapper knowledgePointMapper;

    @Autowired
    private TutorReviewCardMapper reviewCardMapper;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        stubTutorLlmGateway.reset();
    }

    @Test
    void emptyDashboardReturnsSixAxesChineseNamesAndScaleOfOne() {
        TutorUser user = createUser("dash_empty");

        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());

        assertThat(dashboard.isInitialized()).isFalse();
        assertVocabulary(dashboard);
        assertThat(dashboard.getRadar().getScaleMax()).isEqualTo(1);
        assertMatrix(dashboard, Map.of());
        assertThat(dashboard.getStatusCounts()).containsExactly(
                Map.entry("unknown", 0),
                Map.entry("in_progress", 0),
                Map.entry("learned", 0),
                Map.entry("mastered", 0),
                Map.entry("parked", 0),
                Map.entry("blocked", 0));
        assertThat(dashboard.getCardCount()).isZero();
        assertThat(dashboard.getDueTodayCount()).isZero();
    }

    @Test
    void crossDomainPointsCountPerAxisAndEachPointCountsOnceInStatus() {
        TutorUser user = createUser("dash_cross");
        point(user, "P1", "mastered", List.of("database", "dsa"), 2, LocalDate.of(2026, 1, 2));
        point(user, "P2", "learned", List.of("database"), 1, LocalDate.of(2026, 1, 3));
        point(user, "P-unknown", "unknown", List.of("code"), 1, null);
        point(user, "P-progress", "in_progress", List.of("tooling"), 1, null);
        TutorUser other = createUser("dash_cross_other");
        point(other, "别人的掌握", "mastered", List.of("database"), 4, LocalDate.of(2026, 1, 4));

        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());

        assertVocabulary(dashboard);
        assertThat(dashboard.getRadar().getSeries()).hasSize(6);
        assertMatrix(dashboard, Map.of(
                "mastered|database", 1,
                "learned|database", 1,
                "mastered|dsa", 1,
                "unknown|code", 1,
                "in_progress|tooling", 1));
        assertThat(axisSum(dashboard, "database")).isEqualTo(2);
        assertThat(cell(dashboard, "learned", "dsa")).isZero();
        assertThat(dashboard.getStatusCounts()).containsExactly(
                Map.entry("unknown", 1),
                Map.entry("in_progress", 1),
                Map.entry("learned", 1),
                Map.entry("mastered", 1),
                Map.entry("parked", 0),
                Map.entry("blocked", 0));
        assertThat(dashboard.getCardCount()).isZero();
        assertThat(dashboard.getDueTodayCount()).isZero();
    }

    @Test
    void duplicateDomainsOnTheSamePointCountOnce() {
        TutorUser user = createUser("dash_dup");
        point(user, "P3", "in_progress", List.of("code", "code", " code "), 1, null);

        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());

        assertThat(cell(dashboard, "in_progress", "code")).isEqualTo(1);
        assertThat(dashboard.getStatusCounts()).containsEntry("in_progress", 1);
        assertThat(axisSum(dashboard, "code")).isEqualTo(1);
        assertMatrix(dashboard, Map.of("in_progress|code", 1));
    }

    @Test
    void emptyOrUnrecognizedDomainsAndStatusesStayOffTheRadar() {
        TutorUser user = createUser("dash_edges");
        point(user, "P4", "unknown", List.of(), 1, null);
        point(user, "P5", "parked", List.of("magic", "systems"), 1, null);
        point(user, "P-foo", "foo", List.of("network"), 1, null);
        point(user, "P-blank", "in_progress", List.of("", "  ", "magic"), 1, null);
        point(user, "P-blocked", "blocked", List.of("tooling"), 2, LocalDate.of(2026, 2, 2));

        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());

        assertVocabulary(dashboard);
        assertThat(dashboard.getRadar().getAxes()).extracting(ProfileDashboardResponse.Axis::getKey)
                .doesNotContain("magic");
        assertMatrix(dashboard, Map.of(
                "parked|systems", 1,
                "blocked|tooling", 1));
        assertThat(axisSum(dashboard, "network")).isZero();
        assertThat(dashboard.getStatusCounts()).containsExactly(
                Map.entry("unknown", 1),
                Map.entry("in_progress", 1),
                Map.entry("learned", 0),
                Map.entry("mastered", 0),
                Map.entry("parked", 1),
                Map.entry("blocked", 1));
    }

    @Test
    void scaleMaxIsTheLargestCellAcrossEverySeries() {
        TutorUser user = createUser("dash_scale");
        for (int i = 0; i < 5; i++) {
            point(user, "unknown-" + i, "unknown", List.of("network"), 1, null);
        }
        point(user, "learned-1", "learned", List.of("database"), 1, null);
        point(user, "learned-2", "learned", List.of("database"), 1, null);

        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());

        assertThat(dashboard.getRadar().getScaleMax()).isEqualTo(5);
        assertThat(cell(dashboard, "unknown", "network")).isEqualTo(5);
        assertThat(cell(dashboard, "learned", "database")).isEqualTo(2);
        assertThat(dashboard.getStatusCounts()).containsEntry("unknown", 5);
        assertThat(dashboard.getStatusCounts()).containsEntry("learned", 2);
    }

    @Test
    void readingDashboardDoesNotChangeStatusBoxOrNextReviewDate() {
        TutorUser user = createUser("dash_readonly");
        LocalDate nextReviewDate = LocalDate.of(2026, 4, 2);
        TutorKnowledgePoint point = point(user, "P1", "mastered", List.of("database", "dsa"), 3, nextReviewDate);
        Integer pointsBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_knowledge_points", Integer.class);

        profileDashboardService.getDashboard(user.getId());

        TutorKnowledgePoint stored = knowledgePointMapper.selectById(point.getId());
        assertThat(stored.getStatus()).isEqualTo("mastered");
        assertThat(stored.getBox()).isEqualTo(3);
        assertThat(stored.getNextReviewDate()).isEqualTo(nextReviewDate);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_knowledge_points", Integer.class)).isEqualTo(pointsBefore);
    }

    @Test
    void initializedFollowsSavedProfileAndRadarIgnoresBaselineTiers() {
        TutorUser uninitialized = createUser("dash_no_profile");
        point(uninitialized, "已有记录", "learned", List.of("code"), 1, null);

        ProfileBaselineResponse baseline = profileService.getBaseline(uninitialized.getId());
        ProfileDashboardResponse withoutProfile = profileDashboardService.getDashboard(uninitialized.getId());

        assertThat(baseline.getInitialized()).isFalse();
        assertThat(baseline.getTiers()).containsEntry("code", "L1").containsEntry("database", "L1");
        assertThat(withoutProfile.isInitialized()).isFalse();
        assertMatrix(withoutProfile, Map.of("learned|code", 1));

        TutorUser savedButOff = createUser("dash_profile_off");
        saveProfile(savedButOff, false, "L3");
        ProfileDashboardResponse notInitialized = profileDashboardService.getDashboard(savedButOff.getId());
        assertThat(notInitialized.isInitialized()).isFalse();
        assertThat(notInitialized.getRadar().getScaleMax()).isEqualTo(1);
        assertMatrix(notInitialized, Map.of());
        assertThat(tutorProfileMapper.selectById(savedButOff.getId()).getInitialized()).isFalse();

        TutorUser saved = createUser("dash_profile_on");
        saveProfile(saved, true, "L0");
        ProfileDashboardResponse initialized = profileDashboardService.getDashboard(saved.getId());
        assertThat(initialized.isInitialized()).isTrue();
        assertThat(initialized.getRadar().getScaleMax()).isEqualTo(1);
        assertMatrix(initialized, Map.of());
        assertThat(tutorProfileMapper.selectById(saved.getId()).getInitialized()).isTrue();
    }

    @Test
    void cardCountAddsPrimaryAndRelatedAppearancesAcrossCards() {
        TutorUser user = createUser("dash_cards");
        TutorKnowledgePoint p1 = point(user, "P1", "learned", List.of("database"), 1, null);
        TutorKnowledgePoint p2 = point(user, "P2", "mastered", List.of("network"), 1, null);
        TutorKnowledgePoint p3 = point(user, "P3", "learned", List.of("systems"), 1, null);
        card(user, p1, "c1", toJson(List.of(p2.getId(), p3.getId())));
        card(user, p2, "c2", "[]");
        TutorUser other = createUser("dash_cards_other");
        TutorKnowledgePoint foreign = point(other, "别人的卡", "learned", List.of("code"), 1, null);
        card(other, foreign, "other", toJson(List.of(p1.getId(), p2.getId(), p3.getId())));

        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());

        assertThat(dashboard.getCardCount()).isEqualTo(4);
    }

    @Test
    void relatedListIsCountedAsStoredWithoutDroppingDuplicatesOrMissingIds() {
        TutorUser user = createUser("dash_raw_related");
        TutorKnowledgePoint primary = point(user, "主知识点", "learned", List.of("code"), 1, null);
        TutorKnowledgePoint related = point(user, "关联知识点", "mastered", List.of("dsa"), 1, null);
        String stored = "[" + related.getId() + "," + related.getId() + "," + primary.getId() + ",999999]";
        card(user, primary, "raw", stored);

        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());

        assertThat(dashboard.getCardCount()).isEqualTo(5);
    }

    @Test
    void knowledgePointsWithoutSavedCardsHaveZeroCardCount() {
        TutorUser user = createUser("dash_nocard");
        point(user, "未制卡", "learned", List.of("database"), 1, LocalDate.now().minusDays(1));

        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());
        ReviewResponses.BoardResponse board = reviewService.getReviewBoard(user.getId(), null, null);

        assertThat(dashboard.getCardCount()).isZero();
        assertThat(board.getUncardedDuePoints()).hasSize(1);
        assertThat(dashboard.getDueTodayCount()).isEqualTo(board.getDueTodayCount()).isZero();
    }

    @Test
    void unsavedCardPreviewDoesNotIncreaseCardCount() {
        TutorUser user = createUser("dash_preview");
        TutorKnowledgePoint point = point(user, "只预览", "learned", List.of("code"), 1, LocalDate.now().minusDays(1));

        assertThat(cardService.previewCards(user.getId(), CardRequests.PreviewRequest.builder()
                .pointIds(List.of(point.getId()))
                .build()).getCards()).hasSize(1);

        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());
        ReviewResponses.BoardResponse board = reviewService.getReviewBoard(user.getId(), null, null);
        Integer savedCards = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tutor_review_cards WHERE user_id = ?",
                Integer.class,
                user.getId());

        assertThat(savedCards).isZero();
        assertThat(dashboard.getCardCount()).isZero();
        assertThat(board.getUncardedDuePoints()).hasSize(1);
        assertThat(dashboard.getDueTodayCount()).isEqualTo(board.getDueTodayCount()).isZero();
    }

    @Test
    void dueTodayCountMatchesUnfilteredBoardForFourCards() {
        TutorUser user = createUser("dash_due");
        LocalDate today = LocalDate.now();
        TutorKnowledgePoint c1 = point(user, "C1", "learned", List.of("database"), 2, today.minusDays(1));
        TutorKnowledgePoint c2 = point(user, "C2", "mastered", List.of("network"), 3, today);
        TutorKnowledgePoint c3 = point(user, "C3", "mastered", List.of("systems", "database"), 4, today);
        TutorKnowledgePoint c4 = point(user, "C4", "mastered", List.of("systems"), 5, today.plusDays(10));
        point(user, "未制卡到期", "learned", List.of("code"), 1, today.minusDays(1));
        card(user, c1, "c1", "[]");
        card(user, c2, "c2", "[]");
        card(user, c3, "c3", "[]");
        card(user, c4, "c4", "[]");

        ReviewResponses.BoardResponse board = reviewService.getReviewBoard(user.getId(), null, null);
        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());
        int domainSum = board.getByDomain().stream()
                .mapToInt(ReviewResponses.DomainSummaryDto::getDueCount)
                .sum();

        assertThat(board.getDueTodayCount()).isEqualTo(3);
        assertThat(domainSum).isEqualTo(4);
        assertThat(board.getUncardedDuePoints()).hasSize(1);
        assertThat(dashboard.getDueTodayCount()).isEqualTo(board.getDueTodayCount());
        assertThat(dashboard.getCardCount()).isEqualTo(4);
    }

    @Test
    void nullNextReviewDateMatchesUnfilteredBoard() {
        TutorUser user = createUser("dash_null_due");
        TutorKnowledgePoint point = point(user, "空日期", "learned", List.of("code"), 1, null);
        card(user, point, "null-date", "[]");

        ReviewResponses.BoardResponse board = reviewService.getReviewBoard(user.getId(), null, null);
        ProfileDashboardResponse dashboard = profileDashboardService.getDashboard(user.getId());

        assertThat(board.getDueTodayCount()).isEqualTo(1);
        assertThat(dashboard.getDueTodayCount()).isEqualTo(board.getDueTodayCount());
    }

    private void assertVocabulary(ProfileDashboardResponse dashboard) {
        assertThat(dashboard.getRadar().getAxes())
                .extracting(ProfileDashboardResponse.Axis::getKey, ProfileDashboardResponse.Axis::getName)
                .containsExactly(
                        tuple("code", "编程与代码"),
                        tuple("dsa", "数据结构与算法"),
                        tuple("systems", "操作系统与底层"),
                        tuple("network", "计算机网络"),
                        tuple("database", "数据库与存储"),
                        tuple("tooling", "工程工具与部署"));
        assertThat(dashboard.getRadar().getSeries())
                .extracting(ProfileDashboardResponse.Series::getStatus, ProfileDashboardResponse.Series::getName)
                .containsExactly(
                        tuple("unknown", "未知"),
                        tuple("in_progress", "学习中"),
                        tuple("learned", "新学会"),
                        tuple("mastered", "已掌握"),
                        tuple("parked", "已搁置"),
                        tuple("blocked", "卡住"));
        for (ProfileDashboardResponse.Series series : dashboard.getRadar().getSeries()) {
            assertThat(series.getValues()).hasSize(dashboard.getRadar().getAxes().size());
        }
    }

    private void assertMatrix(ProfileDashboardResponse dashboard, Map<String, Integer> expectedNonZero) {
        List<ProfileDashboardResponse.Axis> axes = dashboard.getRadar().getAxes();
        for (ProfileDashboardResponse.Series series : dashboard.getRadar().getSeries()) {
            for (int i = 0; i < axes.size(); i++) {
                String key = series.getStatus() + "|" + axes.get(i).getKey();
                assertThat(series.getValues().get(i)).as(key).isEqualTo(expectedNonZero.getOrDefault(key, 0));
            }
        }
    }

    private int cell(ProfileDashboardResponse dashboard, String status, String domain) {
        int axisIndex = -1;
        List<ProfileDashboardResponse.Axis> axes = dashboard.getRadar().getAxes();
        for (int i = 0; i < axes.size(); i++) {
            if (domain.equals(axes.get(i).getKey())) {
                axisIndex = i;
                break;
            }
        }
        assertThat(axisIndex).isGreaterThanOrEqualTo(0);
        for (ProfileDashboardResponse.Series series : dashboard.getRadar().getSeries()) {
            if (status.equals(series.getStatus())) {
                return series.getValues().get(axisIndex);
            }
        }
        throw new AssertionError("缺少状态序列: " + status);
    }

    private int axisSum(ProfileDashboardResponse dashboard, String domain) {
        int sum = 0;
        for (ProfileDashboardResponse.Series series : dashboard.getRadar().getSeries()) {
            sum += cell(dashboard, series.getStatus(), domain);
        }
        return sum;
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

    private void saveProfile(TutorUser user, boolean initialized, String tier) {
        Map<String, String> tiers = new LinkedHashMap<>();
        for (String domain : DefaultVocabCatalog.DOMAIN_KEYS) {
            tiers.put(domain, tier);
        }
        TutorProfile profile = TutorProfile.builder()
                .userId(user.getId())
                .initialized(initialized)
                .tiersJson(toJson(tiers))
                .languagesJson("[]")
                .scaffoldsJson("[]")
                .uncheckedVocabJson("{}")
                .bannedWordsJson("[]")
                .boundariesJson("[]")
                .updatedAt(OffsetDateTime.now())
                .build();
        tutorProfileMapper.insert(profile);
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
