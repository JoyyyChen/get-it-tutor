package com.joychen.getittutor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.ai.TutorLlmGateway;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.review.ReviewRequests;
import com.joychen.getittutor.dto.review.ReviewResponses;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorReviewItem;
import com.joychen.getittutor.entity.TutorReviewLog;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorReviewItemMapper;
import com.joychen.getittutor.mapper.TutorReviewLogMapper;
import com.joychen.getittutor.model.CardBackContent;
import com.joychen.getittutor.review.ReviewStateMachine;
import com.joychen.getittutor.vector.KnowledgeVectorGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ReviewService {

    public static final String CARD_COUNT_MESSAGE = "请选择 1 到 20 张卡片开始复习";
    public static final String CARD_NOT_FOUND_MESSAGE = "卡片不存在";
    public static final String NOT_REVIEWABLE_MESSAGE = "该知识点尚未学会或尚未掌握，不能开始间隔复习";
    public static final String ITEM_NOT_FOUND_MESSAGE = "复习项不存在";
    public static final String EMPTY_ANSWER_MESSAGE = "作答内容不能为空";
    public static final String ALREADY_COMPLETED_MESSAGE = "该复习项已完成";
    public static final String MARK_BLOCKED_STAGE_MESSAGE = "只有第三阶重讲后仍不能复述时，才能记为卡住";
    public static final String LOG_LIMIT_MESSAGE = "复习日志条数必须在 1 到 50 之间";

    private static final int MAX_START_CARDS = 20;
    private static final int DEFAULT_LOG_LIMIT = 20;
    private static final int MAX_LOG_LIMIT = 50;
    private static final String ITEM_COMPLETED = "completed";
    private static final String VIA_REVIEW = "review";
    private static final Set<String> REVIEWABLE_STATUSES = Set.of(
            ReviewStateMachine.LEARNED,
            ReviewStateMachine.MASTERED
    );
    private static final Set<String> UNFINISHED_STATUSES = Set.of("in_progress", "parked", "blocked");
    private static final Set<String> URGENT_RESULTS = Set.of("rusty", "forgotten");

    private final TutorKnowledgePointMapper knowledgePointMapper;
    private final TutorReviewCardMapper reviewCardMapper;
    private final TutorReviewItemMapper reviewItemMapper;
    private final TutorReviewLogMapper reviewLogMapper;
    private final ReviewStateMachine reviewStateMachine;
    private final TutorLlmGateway tutorLlmGateway;
    private final KnowledgeVectorGateway knowledgeVectorGateway;
    private final DefaultVocabCatalog defaultVocabCatalog;
    private final ObjectMapper objectMapper;

    public ReviewResponses.BoardResponse getReviewBoard(Long userId, String domain, String keyword) {
        LocalDate today = LocalDate.now();
        String normalizedDomain = domain == null ? "" : domain.strip();
        String normalizedKeyword = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);

        List<TutorKnowledgePoint> points = knowledgePointMapper.selectList(
                new LambdaQueryWrapper<TutorKnowledgePoint>().eq(TutorKnowledgePoint::getUserId, userId));
        Map<Long, TutorKnowledgePoint> pointsById = new LinkedHashMap<>();
        for (TutorKnowledgePoint point : points) {
            pointsById.put(point.getId(), point);
        }
        List<TutorReviewCard> cards = reviewCardMapper.selectList(
                new LambdaQueryWrapper<TutorReviewCard>().eq(TutorReviewCard::getUserId, userId));
        Set<Long> cardedPointIds = new LinkedHashSet<>();
        List<ReviewableCard> reviewable = new ArrayList<>();
        for (TutorReviewCard card : cards) {
            TutorKnowledgePoint point = pointsById.get(card.getPrimaryPointId());
            if (point == null || !REVIEWABLE_STATUSES.contains(point.getStatus())) {
                continue;
            }
            cardedPointIds.add(point.getId());
            reviewable.add(new ReviewableCard(card, point));
        }

        List<ReviewableCard> dueCards = reviewable.stream()
                .filter(row -> isDue(row.point().getNextReviewDate(), today))
                .toList();
        List<ReviewableCard> filteredDue = dueCards.stream()
                .filter(row -> matchesCardFilter(row, normalizedDomain, normalizedKeyword))
                .sorted(cardOrder())
                .toList();

        List<ReviewResponses.BoardCardDto> urgent = new ArrayList<>();
        List<ReviewResponses.BoardCardDto> due = new ArrayList<>();
        for (ReviewableCard row : filteredDue) {
            ReviewResponses.BoardCardDto dto = toBoardCard(row);
            if (isUrgent(row.point())) {
                urgent.add(dto);
            } else {
                due.add(dto);
            }
        }

        List<TutorReviewItem> activeItems = reviewItemMapper.selectList(
                new LambdaQueryWrapper<TutorReviewItem>()
                        .eq(TutorReviewItem::getUserId, userId)
                        .eq(TutorReviewItem::getStatus, ReviewStateMachine.ITEM_ACTIVE)
                        .orderByDesc(TutorReviewItem::getUpdatedAt)
                        .orderByDesc(TutorReviewItem::getId));
        Map<Long, TutorReviewCard> cardsById = new LinkedHashMap<>();
        for (TutorReviewCard card : cards) {
            cardsById.put(card.getId(), card);
        }
        List<ReviewResponses.ReviewItemDto> activeViews = new ArrayList<>();
        for (TutorReviewItem item : activeItems) {
            TutorReviewCard card = cardsById.get(item.getCardId());
            TutorKnowledgePoint point = card == null ? null : pointsById.get(card.getPrimaryPointId());
            if (card == null || point == null) {
                continue;
            }
            if (!matchesCardFilter(new ReviewableCard(card, point), normalizedDomain, normalizedKeyword)) {
                continue;
            }
            activeViews.add(toItemView(item, card, point));
        }

        List<ReviewResponses.PointBriefDto> uncarded = new ArrayList<>();
        List<ReviewResponses.PointBriefDto> unfinished = new ArrayList<>();
        for (TutorKnowledgePoint point : points) {
            if (UNFINISHED_STATUSES.contains(point.getStatus())
                    && matchesPointFilter(point, normalizedDomain, normalizedKeyword)) {
                unfinished.add(toPointBrief(point));
            }
            if (REVIEWABLE_STATUSES.contains(point.getStatus())
                    && isDue(point.getNextReviewDate(), today)
                    && !cardedPointIds.contains(point.getId())
                    && matchesPointFilter(point, normalizedDomain, normalizedKeyword)) {
                uncarded.add(toPointBrief(point));
            }
        }
        uncarded.sort(Comparator
                .comparing(ReviewResponses.PointBriefDto::getNextReviewDate, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(ReviewResponses.PointBriefDto::getPointId, Comparator.nullsLast(Comparator.naturalOrder())));
        unfinished.sort(Comparator.comparing(
                ReviewResponses.PointBriefDto::getPointId, Comparator.nullsLast(Comparator.naturalOrder())));

        return ReviewResponses.BoardResponse.builder()
                .dueTodayCount(dueCards.size())
                .filteredDueCount(filteredDue.size())
                .urgent(urgent)
                .due(due)
                .byDomain(summarizeDomains(filteredDue))
                .activeItems(activeViews)
                .uncardedDuePoints(uncarded)
                .unfinishedPoints(ReviewResponses.UnfinishedPointsDto.builder()
                        .count(unfinished.size())
                        .points(unfinished)
                        .build())
                .build();
    }

    @Transactional
    public ReviewResponses.StartResponse startReview(Long userId, ReviewRequests.StartRequest request) {
        List<Long> cardIds = normalizeCardIds(request);
        List<ReviewableCard> resolved = new ArrayList<>();
        for (Long cardId : cardIds) {
            resolved.add(requireReviewableCard(userId, cardId));
        }
        List<ReviewResponses.ReviewItemDto> items = new ArrayList<>();
        for (ReviewableCard row : resolved) {
            items.add(toItemView(createOrResume(userId, row), row.card(), row.point()));
        }
        return ReviewResponses.StartResponse.builder().items(items).build();
    }

    public ReviewResponses.ReviewItemDto getReviewItem(Long userId, Long itemId) {
        TutorReviewItem item = requireOwnedItem(userId, itemId);
        OwnedReview owned = loadOwned(userId, item);
        return toItemView(item, owned.card(), owned.point());
    }

    @Transactional
    public ReviewResponses.ReviewItemDto unlockNextStage(Long userId, Long itemId) {
        TutorReviewItem item = requireOwnedItem(userId, itemId);
        int nextStage = reviewStateMachine.unlockNextStage(item.getStage(), item.getStatus());
        OwnedReview owned = loadOwned(userId, item);
        TutorReviewItem patch = new TutorReviewItem();
        patch.setStage(nextStage);
        patch.setUpdatedAt(OffsetDateTime.now());
        if (nextStage == 3) {
            patch.setWalkthroughText(tutorLlmGateway.generateReviewWalkthrough(
                    walkthroughRequest(userId, owned)));
        }
        int updated = reviewItemMapper.update(patch, new LambdaQueryWrapper<TutorReviewItem>()
                .eq(TutorReviewItem::getId, item.getId())
                .eq(TutorReviewItem::getUserId, userId)
                .eq(TutorReviewItem::getStatus, ReviewStateMachine.ITEM_ACTIVE)
                .eq(TutorReviewItem::getStage, item.getStage()));
        if (updated == 0) {
            throw BusinessException.badRequest("当前阶段无法继续解锁");
        }
        return toItemView(reviewItemMapper.selectById(item.getId()), owned.card(), owned.point());
    }

    @Transactional
    public ReviewResponses.SubmitResponse submitReviewAnswer(Long userId,
                                                             Long itemId,
                                                             ReviewRequests.SubmitRequest request) {
        TutorReviewItem item = requireOwnedItem(userId, itemId);
        String answer = request == null || request.getAnswer() == null ? "" : request.getAnswer();
        if (answer.isBlank()) {
            throw BusinessException.badRequest(EMPTY_ANSWER_MESSAGE);
        }
        if (!ReviewStateMachine.ITEM_ACTIVE.equals(item.getStatus())) {
            throw BusinessException.badRequest(ALREADY_COMPLETED_MESSAGE);
        }
        int stage = item.getStage() == null ? 1 : item.getStage();
        if (stage < 1 || stage > 3) {
            throw BusinessException.badRequest("当前阶段无法提交作答");
        }
        OwnedReview owned = loadOwned(userId, item);
        CardBackContent back = CardBackContent.fromJson(objectMapper, owned.card().getBackJson());
        TutorLlmGateway.ReviewGradeResult grade = tutorLlmGateway.gradeReviewAnswer(
                new TutorLlmGateway.ReviewGradeRequest(
                        userId,
                        owned.point().getName(),
                        stage,
                        owned.card().getFront(),
                        back.getStandard(),
                        back.getCausalChain(),
                        answer.strip()
                ));
        String feedbackJson = writeFeedback(grade);
        if ((stage == 1 || stage == 2) && !grade.passed()) {
            TutorReviewItem patch = new TutorReviewItem();
            patch.setLastFeedbackJson(feedbackJson);
            patch.setUpdatedAt(OffsetDateTime.now());
            if (updateActiveItem(userId, item.getId(), patch) == 0) {
                throw BusinessException.badRequest(ALREADY_COMPLETED_MESSAGE);
            }
            TutorReviewItem reloaded = reviewItemMapper.selectById(item.getId());
            return ReviewResponses.SubmitResponse.builder()
                    .completed(false)
                    .blocked(false)
                    .item(toItemView(reloaded, owned.card(), owned.point()))
                    .build();
        }
        String outcome = switch (stage) {
            case 1 -> ReviewStateMachine.SOLID;
            case 2 -> ReviewStateMachine.RUSTY;
            case 3 -> grade.passed() ? ReviewStateMachine.FORGOTTEN : ReviewStateMachine.BLOCKED;
            default -> throw BusinessException.badRequest("当前阶段无法提交作答");
        };
        return completeReview(userId, item, owned, outcome, null, feedbackJson);
    }

    @Transactional
    public ReviewResponses.SubmitResponse markBlocked(Long userId,
                                                      Long itemId,
                                                      ReviewRequests.MarkBlockedRequest request) {
        TutorReviewItem item = requireOwnedItem(userId, itemId);
        if (!ReviewStateMachine.ITEM_ACTIVE.equals(item.getStatus())) {
            throw BusinessException.badRequest(ALREADY_COMPLETED_MESSAGE);
        }
        if (item.getStage() == null || item.getStage() != 3) {
            throw BusinessException.badRequest(MARK_BLOCKED_STAGE_MESSAGE);
        }
        OwnedReview owned = loadOwned(userId, item);
        String stuckReason = request == null ? null : request.getStuckReason();
        return completeReview(userId, item, owned, ReviewStateMachine.BLOCKED, stuckReason, null);
    }

    public ReviewResponses.LogListResponse listReviewLogs(Long userId, Integer limit) {
        int size = limit == null ? DEFAULT_LOG_LIMIT : limit;
        if (size < 1 || size > MAX_LOG_LIMIT) {
            throw BusinessException.badRequest(LOG_LIMIT_MESSAGE);
        }
        List<TutorReviewLog> logs = reviewLogMapper.selectList(new LambdaQueryWrapper<TutorReviewLog>()
                .eq(TutorReviewLog::getUserId, userId)
                .orderByDesc(TutorReviewLog::getReviewedAt)
                .orderByDesc(TutorReviewLog::getId)
                .last("LIMIT " + size));
        Set<Long> pointIds = new LinkedHashSet<>();
        for (TutorReviewLog log : logs) {
            if (log.getPointId() != null) {
                pointIds.add(log.getPointId());
            }
        }
        Map<Long, TutorKnowledgePoint> pointsById = new LinkedHashMap<>();
        if (!pointIds.isEmpty()) {
            for (TutorKnowledgePoint point : knowledgePointMapper.selectBatchIds(pointIds)) {
                if (point != null && Objects.equals(point.getUserId(), userId)) {
                    pointsById.put(point.getId(), point);
                }
            }
        }
        List<ReviewResponses.ReviewLogDto> views = new ArrayList<>();
        for (TutorReviewLog log : logs) {
            TutorKnowledgePoint point = pointsById.get(log.getPointId());
            views.add(ReviewResponses.ReviewLogDto.builder()
                    .id(log.getId())
                    .pointId(log.getPointId())
                    .pointName(point == null ? null : point.getName())
                    .cardId(log.getCardId())
                    .result(log.getResult())
                    .via(log.getVia())
                    .note(log.getNote())
                    .boxBefore(log.getBoxBefore())
                    .boxAfter(log.getBoxAfter())
                    .statusBefore(log.getStatusBefore())
                    .statusAfter(log.getStatusAfter())
                    .stageReached(log.getStageReached())
                    .reviewedAt(log.getReviewedAt())
                    .build());
        }
        return ReviewResponses.LogListResponse.builder().logs(views).build();
    }

    private TutorReviewItem createOrResume(Long userId, ReviewableCard row) {
        List<TutorReviewItem> existing = reviewItemMapper.selectList(
                new LambdaQueryWrapper<TutorReviewItem>()
                        .eq(TutorReviewItem::getUserId, userId)
                        .eq(TutorReviewItem::getCardId, row.card().getId())
                        .eq(TutorReviewItem::getStatus, ReviewStateMachine.ITEM_ACTIVE)
                        .orderByDesc(TutorReviewItem::getUpdatedAt)
                        .orderByDesc(TutorReviewItem::getId));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        OffsetDateTime now = OffsetDateTime.now();
        TutorReviewItem created = TutorReviewItem.builder()
                .userId(userId)
                .pointId(row.point().getId())
                .cardId(row.card().getId())
                .stage(1)
                .status(ReviewStateMachine.ITEM_ACTIVE)
                .lastFeedbackJson("{}")
                .createdAt(now)
                .updatedAt(now)
                .build();
        reviewItemMapper.insert(created);
        return created;
    }

    private List<Long> normalizeCardIds(ReviewRequests.StartRequest request) {
        List<Long> raw = request == null ? null : request.getCardIds();
        if (raw == null || raw.isEmpty() || raw.size() > MAX_START_CARDS) {
            throw BusinessException.badRequest(CARD_COUNT_MESSAGE);
        }
        LinkedHashSet<Long> distinct = new LinkedHashSet<>();
        for (Long cardId : raw) {
            if (cardId == null) {
                throw BusinessException.notFound(CARD_NOT_FOUND_MESSAGE);
            }
            distinct.add(cardId);
        }
        return List.copyOf(distinct);
    }

    private ReviewableCard requireReviewableCard(Long userId, Long cardId) {
        TutorReviewCard card = reviewCardMapper.selectById(cardId);
        if (card == null || !Objects.equals(card.getUserId(), userId)) {
            throw BusinessException.notFound(CARD_NOT_FOUND_MESSAGE);
        }
        TutorKnowledgePoint point = knowledgePointMapper.selectById(card.getPrimaryPointId());
        if (point == null || !Objects.equals(point.getUserId(), userId)) {
            throw BusinessException.notFound(CARD_NOT_FOUND_MESSAGE);
        }
        if (!REVIEWABLE_STATUSES.contains(point.getStatus())) {
            throw BusinessException.badRequest(NOT_REVIEWABLE_MESSAGE);
        }
        return new ReviewableCard(card, point);
    }

    private TutorReviewItem requireOwnedItem(Long userId, Long itemId) {
        if (itemId == null) {
            throw BusinessException.notFound(ITEM_NOT_FOUND_MESSAGE);
        }
        TutorReviewItem item = reviewItemMapper.selectById(itemId);
        if (item == null || !Objects.equals(item.getUserId(), userId)) {
            throw BusinessException.notFound(ITEM_NOT_FOUND_MESSAGE);
        }
        return item;
    }

    private ReviewResponses.SubmitResponse completeReview(Long userId,
                                                          TutorReviewItem item,
                                                          OwnedReview owned,
                                                          String outcome,
                                                          String stuckReason,
                                                          String feedbackJson) {
        OffsetDateTime now = OffsetDateTime.now();
        TutorReviewItem patch = new TutorReviewItem();
        patch.setStatus(ITEM_COMPLETED);
        patch.setResult(ReviewStateMachine.BLOCKED.equals(outcome) ? ReviewStateMachine.BLOCKED : outcome);
        patch.setUpdatedAt(now);
        if (feedbackJson != null) {
            patch.setLastFeedbackJson(feedbackJson);
        }
        if (updateActiveItem(userId, item.getId(), patch) == 0) {
            throw BusinessException.badRequest(ALREADY_COMPLETED_MESSAGE);
        }

        TutorKnowledgePoint point = owned.point();
        ReviewStateMachine.ReviewTransition transition = reviewStateMachine.applyCompletion(
                point, outcome, LocalDate.now(), stuckReason);
        persistPoint(point, now);

        reviewLogMapper.insert(TutorReviewLog.builder()
                .userId(userId)
                .pointId(point.getId())
                .cardId(owned.card().getId())
                .result(transition.result())
                .via(VIA_REVIEW)
                .note(logNote(outcome, point.getStuckReason()))
                .reviewedAt(now)
                .boxBefore(transition.boxBefore())
                .boxAfter(transition.boxAfter())
                .statusBefore(transition.statusBefore())
                .statusAfter(transition.statusAfter())
                .stageReached(item.getStage())
                .build());
        knowledgeVectorGateway.upsertPersonalPoint(point);

        TutorReviewItem reloaded = reviewItemMapper.selectById(item.getId());
        return ReviewResponses.SubmitResponse.builder()
                .completed(true)
                .result(ReviewStateMachine.BLOCKED.equals(outcome) ? ReviewStateMachine.BLOCKED : transition.result())
                .blocked(transition.blocked())
                .item(toItemView(reloaded, owned.card(), point))
                .build();
    }

    private void persistPoint(TutorKnowledgePoint point, OffsetDateTime now) {
        LambdaUpdateWrapper<TutorKnowledgePoint> update = new LambdaUpdateWrapper<TutorKnowledgePoint>()
                .eq(TutorKnowledgePoint::getId, point.getId())
                .eq(TutorKnowledgePoint::getUserId, point.getUserId())
                .set(TutorKnowledgePoint::getStatus, point.getStatus())
                .set(TutorKnowledgePoint::getBox, point.getBox())
                .set(TutorKnowledgePoint::getLastReviewResult, point.getLastReviewResult())
                .set(TutorKnowledgePoint::getLearnedAt, point.getLearnedAt())
                .set(TutorKnowledgePoint::getUpdatedAt, now);
        if (point.getNextReviewDate() == null) {
            update.setSql("next_review_date = NULL");
        } else {
            update.set(TutorKnowledgePoint::getNextReviewDate, point.getNextReviewDate());
        }
        if (ReviewStateMachine.STATUS_BLOCKED.equals(point.getStatus())) {
            update.set(TutorKnowledgePoint::getStuckReason, point.getStuckReason());
        }
        knowledgePointMapper.update(null, update);
    }

    private int updateActiveItem(Long userId, Long itemId, TutorReviewItem patch) {
        return reviewItemMapper.update(patch, new LambdaQueryWrapper<TutorReviewItem>()
                .eq(TutorReviewItem::getId, itemId)
                .eq(TutorReviewItem::getUserId, userId)
                .eq(TutorReviewItem::getStatus, ReviewStateMachine.ITEM_ACTIVE));
    }

    private OwnedReview loadOwned(Long userId, TutorReviewItem item) {
        TutorReviewCard card = reviewCardMapper.selectById(item.getCardId());
        if (card == null || !Objects.equals(card.getUserId(), userId)) {
            throw BusinessException.notFound(ITEM_NOT_FOUND_MESSAGE);
        }
        TutorKnowledgePoint point = knowledgePointMapper.selectById(card.getPrimaryPointId());
        if (point == null || !Objects.equals(point.getUserId(), userId)) {
            throw BusinessException.notFound(ITEM_NOT_FOUND_MESSAGE);
        }
        return new OwnedReview(card, point);
    }

    private TutorLlmGateway.ReviewWalkthroughRequest walkthroughRequest(Long userId, OwnedReview owned) {
        CardBackContent back = CardBackContent.fromJson(objectMapper, owned.card().getBackJson());
        return new TutorLlmGateway.ReviewWalkthroughRequest(
                userId,
                owned.point().getName(),
                back.getStandard(),
                back.getCausalChain(),
                hintMisconception(back, owned.point()),
                back.getReality()
        );
    }

    private String writeFeedback(TutorLlmGateway.ReviewGradeResult grade) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("passed", grade.passed());
        body.put("matchedPoints", grade.matchedPoints());
        body.put("missingPoints", grade.missingPoints());
        body.put("feedback", grade.feedback());
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("无法保存复习判分反馈", ex);
        }
    }

    private ReviewResponses.ReviewFeedbackDto readFeedback(String json) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node == null || !node.isObject() || !node.has("feedback")) {
                return null;
            }
            return ReviewResponses.ReviewFeedbackDto.builder()
                    .passed(node.path("passed").isBoolean() ? node.get("passed").asBoolean() : null)
                    .matchedPoints(readTextList(node.get("matchedPoints")))
                    .missingPoints(readTextList(node.get("missingPoints")))
                    .feedback(node.path("feedback").asText(""))
                    .build();
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private List<String> readTextList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            if (item != null && item.isTextual() && !item.asText().isBlank()) {
                values.add(item.asText());
            }
        }
        return values;
    }

    private String logNote(String outcome, String stuckReason) {
        return switch (outcome) {
            case ReviewStateMachine.SOLID -> "第一阶不靠提示答对";
            case ReviewStateMachine.RUSTY -> "第二阶借助提示想起";
            case ReviewStateMachine.FORGOTTEN -> "第三阶重讲后能复述";
            case ReviewStateMachine.BLOCKED -> "三阶重讲后仍不能复述，状态转为 blocked"
                    + (stuckReason == null || stuckReason.isBlank() ? "" : "：" + stuckReason);
            default -> outcome;
        };
    }

    private ReviewResponses.ReviewItemDto toItemView(TutorReviewItem item,
                                                     TutorReviewCard card,
                                                     TutorKnowledgePoint point) {
        int stage = item.getStage() == null ? 1 : item.getStage();
        boolean completed = ITEM_COMPLETED.equals(item.getStatus());
        boolean revealHint = completed || stage >= 2;
        boolean revealBack = completed || stage >= 3;
        CardBackContent back = CardBackContent.fromJson(objectMapper, card.getBackJson());
        ReviewResponses.Stage2HintDto hint = null;
        ReviewResponses.ReviewBackDto fullBack = null;
        String walkthrough = null;
        if (revealHint) {
            hint = ReviewResponses.Stage2HintDto.builder()
                    .diagram(back.getDiagram())
                    .misconception(hintMisconception(back, point))
                    .build();
        }
        if (revealBack) {
            fullBack = ReviewResponses.ReviewBackDto.builder()
                    .standard(back.getStandard())
                    .causalChain(back.getCausalChain())
                    .diagram(back.getDiagram())
                    .misconception(back.getMisconception())
                    .reality(back.getReality())
                    .signals(back.getSignals())
                    .userWords(point.getUserWords() == null ? "" : point.getUserWords())
                    .aiNote(point.getAiNote() == null ? "" : point.getAiNote())
                    .build();
            walkthrough = item.getWalkthroughText();
        }
        int box = displayBox(point.getBox());
        return ReviewResponses.ReviewItemDto.builder()
                .id(item.getId())
                .cardId(card.getId())
                .pointId(point.getId())
                .pointName(point.getName())
                .pointStatus(point.getStatus())
                .domains(parseStringList(point.getDomainsJson()))
                .title(card.getTitle())
                .front(card.getFront())
                .box(point.getBox() == null ? ReviewStateMachine.MIN_BOX : point.getBox())
                .intervalDays(reviewStateMachine.intervalDays(box))
                .nextReviewDate(point.getNextReviewDate())
                .lastReviewResult(point.getLastReviewResult())
                .stage(stage)
                .status(item.getStatus())
                .stuckReason(point.getStuckReason())
                .stage2Hint(hint)
                .fullBack(fullBack)
                .walkthrough(walkthrough)
                .feedback(readFeedback(item.getLastFeedbackJson()))
                .build();
    }

    private String hintMisconception(CardBackContent back, TutorKnowledgePoint point) {
        if (back.getMisconception() != null && !back.getMisconception().isBlank()) {
            return back.getMisconception();
        }
        if (point.getStickingPoint() != null && !point.getStickingPoint().isBlank()) {
            return point.getStickingPoint().trim();
        }
        return "";
    }

    private ReviewResponses.BoardCardDto toBoardCard(ReviewableCard row) {
        int box = displayBox(row.point().getBox());
        return ReviewResponses.BoardCardDto.builder()
                .cardId(row.card().getId())
                .pointId(row.point().getId())
                .title(row.card().getTitle())
                .pointName(row.point().getName())
                .pointStatus(row.point().getStatus())
                .domains(parseStringList(row.point().getDomainsJson()))
                .box(row.point().getBox() == null ? ReviewStateMachine.MIN_BOX : row.point().getBox())
                .intervalDays(reviewStateMachine.intervalDays(box))
                .nextReviewDate(row.point().getNextReviewDate())
                .lastReviewResult(row.point().getLastReviewResult())
                .build();
    }

    private ReviewResponses.PointBriefDto toPointBrief(TutorKnowledgePoint point) {
        String note = point.getStuckReason();
        if (note == null || note.isBlank()) {
            note = point.getBreakpoint();
        }
        return ReviewResponses.PointBriefDto.builder()
                .pointId(point.getId())
                .name(point.getName())
                .status(point.getStatus())
                .domains(parseStringList(point.getDomainsJson()))
                .box(point.getBox())
                .nextReviewDate(point.getNextReviewDate())
                .note(note)
                .build();
    }

    private List<ReviewResponses.DomainSummaryDto> summarizeDomains(List<ReviewableCard> dueCards) {
        Map<String, String> labels = new LinkedHashMap<>();
        for (DefaultVocabCatalog.DomainMeta meta : defaultVocabCatalog.getDomains()) {
            labels.put(meta.key(), meta.name());
        }
        Map<String, int[]> counts = new LinkedHashMap<>();
        for (String domain : DefaultVocabCatalog.DOMAIN_KEYS) {
            counts.put(domain, new int[2]);
        }
        for (ReviewableCard row : dueCards) {
            boolean urgent = isUrgent(row.point());
            LinkedHashSet<String> domains = new LinkedHashSet<>();
            for (String domain : parseStringList(row.point().getDomainsJson())) {
                if (counts.containsKey(domain)) {
                    domains.add(domain);
                }
            }
            for (String domain : domains) {
                int[] bucket = counts.get(domain);
                bucket[0]++;
                if (urgent) {
                    bucket[1]++;
                }
            }
        }
        List<ReviewResponses.DomainSummaryDto> summaries = new ArrayList<>();
        for (String domain : DefaultVocabCatalog.DOMAIN_KEYS) {
            int[] bucket = counts.get(domain);
            summaries.add(ReviewResponses.DomainSummaryDto.builder()
                    .domain(domain)
                    .label(labels.getOrDefault(domain, domain))
                    .dueCount(bucket[0])
                    .urgentCount(bucket[1])
                    .build());
        }
        return summaries;
    }

    private boolean matchesCardFilter(ReviewableCard row, String domain, String keyword) {
        if (!domain.isEmpty()) {
            boolean matched = parseStringList(row.point().getDomainsJson()).stream()
                    .anyMatch(item -> item.equalsIgnoreCase(domain));
            if (!matched) {
                return false;
            }
        }
        return keyword.isEmpty() || cardHaystack(row).contains(keyword);
    }

    private boolean matchesPointFilter(TutorKnowledgePoint point, String domain, String keyword) {
        if (!domain.isEmpty()) {
            boolean matched = parseStringList(point.getDomainsJson()).stream()
                    .anyMatch(item -> item.equalsIgnoreCase(domain));
            if (!matched) {
                return false;
            }
        }
        if (!keyword.isEmpty()) {
            String haystack = ((point.getName() == null ? "" : point.getName()) + " "
                    + (point.getStickingPoint() == null ? "" : point.getStickingPoint()))
                    .toLowerCase(Locale.ROOT);
            if (!haystack.contains(keyword)) {
                return false;
            }
        }
        return true;
    }

    private String cardHaystack(ReviewableCard row) {
        return ((row.card().getTitle() == null ? "" : row.card().getTitle()) + " "
                + (row.card().getFront() == null ? "" : row.card().getFront()) + " "
                + (row.card().getSlug() == null ? "" : row.card().getSlug()) + " "
                + (row.point().getName() == null ? "" : row.point().getName()) + " "
                + (row.point().getStickingPoint() == null ? "" : row.point().getStickingPoint()))
                .toLowerCase(Locale.ROOT);
    }

    private Comparator<ReviewableCard> cardOrder() {
        return Comparator
                .comparing((ReviewableCard row) -> row.point().getNextReviewDate(),
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(row -> row.point().getBox() == null ? ReviewStateMachine.MIN_BOX : row.point().getBox())
                .thenComparing(row -> row.card().getId(), Comparator.nullsLast(Comparator.naturalOrder()));
    }

    private boolean isDue(LocalDate nextReviewDate, LocalDate today) {
        return nextReviewDate == null || !nextReviewDate.isAfter(today);
    }

    private boolean isUrgent(TutorKnowledgePoint point) {
        if (ReviewStateMachine.LEARNED.equals(point.getStatus())) {
            return true;
        }
        return point.getLastReviewResult() != null && URGENT_RESULTS.contains(point.getLastReviewResult());
    }

    private int displayBox(Integer box) {
        if (box == null || box < ReviewStateMachine.MIN_BOX) {
            return ReviewStateMachine.MIN_BOX;
        }
        return Math.min(box, ReviewStateMachine.MAX_BOX);
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> values = objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
            if (values == null) {
                return List.of();
            }
            return values.stream()
                    .filter(value -> value != null && !value.isBlank())
                    .map(String::trim)
                    .toList();
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private record ReviewableCard(TutorReviewCard card, TutorKnowledgePoint point) {
    }

    private record OwnedReview(TutorReviewCard card, TutorKnowledgePoint point) {
    }
}
