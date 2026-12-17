package com.joychen.getittutor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.ai.StubTutorLlmGateway;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.card.CardRequests;
import com.joychen.getittutor.dto.card.CardResponses;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorSessionMessage;
import com.joychen.getittutor.entity.TutorStudySession;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorSessionMessageMapper;
import com.joychen.getittutor.mapper.TutorStudySessionMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.model.CardBackContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class CardServiceTest {

    @Autowired
    private CardService cardService;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorKnowledgePointMapper knowledgePointMapper;

    @Autowired
    private TutorReviewCardMapper reviewCardMapper;

    @Autowired
    private TutorStudySessionMapper studySessionMapper;

    @Autowired
    private TutorSessionMessageMapper sessionMessageMapper;

    @Autowired
    private StubTutorLlmGateway stubTutorLlmGateway;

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
    void candidatesExposeEligibilityAndExistingCardsAndRejectIneligiblePoints() {
        TutorUser user = createUser("card_user");
        TutorKnowledgePoint mastered = createPoint(user.getId(), "写时复制", "mastered", List.of("systems"), 4);
        TutorReviewCard existingCard = insertCard(user, mastered, "existing-card");
        TutorKnowledgePoint learned = createPoint(user.getId(), "TCP TIME_WAIT", "learned", List.of("network"), 2);
        List<TutorKnowledgePoint> ineligiblePoints = List.of(
                createPoint(user.getId(), "进行中知识点", "in_progress", List.of("code"), 1),
                createPoint(user.getId(), "挂起知识点", "parked", List.of("code"), 1),
                createPoint(user.getId(), "阻塞知识点", "blocked", List.of("code"), 1),
                createPoint(user.getId(), "未知知识点", "unknown", List.of("code"), 1)
        );

        CardResponses.CandidateListResponse candidateResponse = cardService.listCandidates(user.getId());
        assertThat(candidateResponse.getCandidates()).hasSize(6);
        Map<Long, CardResponses.CandidateDto> byId = new LinkedHashMap<>();
        for (CardResponses.CandidateDto candidate : candidateResponse.getCandidates()) {
            byId.put(candidate.getId(), candidate);
        }

        CardResponses.CandidateDto masteredCandidate = byId.get(mastered.getId());
        assertThat(masteredCandidate.isEligible()).isTrue();
        assertThat(masteredCandidate.getIneligibleReason()).isNull();
        assertThat(masteredCandidate.isHasCard()).isTrue();
        assertThat(masteredCandidate.getExistingCardId()).isEqualTo(existingCard.getId());
        assertThat(masteredCandidate.getDomains()).containsExactly("systems");

        CardResponses.CandidateDto learnedCandidate = byId.get(learned.getId());
        assertThat(learnedCandidate.isEligible()).isTrue();
        assertThat(learnedCandidate.isHasCard()).isFalse();
        assertThat(learnedCandidate.getExistingCardId()).isNull();

        for (TutorKnowledgePoint ineligible : ineligiblePoints) {
            CardResponses.CandidateDto candidate = byId.get(ineligible.getId());
            assertThat(candidate.isEligible()).isFalse();
            assertThat(candidate.isHasCard()).isFalse();
            assertThat(candidate.getIneligibleReason()).isEqualTo(CardService.INELIGIBLE_MESSAGE);
        }

        // An ineligible point must fail before the model is called: a configured parse error
        // would otherwise surface as HTTP 502 instead of this deterministic HTTP 400.
        stubTutorLlmGateway.setThrowParseError(true);
        for (TutorKnowledgePoint ineligible : ineligiblePoints) {
            assertBusinessError(
                    () -> cardService.previewCards(user.getId(), previewRequest(List.of(ineligible.getId()))),
                    HttpStatus.BAD_REQUEST,
                    CardService.INELIGIBLE_MESSAGE
            );
            assertBusinessError(
                    () -> cardService.confirmSaveCards(user.getId(), confirmRequest(confirmItem(
                            ineligible.getId(), "标题", "正面", validBack(), List.of()))),
                    HttpStatus.BAD_REQUEST,
                    CardService.INELIGIBLE_MESSAGE
            );
        }
        assertThat(cardCount(user.getId())).isEqualTo(1);
    }

    @Test
    void singleCardPreviewReturnsCompleteFieldsIsReadOnlyAndProjectsRealtimePointText() {
        TutorUser user = createUser("preview_user");
        TutorKnowledgePoint point = createPoint(user.getId(), "写时复制 (Copy-on-Write)", "learned",
                List.of("systems", "code"), 3);
        point.setUserWords("父子进程先共享只读页，写入时才复制");
        point.setAiNote("对按页粒度复制理解正确");
        knowledgePointMapper.updateById(point);

        CardResponses.PreviewResponse response = cardService.previewCards(
                user.getId(), previewRequest(List.of(point.getId())));

        assertThat(response.getCards()).hasSize(1);
        CardResponses.PreviewCardDto preview = response.getCards().get(0);
        assertThat(preview.getAction()).isEqualTo("create");
        assertThat(preview.getExistingCardId()).isNull();
        assertThat(preview.getPrimaryPointId()).isEqualTo(point.getId());
        assertThat(preview.getPrimaryPointName()).isEqualTo(point.getName());
        assertThat(preview.getPrimaryPointStatus()).isEqualTo("learned");
        assertThat(preview.getDomains()).containsExactly("systems", "code");
        assertThat(preview.getRelatedPointIds()).isEmpty();
        assertThat(preview.getSlug()).isNotBlank();
        assertThat(preview.getTitle()).isNotBlank();
        assertThat(preview.getFront()).isNotBlank();
        assertThat(preview.getBack().getStandard()).isNotBlank();
        assertThat(preview.getBack().getCausalChain()).isNotEmpty();
        assertThat(preview.getBack().getDiagram()).contains("flowchart");
        assertThat(preview.getBack().getMisconception()).isNotBlank();
        assertThat(preview.getBack().getReality()).isNotBlank();
        assertThat(preview.getBack().getSignals()).isNotEmpty();
        assertThat(preview.getBack().getUserWords()).isEqualTo("父子进程先共享只读页，写入时才复制");
        assertThat(preview.getBack().getAiNote()).isEqualTo("对按页粒度复制理解正确");

        assertThat(cardCount(user.getId())).isZero();
        TutorKnowledgePoint reloaded = knowledgePointMapper.selectById(point.getId());
        assertThat(reloaded.getStatus()).isEqualTo("learned");
        assertThat(reloaded.getBox()).isEqualTo(3);
        assertThat(reloaded.getUserWords()).isEqualTo("父子进程先共享只读页，写入时才复制");
    }

    @Test
    void multiplePointsSplitIntoLinkedPreviewsAndConfirmSavesBothInOneTransaction() throws Exception {
        TutorUser user = createUser("split_user");
        TutorKnowledgePoint main = createPoint(user.getId(), "TCP TIME_WAIT 与四次挥手", "learned",
                List.of("network", "systems"), 2);
        TutorKnowledgePoint prerequisite = createPoint(user.getId(), "TCP 三次握手", "mastered",
                List.of("network"), 3);

        CardResponses.PreviewResponse previewResponse = cardService.previewCards(
                user.getId(), previewRequest(List.of(main.getId(), prerequisite.getId())));

        assertThat(previewResponse.getCards()).hasSize(2);
        Map<Long, CardResponses.PreviewCardDto> previews = new LinkedHashMap<>();
        for (CardResponses.PreviewCardDto preview : previewResponse.getCards()) {
            previews.put(preview.getPrimaryPointId(), preview);
        }
        CardResponses.PreviewCardDto mainPreview = previews.get(main.getId());
        CardResponses.PreviewCardDto prerequisitePreview = previews.get(prerequisite.getId());
        assertThat(mainPreview.getRelatedPointIds()).containsExactly(prerequisite.getId());
        assertThat(prerequisitePreview.getRelatedPointIds()).containsExactly(main.getId());
        assertThat(mainPreview.getRelatedPoints()).extracting(CardResponses.RelatedPointDto::getId)
                .containsExactly(prerequisite.getId());
        assertThat(mainPreview.getRelatedPoints().get(0).isHasCard()).isFalse();
        assertThat(mainPreview.getTitle()).isNotBlank();
        assertThat(prerequisitePreview.getTitle()).isNotBlank();
        assertThat(cardCount(user.getId())).isZero();

        List<CardRequests.ConfirmCardItem> confirmItems = new ArrayList<>();
        mainPreview.setTitle("用户编辑后的主卡片标题");
        mainPreview.getBack().setMisconception("用户编辑后的误区对比");
        confirmItems.add(toConfirmItem(mainPreview));
        confirmItems.add(toConfirmItem(prerequisitePreview));

        CardResponses.ConfirmResponse confirmResponse = cardService.confirmSaveCards(
                user.getId(), CardRequests.ConfirmRequest.builder().cards(confirmItems).build());

        assertThat(confirmResponse.getCards()).hasSize(2);
        Map<Long, CardResponses.CardDto> saved = new LinkedHashMap<>();
        for (CardResponses.CardDto card : confirmResponse.getCards()) {
            saved.put(card.getPrimaryPointId(), card);
        }
        CardResponses.CardDto savedMain = saved.get(main.getId());
        CardResponses.CardDto savedPrerequisite = saved.get(prerequisite.getId());
        assertThat(savedMain.getTitle()).isEqualTo("用户编辑后的主卡片标题");
        assertThat(savedMain.getBack().getMisconception()).isEqualTo("用户编辑后的误区对比");
        assertThat(savedMain.getRelatedPointIds()).containsExactly(prerequisite.getId());
        assertThat(savedPrerequisite.getRelatedPointIds()).containsExactly(main.getId());
        assertThat(savedMain.getRelatedPoints().get(0).isHasCard()).isTrue();
        assertThat(savedMain.getRelatedPoints().get(0).getCardId()).isEqualTo(savedPrerequisite.getId());
        assertThat(savedPrerequisite.getRelatedPoints().get(0).getCardId()).isEqualTo(savedMain.getId());
        assertThat(cardCount(user.getId())).isEqualTo(2);

        Map<Long, TutorReviewCard> rows = new LinkedHashMap<>();
        for (TutorReviewCard row : reviewCardMapper.selectList(null)) {
            rows.put(row.getPrimaryPointId(), row);
        }
        assertThat(rows.get(main.getId()).getRelatedPointIdsJson())
                .isEqualTo("[" + prerequisite.getId() + "]");
        assertThat(rows.get(prerequisite.getId()).getRelatedPointIdsJson())
                .isEqualTo("[" + main.getId() + "]");
        JsonNode persistedBack = objectMapper.readTree(rows.get(main.getId()).getBackJson());
        assertThat(persistedBack.path("misconception").asText()).isEqualTo("用户编辑后的误区对比");
        assertThat(persistedBack.has("userWords")).isFalse();
        assertThat(persistedBack.has("aiNote")).isFalse();

        assertPointStateUnchanged(main.getId(), "learned", 2);
        assertPointStateUnchanged(prerequisite.getId(), "mastered", 3);
    }

    @Test
    void confirmUpdatesExistingCardInPlaceAndNeverCreatesASecondCardOrChangesState() {
        TutorUser user = createUser("update_user");
        TutorKnowledgePoint point = createPoint(user.getId(), "B+ 树索引与回表查询", "mastered",
                List.of("database", "dsa"), 4);
        point.setUserWords("旧的原话");
        point.setAiNote("旧的 AI 纠正");
        knowledgePointMapper.updateById(point);
        TutorKnowledgePoint pointBefore = knowledgePointMapper.selectById(point.getId());
        TutorReviewCard existing = insertCard(user, point, "old-slug");
        OffsetDateTime oldCreatedAt = existing.getCreatedAt();
        OffsetDateTime oldUpdatedAt = existing.getUpdatedAt();

        CardBackContent updatedBack = new CardBackContent(
                "更新后的标准说法",
                List.of("更新步骤一", "更新步骤二"),
                "这不是合法 Mermaid 的纯文本示意 [[[",
                "更新后的误区",
                "更新后的真相",
                List.of("更新后的信号")
        );
        CardRequests.ConfirmCardItem item = confirmItem(
                point.getId(), "用户确认后的标题", "用户确认后的正面场景题", updatedBack, List.of());
        item.setSlug("");

        CardResponses.ConfirmResponse response = cardService.confirmSaveCards(
                user.getId(), confirmRequest(item));

        assertThat(response.getCards()).hasSize(1);
        CardResponses.CardDto saved = response.getCards().get(0);
        assertThat(saved.getId()).isEqualTo(existing.getId());
        assertThat(saved.getCreatedAt()).isEqualTo(oldCreatedAt);
        assertThat(saved.getUpdatedAt()).isAfter(oldUpdatedAt);
        assertThat(saved.getSlug()).isNotBlank();
        assertThat(saved.getTitle()).isEqualTo("用户确认后的标题");
        assertThat(saved.getFront()).isEqualTo("用户确认后的正面场景题");
        assertThat(saved.getBack().getStandard()).isEqualTo("更新后的标准说法");
        assertThat(saved.getBack().getCausalChain()).containsExactly("更新步骤一", "更新步骤二");
        assertThat(saved.getBack().getDiagram()).isEqualTo("这不是合法 Mermaid 的纯文本示意 [[[");
        assertThat(saved.getBack().getUserWords()).isEqualTo("旧的原话");
        assertThat(saved.getBack().getAiNote()).isEqualTo("旧的 AI 纠正");

        assertThat(cardCount(user.getId())).isEqualTo(1);
        TutorReviewCard reloadedCard = reviewCardMapper.selectById(existing.getId());
        assertThat(reloadedCard.getCreatedAt()).isEqualTo(oldCreatedAt);
        assertThat(reloadedCard.getUpdatedAt()).isAfter(oldUpdatedAt);
        assertThat(reloadedCard.getTitle()).isEqualTo("用户确认后的标题");
        assertThat(reloadedCard.getBackJson()).doesNotContain("\"userWords\"").doesNotContain("\"aiNote\"");

        TutorKnowledgePoint reloadedPoint = knowledgePointMapper.selectById(point.getId());
        assertThat(reloadedPoint.getStatus()).isEqualTo(pointBefore.getStatus());
        assertThat(reloadedPoint.getBox()).isEqualTo(pointBefore.getBox());
        assertThat(reloadedPoint.getUpdatedAt()).isEqualTo(pointBefore.getUpdatedAt());
        assertThat(reloadedPoint.getUserWords()).isEqualTo("旧的原话");
        assertThat(reloadedPoint.getAiNote()).isEqualTo("旧的 AI 纠正");
    }

    @Test
    void cardReadsProjectLatestUserWordsAndAiNoteWithoutStoringCopies() throws Exception {
        TutorUser user = createUser("projection_user");
        TutorKnowledgePoint point = createPoint(user.getId(), "TCP TIME_WAIT 与四次挥手", "learned",
                List.of("network"), 2);
        point.setUserWords("最初的学习者原话");
        point.setAiNote("最初的 AI 纠偏");
        knowledgePointMapper.updateById(point);

        CardResponses.ConfirmResponse savedResponse = cardService.confirmSaveCards(
                user.getId(),
                confirmRequest(confirmItem(point.getId(), "TIME_WAIT 知识卡", "为什么主动关闭方要等 2MSL？",
                        validBack(), List.of()))
        );
        Long cardId = savedResponse.getCards().get(0).getId();

        TutorReviewCard stored = reviewCardMapper.selectById(cardId);
        JsonNode storedBack = objectMapper.readTree(stored.getBackJson());
        assertThat(storedBack.has("userWords")).isFalse();
        assertThat(storedBack.has("aiNote")).isFalse();
        assertThat(stored.getBackJson())
                .doesNotContain("最初的学习者原话")
                .doesNotContain("最初的 AI 纠偏");

        TutorKnowledgePoint changed = knowledgePointMapper.selectById(point.getId());
        changed.setUserWords("复习时更新后的最新用户原话");
        changed.setAiNote("复习时补充的最新 AI 纠正");
        knowledgePointMapper.updateById(changed);

        CardResponses.CardDto detail = cardService.getCardDetail(user.getId(), cardId);
        assertThat(detail.getBack().getUserWords()).isEqualTo("复习时更新后的最新用户原话");
        assertThat(detail.getBack().getAiNote()).isEqualTo("复习时补充的最新 AI 纠正");

        CardResponses.CardListResponse list = cardService.listCards(user.getId(), null, null);
        assertThat(list.getCards()).hasSize(1);
        assertThat(list.getCards().get(0).getBack().getUserWords()).isEqualTo("复习时更新后的最新用户原话");
        assertThat(list.getCards().get(0).getBack().getAiNote()).isEqualTo("复习时补充的最新 AI 纠正");
        JsonNode storedBackAfterUpdate = objectMapper.readTree(reviewCardMapper.selectById(cardId).getBackJson());
        assertThat(storedBackAfterUpdate.has("userWords")).isFalse();
        assertThat(storedBackAfterUpdate.has("aiNote")).isFalse();
    }

    @Test
    void listCardsSupportsKeywordAndDomainFilters() {
        TutorUser user = createUser("filter_user");
        TutorKnowledgePoint networkPoint = createPoint(user.getId(), "TCP 拥塞控制", "learned",
                List.of("network", "systems"), 2);
        TutorKnowledgePoint databasePoint = createPoint(user.getId(), "B+ 树索引与回表查询", "mastered",
                List.of("database"), 3);
        saveNewCard(user.getId(), networkPoint.getId(), "拥塞控制卡", validBack());
        saveNewCard(user.getId(), databasePoint.getId(), "数据库索引卡", validBack());

        CardResponses.CardListResponse all = cardService.listCards(user.getId(), null, null);
        assertThat(all.getCards()).hasSize(2);
        assertThat(all.getCards()).extracting(CardResponses.CardDto::getPrimaryPointId)
                .contains(networkPoint.getId(), databasePoint.getId());

        CardResponses.CardListResponse keyword = cardService.listCards(user.getId(), "拥塞", null);
        assertThat(keyword.getCards()).hasSize(1);
        assertThat(keyword.getCards().get(0).getPrimaryPointId()).isEqualTo(networkPoint.getId());

        CardResponses.CardListResponse domain = cardService.listCards(user.getId(), null, "database");
        assertThat(domain.getCards()).hasSize(1);
        assertThat(domain.getCards().get(0).getPrimaryPointId()).isEqualTo(databasePoint.getId());

        CardResponses.CardListResponse combinedMiss = cardService.listCards(user.getId(), "索引", "systems");
        assertThat(combinedMiss.getCards()).isEmpty();
    }

    @Test
    void invalidConfirmRequestIsRejectedBeforeAnyCardIsWrittenAndPreviewBoundsAreEnforced() {
        TutorUser user = createUser("validation_user");
        TutorKnowledgePoint firstPoint = createPoint(user.getId(), "知识点一", "learned", List.of("systems"), 1);
        TutorKnowledgePoint secondPoint = createPoint(user.getId(), "知识点二", "mastered", List.of("code"), 1);

        assertBusinessError(
                () -> cardService.previewCards(user.getId(), previewRequest(List.of())),
                HttpStatus.BAD_REQUEST, "1~5");
        assertBusinessError(
                () -> cardService.previewCards(user.getId(), previewRequest(List.of(1L, 2L, 3L, 4L, 5L, 6L))),
                HttpStatus.BAD_REQUEST, "1~5");

        CardRequests.ConfirmCardItem valid = confirmItem(
                firstPoint.getId(), "第一张标题", "第一张正面", validBack(), List.of());
        CardRequests.ConfirmCardItem blankTitle = confirmItem(
                secondPoint.getId(), " ", "第二张正面", validBack(), List.of());
        assertBusinessError(
                () -> cardService.confirmSaveCards(
                        user.getId(), confirmRequest(valid, blankTitle)),
                HttpStatus.BAD_REQUEST, "标题不能为空");
        assertThat(cardCount(user.getId())).isZero();

        CardRequests.ConfirmCardItem blankStandard = confirmItem(
                secondPoint.getId(), "第二张标题", "第二张正面",
                new CardBackContent("", List.of("步骤"), "", "", "", List.of()), List.of());
        assertBusinessError(
                () -> cardService.confirmSaveCards(
                        user.getId(), confirmRequest(valid, blankStandard)),
                HttpStatus.BAD_REQUEST, "标准说法不能为空");
        assertThat(cardCount(user.getId())).isZero();

        CardRequests.ConfirmCardItem emptyChain = confirmItem(
                secondPoint.getId(), "第二张标题", "第二张正面",
                new CardBackContent("标准", List.of(" "), "", "", "", List.of()), List.of());
        assertBusinessError(
                () -> cardService.confirmSaveCards(
                        user.getId(), confirmRequest(valid, emptyChain)),
                HttpStatus.BAD_REQUEST, "因果链");
        assertThat(cardCount(user.getId())).isZero();

        CardRequests.ConfirmCardItem duplicatePrimary = confirmItem(
                firstPoint.getId(), "另一张第一张", "另一张正面", validBack(), List.of());
        assertBusinessError(
                () -> cardService.confirmSaveCards(
                        user.getId(), confirmRequest(valid, duplicatePrimary)),
                HttpStatus.BAD_REQUEST, "重复");
        assertThat(cardCount(user.getId())).isZero();
    }

    @Test
    void crossUserCardPointAndSessionAccessIsRejectedBeforeCallingTheModel() {
        TutorUser userA = createUser("owner_user");
        TutorUser userB = createUser("other_user");
        TutorKnowledgePoint pointA = createPoint(userA.getId(), "用户 A 的知识点", "learned", List.of("systems"), 2);
        TutorKnowledgePoint pointB = createPoint(userB.getId(), "用户 B 的知识点", "learned", List.of("systems"), 2);
        TutorReviewCard cardA = insertCard(userA, pointA, "owner-card");
        TutorStudySession sessionA = createSession(userA, pointA);
        createSessionMessage(sessionA, userA.getId(), "user", "这是用户 A 的私密会话内容");
        stubTutorLlmGateway.setThrowParseError(true);

        assertBusinessError(
                () -> cardService.previewCards(userB.getId(), previewRequest(List.of(pointA.getId()))),
                HttpStatus.NOT_FOUND, "知识点不存在");
        assertBusinessError(
                () -> cardService.previewCards(userB.getId(), CardRequests.PreviewRequest.builder()
                        .pointIds(List.of(pointB.getId()))
                        .sessionId(sessionA.getId())
                        .build()),
                HttpStatus.NOT_FOUND, "会话不存在");
        assertBusinessError(
                () -> cardService.confirmSaveCards(userB.getId(), confirmRequest(
                        confirmItem(pointB.getId(), "标题", "正面", validBack(), List.of(pointA.getId())))),
                HttpStatus.NOT_FOUND, "关联知识点不存在");
        assertBusinessError(
                () -> cardService.confirmSaveCards(userB.getId(), confirmRequest(
                        confirmItem(pointA.getId(), "标题", "正面", validBack(), List.of()))),
                HttpStatus.NOT_FOUND, "知识点不存在");
        assertBusinessError(
                () -> cardService.getCardDetail(userB.getId(), cardA.getId()),
                HttpStatus.NOT_FOUND, "卡片不存在");

        assertThat(cardCount(userB.getId())).isZero();
        CardResponses.CardListResponse otherCards = cardService.listCards(userB.getId(), null, null);
        assertThat(otherCards.getCards()).isEmpty();
    }

    private TutorUser createUser(String username) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorUser user = TutorUser.builder()
                .username(username)
                .passwordHash("not-a-real-password-hash")
                .isGuest(false)
                .createdAt(now)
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
                .evidence("能够解释「" + name + "」的触发条件、核心机制和代价边界")
                .stickingPoint("容易只背结论而忽略「" + name + "」的触发条件")
                .keyMaterialJson(toJson(List.of("关键材料一", "关键材料二")))
                .signalsJson(toJson(List.of("同类题信号一", "同类题信号二")))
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
                .title("旧标题")
                .front("旧正面场景题")
                .backJson(new CardBackContent(
                        "旧标准说法",
                        List.of("旧步骤一", "旧步骤二"),
                        "graph LR\n  A --> B",
                        "旧误区",
                        "旧真相",
                        List.of("旧信号")
                ).toJson(objectMapper))
                .createdAt(now.minusDays(3))
                .updatedAt(now.minusDays(1))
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
                .question("为什么会出现这个现象？")
                .contextJson("{}")
                .status("active")
                .createdAt(now)
                .updatedAt(now)
                .build();
        studySessionMapper.insert(session);
        return session;
    }

    private void createSessionMessage(TutorStudySession session, Long userId, String role, String content) {
        sessionMessageMapper.insert(TutorSessionMessage.builder()
                .sessionId(session.getId())
                .userId(userId)
                .role(role)
                .content(content)
                .createdAt(OffsetDateTime.now())
                .build());
    }

    private CardBackContent validBack() {
        return new CardBackContent(
                "可被保存的标准说法",
                List.of("第一步因果", "第二步因果"),
                "flowchart LR\n  A --> B",
                "常见误区",
                "实际情况",
                List.of("识别信号")
        );
    }

    private CardRequests.ConfirmCardItem confirmItem(Long primaryPointId,
                                                     String title,
                                                     String front,
                                                     CardBackContent back,
                                                     List<Long> relatedPointIds) {
        return CardRequests.ConfirmCardItem.builder()
                .primaryPointId(primaryPointId)
                .relatedPointIds(relatedPointIds)
                .slug("confirm-slug")
                .title(title)
                .front(front)
                .back(back)
                .build();
    }

    private CardRequests.PreviewRequest previewRequest(List<Long> pointIds) {
        return CardRequests.PreviewRequest.builder().pointIds(pointIds).build();
    }

    private CardRequests.ConfirmRequest confirmRequest(CardRequests.ConfirmCardItem... items) {
        return CardRequests.ConfirmRequest.builder().cards(List.of(items)).build();
    }

    private CardRequests.ConfirmCardItem toConfirmItem(CardResponses.PreviewCardDto preview) {
        CardResponses.CardBackDto previewBack = preview.getBack();
        return confirmItem(
                preview.getPrimaryPointId(),
                preview.getTitle(),
                preview.getFront(),
                new CardBackContent(
                        previewBack.getStandard(),
                        previewBack.getCausalChain(),
                        previewBack.getDiagram(),
                        previewBack.getMisconception(),
                        previewBack.getReality(),
                        previewBack.getSignals()
                ),
                preview.getRelatedPointIds()
        );
    }

    private void saveNewCard(Long userId, Long pointId, String title, CardBackContent back) {
        cardService.confirmSaveCards(userId, confirmRequest(
                confirmItem(pointId, title, "正面场景题", back, List.of())));
    }

    private void assertPointStateUnchanged(Long pointId, String expectedStatus, int expectedBox) {
        TutorKnowledgePoint point = knowledgePointMapper.selectById(pointId);
        assertThat(point.getStatus()).isEqualTo(expectedStatus);
        assertThat(point.getBox()).isEqualTo(expectedBox);
    }

    private int cardCount(Long userId) {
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

    private void assertBusinessError(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable,
                                     HttpStatus status,
                                     String messagePart) {
        assertThatThrownBy(callable)
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(status);
                    assertThat(ex.getMessage()).contains(messagePart);
                });
    }
}
