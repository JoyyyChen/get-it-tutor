package com.joychen.getittutor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.ai.StructuredOutputValidator;
import com.joychen.getittutor.ai.TutorLlmGateway;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.card.CardRequests;
import com.joychen.getittutor.dto.card.CardResponses;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorSessionMessage;
import com.joychen.getittutor.entity.TutorStudySession;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorSessionMessageMapper;
import com.joychen.getittutor.mapper.TutorStudySessionMapper;
import com.joychen.getittutor.model.CardBackContent;
import com.joychen.getittutor.session.TutoringStateMachine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class CardService {

    public static final String INELIGIBLE_MESSAGE =
            "该知识点尚未学会，请先完成小测验或等学会后再制作知识卡片";

    private static final Set<String> ELIGIBLE_STATUSES = Set.of(
            TutoringStateMachine.POINT_LEARNED,
            TutoringStateMachine.POINT_MASTERED
    );
    private static final int MAX_PREVIEW_POINTS = 5;
    private static final int MAX_SESSION_CONTEXT_MESSAGES = 8;

    private final TutorKnowledgePointMapper knowledgePointMapper;
    private final TutorReviewCardMapper reviewCardMapper;
    private final TutorStudySessionMapper studySessionMapper;
    private final TutorSessionMessageMapper sessionMessageMapper;
    private final TutorLlmGateway tutorLlmGateway;
    private final ObjectMapper objectMapper;

    public CardResponses.CandidateListResponse listCandidates(Long userId) {
        List<TutorKnowledgePoint> points = knowledgePointMapper.selectList(
                new LambdaQueryWrapper<TutorKnowledgePoint>()
                        .eq(TutorKnowledgePoint::getUserId, userId)
                        .orderByDesc(TutorKnowledgePoint::getUpdatedAt)
                        .orderByDesc(TutorKnowledgePoint::getId)
        );
        Map<Long, TutorReviewCard> cardsByPoint = mapCardsByPoint(loadUserCards(userId));

        List<CardResponses.CandidateDto> candidates = new ArrayList<>();
        for (TutorKnowledgePoint point : points) {
            boolean eligible = isEligible(point);
            TutorReviewCard existingCard = cardsByPoint.get(point.getId());
            candidates.add(CardResponses.CandidateDto.builder()
                    .id(point.getId())
                    .name(point.getName())
                    .domains(parseStringList(point.getDomainsJson()))
                    .status(point.getStatus())
                    .eligible(eligible)
                    .ineligibleReason(eligible ? null : INELIGIBLE_MESSAGE)
                    .hasCard(existingCard != null)
                    .existingCardId(existingCard == null ? null : existingCard.getId())
                    .stickingPoint(point.getStickingPoint())
                    .updatedAt(point.getUpdatedAt())
                    .build());
        }
        return CardResponses.CandidateListResponse.builder().candidates(candidates).build();
    }

    public CardResponses.PreviewResponse previewCards(Long userId, CardRequests.PreviewRequest request) {
        if (request == null) {
            throw BusinessException.badRequest("请求体不能为空");
        }

        // Session ownership is checked before any message is loaded or the model is called.
        TutorStudySession session = null;
        if (request.getSessionId() != null) {
            session = studySessionMapper.selectById(request.getSessionId());
            if (session == null || !Objects.equals(session.getUserId(), userId)) {
                throw BusinessException.notFound("会话不存在");
            }
        }

        List<Long> requestedPointIds = request.getPointIds();
        if (requestedPointIds == null || requestedPointIds.isEmpty() || requestedPointIds.size() > MAX_PREVIEW_POINTS) {
            throw BusinessException.badRequest("请选择 1~5 个已学会的知识点");
        }
        LinkedHashSet<Long> uniquePointIds = new LinkedHashSet<>();
        for (Long pointId : requestedPointIds) {
            if (pointId == null) {
                throw BusinessException.badRequest("知识点标识不能为空");
            }
            if (!uniquePointIds.add(pointId)) {
                throw BusinessException.badRequest("请勿重复选择同一知识点");
            }
        }
        List<Long> pointIds = new ArrayList<>(uniquePointIds);

        Map<Long, TutorKnowledgePoint> selectedOwnedPoints = loadOwnedPoints(userId, pointIds);
        List<TutorKnowledgePoint> orderedPoints = new ArrayList<>();
        for (Long pointId : pointIds) {
            TutorKnowledgePoint point = selectedOwnedPoints.get(pointId);
            if (point == null) {
                throw BusinessException.notFound("知识点不存在");
            }
            orderedPoints.add(point);
        }
        for (TutorKnowledgePoint point : orderedPoints) {
            requireEligible(point);
        }

        List<TutorLlmGateway.ChatTurn> recentConversation = session == null
                ? List.of()
                : loadRecentConversation(userId, session.getId());
        List<TutorReviewCard> userCards = loadUserCards(userId);
        Map<Long, TutorReviewCard> cardsByPoint = mapCardsByPoint(userCards);

        LinkedHashSet<Long> relatedCandidates = new LinkedHashSet<>();
        for (TutorKnowledgePoint point : orderedPoints) {
            TutorReviewCard existing = cardsByPoint.get(point.getId());
            if (existing == null) {
                continue;
            }
            for (Long relatedId : parseLongList(existing.getRelatedPointIdsJson())) {
                if (!Objects.equals(relatedId, point.getId())) {
                    relatedCandidates.add(relatedId);
                }
            }
        }
        Map<Long, TutorKnowledgePoint> relatedOwnedPoints = loadOwnedPoints(userId, relatedCandidates);
        Map<Long, TutorKnowledgePoint> pointsLookup = new LinkedHashMap<>(selectedOwnedPoints);
        pointsLookup.putAll(relatedOwnedPoints);

        List<CardResponses.PreviewCardDto> previewCards = new ArrayList<>();
        for (TutorKnowledgePoint point : orderedPoints) {
            TutorReviewCard existing = cardsByPoint.get(point.getId());
            LinkedHashSet<Long> relatedIds = new LinkedHashSet<>();
            for (Long otherId : pointIds) {
                if (!Objects.equals(otherId, point.getId())) {
                    relatedIds.add(otherId);
                }
            }
            if (existing != null) {
                for (Long relatedId : parseLongList(existing.getRelatedPointIdsJson())) {
                    if (!Objects.equals(relatedId, point.getId()) && pointsLookup.containsKey(relatedId)) {
                        relatedIds.add(relatedId);
                    }
                }
            }
            List<Long> relatedIdList = List.copyOf(relatedIds);

            TutorLlmGateway.CardDraftRequest draftRequest = new TutorLlmGateway.CardDraftRequest(
                    userId,
                    point.getId(),
                    point.getName(),
                    parseStringList(point.getDomainsJson()),
                    point.getEvidence(),
                    point.getStickingPoint(),
                    point.getUserWords(),
                    point.getAiNote(),
                    parseStringList(point.getKeyMaterialJson()),
                    parseStringList(point.getSignalsJson()),
                    session == null ? null : session.getQuestion(),
                    recentConversation
            );
            TutorLlmGateway.CardDraftResult draft = StructuredOutputValidator.validateCardDraft(
                    tutorLlmGateway.generateCardDraft(draftRequest)
            );

            previewCards.add(CardResponses.PreviewCardDto.builder()
                    .action(existing == null ? "create" : "update")
                    .existingCardId(existing == null ? null : existing.getId())
                    .primaryPointId(point.getId())
                    .primaryPointName(point.getName())
                    .primaryPointStatus(point.getStatus())
                    .domains(parseStringList(point.getDomainsJson()))
                    .relatedPointIds(relatedIdList)
                    .relatedPoints(buildRelatedPoints(relatedIdList, pointsLookup, cardsByPoint))
                    .slug(existing == null ? defaultSlug(point) : existing.getSlug())
                    .title(draft.title())
                    .front(draft.front())
                    .back(toBackDto(draft.back(), point))
                    .build());
        }

        return CardResponses.PreviewResponse.builder().cards(previewCards).build();
    }

    @Transactional
    public CardResponses.ConfirmResponse confirmSaveCards(Long userId, CardRequests.ConfirmRequest request) {
        if (request == null || request.getCards() == null || request.getCards().isEmpty()) {
            throw BusinessException.badRequest("请至少提交一张知识卡片");
        }
        List<CardRequests.ConfirmCardItem> items = request.getCards();

        LinkedHashSet<Long> primaryPointIds = new LinkedHashSet<>();
        for (int i = 0; i < items.size(); i++) {
            CardRequests.ConfirmCardItem item = items.get(i);
            int cardNo = i + 1;
            if (item == null) {
                throw BusinessException.badRequest("第 " + cardNo + " 张卡片内容不能为空");
            }
            if (item.getPrimaryPointId() == null) {
                throw BusinessException.badRequest("第 " + cardNo + " 张卡片缺少主知识点");
            }
            if (!primaryPointIds.add(item.getPrimaryPointId())) {
                throw BusinessException.badRequest("同一主知识点不能重复提交卡片");
            }
        }

        Map<Long, TutorKnowledgePoint> primaryPoints = loadOwnedPoints(userId, primaryPointIds);
        for (int i = 0; i < items.size(); i++) {
            Long primaryPointId = items.get(i).getPrimaryPointId();
            if (!primaryPoints.containsKey(primaryPointId)) {
                throw BusinessException.notFound("知识点不存在");
            }
        }
        for (int i = 0; i < items.size(); i++) {
            requireEligible(primaryPoints.get(items.get(i).getPrimaryPointId()));
        }

        LinkedHashSet<Long> allRelatedIds = new LinkedHashSet<>();
        for (int i = 0; i < items.size(); i++) {
            List<Long> relatedIds = items.get(i).getRelatedPointIds();
            if (relatedIds == null) {
                continue;
            }
            for (Long relatedId : relatedIds) {
                if (relatedId == null) {
                    throw BusinessException.badRequest("第 " + (i + 1) + " 张卡片的关联知识点不合法");
                }
                allRelatedIds.add(relatedId);
            }
        }
        Map<Long, TutorKnowledgePoint> relatedOwnedPoints = loadOwnedPoints(userId, allRelatedIds);
        for (Long relatedId : allRelatedIds) {
            if (!relatedOwnedPoints.containsKey(relatedId)) {
                throw BusinessException.notFound("关联知识点不存在");
            }
        }

        List<PreparedCard> preparedCards = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            CardRequests.ConfirmCardItem item = items.get(i);
            int cardNo = i + 1;
            TutorKnowledgePoint primaryPoint = primaryPoints.get(item.getPrimaryPointId());

            String title = item.getTitle();
            if (isBlank(title)) {
                throw BusinessException.badRequest("第 " + cardNo + " 张卡片的标题不能为空");
            }
            title = title.strip();
            if (title.length() > 255) {
                throw BusinessException.badRequest("第 " + cardNo + " 张卡片的标题不能超过 255 个字符");
            }
            String front = item.getFront();
            if (isBlank(front)) {
                throw BusinessException.badRequest("第 " + cardNo + " 张卡片的正面不能为空");
            }
            front = front.strip();

            CardBackContent rawBack = item.getBack();
            if (rawBack == null) {
                throw BusinessException.badRequest("第 " + cardNo + " 张卡片的背面内容不能为空");
            }
            if (isBlank(rawBack.getStandard())) {
                throw BusinessException.badRequest("第 " + cardNo + " 张卡片的标准说法不能为空");
            }
            List<String> causalChain = cleanTextList(rawBack.getCausalChain());
            if (causalChain.isEmpty()) {
                throw BusinessException.badRequest("第 " + cardNo + " 张卡片的因果链至少需要 1 条有效步骤");
            }
            CardBackContent normalizedBack = new CardBackContent(
                    rawBack.getStandard().strip(),
                    causalChain,
                    safeText(rawBack.getDiagram()),
                    safeText(rawBack.getMisconception()),
                    safeText(rawBack.getReality()),
                    cleanTextList(rawBack.getSignals())
            ).normalized();

            String slug = item.getSlug() == null ? "" : item.getSlug().strip();
            if (slug.isEmpty()) {
                slug = defaultSlug(primaryPoint);
            }
            if (slug.length() > 128) {
                throw BusinessException.badRequest("第 " + cardNo + " 张卡片的 slug 不能超过 128 个字符");
            }

            LinkedHashSet<Long> relatedIds = new LinkedHashSet<>();
            if (item.getRelatedPointIds() != null) {
                for (Long relatedId : item.getRelatedPointIds()) {
                    if (!Objects.equals(relatedId, primaryPoint.getId())) {
                        relatedIds.add(relatedId);
                    }
                }
            }

            preparedCards.add(new PreparedCard(
                    primaryPoint,
                    List.copyOf(relatedIds),
                    slug,
                    title,
                    front,
                    normalizedBack
            ));
        }

        Map<Long, TutorReviewCard> cardsByPoint = mapCardsByPoint(loadUserCards(userId));
        Map<Long, TutorReviewCard> cardsByPointAfterSave = new LinkedHashMap<>(cardsByPoint);
        List<TutorReviewCard> savedCards = new ArrayList<>();
        OffsetDateTime now = OffsetDateTime.now();
        for (PreparedCard prepared : preparedCards) {
            TutorReviewCard existing = cardsByPoint.get(prepared.primaryPoint().getId());
            if (existing != null) {
                existing.setRelatedPointIdsJson(toJson(prepared.relatedPointIds()));
                existing.setSlug(prepared.slug());
                existing.setTitle(prepared.title());
                existing.setFront(prepared.front());
                existing.setBackJson(prepared.back().toJson(objectMapper));
                existing.setUpdatedAt(now);
                reviewCardMapper.updateById(existing);
                savedCards.add(existing);
                cardsByPointAfterSave.put(prepared.primaryPoint().getId(), existing);
            } else {
                TutorReviewCard created = TutorReviewCard.builder()
                        .userId(userId)
                        .primaryPointId(prepared.primaryPoint().getId())
                        .relatedPointIdsJson(toJson(prepared.relatedPointIds()))
                        .slug(prepared.slug())
                        .title(prepared.title())
                        .front(prepared.front())
                        .backJson(prepared.back().toJson(objectMapper))
                        .createdAt(now)
                        .updatedAt(now)
                        .build();
                reviewCardMapper.insert(created);
                savedCards.add(created);
                cardsByPointAfterSave.put(prepared.primaryPoint().getId(), created);
            }
        }

        Map<Long, TutorKnowledgePoint> responsePoints = new LinkedHashMap<>(relatedOwnedPoints);
        responsePoints.putAll(primaryPoints);
        List<CardResponses.CardDto> responseCards = savedCards.stream()
                .map(card -> toCardDto(
                        card,
                        responsePoints.get(card.getPrimaryPointId()),
                        responsePoints,
                        cardsByPointAfterSave
                ))
                .toList();
        return CardResponses.ConfirmResponse.builder().cards(responseCards).build();
    }

    public CardResponses.CardListResponse listCards(Long userId, String keyword, String domain) {
        String normalizedKeyword = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);
        String normalizedDomain = domain == null ? "" : domain.strip();
        List<TutorReviewCard> cards = loadUserCards(userId);

        LinkedHashSet<Long> pointIds = new LinkedHashSet<>();
        for (TutorReviewCard card : cards) {
            if (card.getPrimaryPointId() != null) {
                pointIds.add(card.getPrimaryPointId());
            }
            pointIds.addAll(parseLongList(card.getRelatedPointIdsJson()));
        }
        Map<Long, TutorKnowledgePoint> ownedPoints = loadOwnedPoints(userId, pointIds);
        Map<Long, TutorReviewCard> cardsByPoint = mapCardsByPoint(cards);

        List<CardResponses.CardDto> result = new ArrayList<>();
        for (TutorReviewCard card : cards) {
            TutorKnowledgePoint primaryPoint = ownedPoints.get(card.getPrimaryPointId());
            if (primaryPoint == null) {
                continue;
            }
            List<String> domains = parseStringList(primaryPoint.getDomainsJson());
            if (!normalizedDomain.isEmpty()
                    && domains.stream().noneMatch(item -> item.equalsIgnoreCase(normalizedDomain))) {
                continue;
            }
            if (!normalizedKeyword.isEmpty()
                    && !matchesKeyword(card, primaryPoint, ownedPoints, normalizedKeyword)) {
                continue;
            }
            result.add(toCardDto(card, primaryPoint, ownedPoints, cardsByPoint));
        }
        return CardResponses.CardListResponse.builder().cards(result).build();
    }

    public CardResponses.CardDto getCardDetail(Long userId, Long cardId) {
        TutorReviewCard card = reviewCardMapper.selectById(cardId);
        if (card == null || !Objects.equals(card.getUserId(), userId)) {
            throw BusinessException.notFound("卡片不存在");
        }

        List<TutorReviewCard> userCards = loadUserCards(userId);
        Map<Long, TutorReviewCard> cardsByPoint = mapCardsByPoint(userCards);
        LinkedHashSet<Long> pointIds = new LinkedHashSet<>();
        pointIds.add(card.getPrimaryPointId());
        pointIds.addAll(parseLongList(card.getRelatedPointIdsJson()));
        Map<Long, TutorKnowledgePoint> ownedPoints = loadOwnedPoints(userId, pointIds);
        TutorKnowledgePoint primaryPoint = ownedPoints.get(card.getPrimaryPointId());
        if (primaryPoint == null) {
            throw BusinessException.notFound("卡片不存在");
        }
        return toCardDto(card, primaryPoint, ownedPoints, cardsByPoint);
    }

    private CardResponses.CardDto toCardDto(TutorReviewCard card,
                                            TutorKnowledgePoint primaryPoint,
                                            Map<Long, TutorKnowledgePoint> pointsById,
                                            Map<Long, TutorReviewCard> cardsByPoint) {
        if (primaryPoint == null) {
            throw BusinessException.notFound("卡片不存在");
        }
        List<Long> relatedIds = parseLongList(card.getRelatedPointIdsJson()).stream()
                .filter(id -> !Objects.equals(id, primaryPoint.getId()) && pointsById.containsKey(id))
                .toList();
        return CardResponses.CardDto.builder()
                .id(card.getId())
                .primaryPointId(primaryPoint.getId())
                .primaryPointName(primaryPoint.getName())
                .primaryPointStatus(primaryPoint.getStatus())
                .domains(parseStringList(primaryPoint.getDomainsJson()))
                .relatedPointIds(relatedIds)
                .relatedPoints(buildRelatedPoints(relatedIds, pointsById, cardsByPoint))
                .slug(card.getSlug())
                .title(card.getTitle())
                .front(card.getFront())
                .back(toBackDto(CardBackContent.fromJson(objectMapper, card.getBackJson()), primaryPoint))
                .createdAt(card.getCreatedAt())
                .updatedAt(card.getUpdatedAt())
                .build();
    }

    private List<CardResponses.RelatedPointDto> buildRelatedPoints(
            List<Long> relatedIds,
            Map<Long, TutorKnowledgePoint> pointsById,
            Map<Long, TutorReviewCard> cardsByPoint) {
        List<CardResponses.RelatedPointDto> relatedPoints = new ArrayList<>();
        for (Long relatedId : relatedIds) {
            TutorKnowledgePoint point = pointsById.get(relatedId);
            if (point == null) {
                continue;
            }
            TutorReviewCard relatedCard = cardsByPoint.get(relatedId);
            relatedPoints.add(CardResponses.RelatedPointDto.builder()
                    .id(point.getId())
                    .name(point.getName())
                    .status(point.getStatus())
                    .hasCard(relatedCard != null)
                    .cardId(relatedCard == null ? null : relatedCard.getId())
                    .domains(parseStringList(point.getDomainsJson()))
                    .build());
        }
        return relatedPoints;
    }

    private CardResponses.CardBackDto toBackDto(CardBackContent rawBack, TutorKnowledgePoint primaryPoint) {
        CardBackContent back = rawBack == null
                ? new CardBackContent()
                : rawBack.normalized();
        return CardResponses.CardBackDto.builder()
                .standard(back.getStandard())
                .causalChain(back.getCausalChain())
                .diagram(back.getDiagram())
                .misconception(back.getMisconception())
                .reality(back.getReality())
                .signals(back.getSignals())
                .userWords(safeText(primaryPoint.getUserWords()))
                .aiNote(safeText(primaryPoint.getAiNote()))
                .build();
    }

    private List<TutorLlmGateway.ChatTurn> loadRecentConversation(Long userId, Long sessionId) {
        List<TutorSessionMessage> messages = sessionMessageMapper.selectList(
                new LambdaQueryWrapper<TutorSessionMessage>()
                        .eq(TutorSessionMessage::getSessionId, sessionId)
                        .eq(TutorSessionMessage::getUserId, userId)
                        .orderByAsc(TutorSessionMessage::getId)
        );
        int fromIndex = Math.max(0, messages.size() - MAX_SESSION_CONTEXT_MESSAGES);
        List<TutorLlmGateway.ChatTurn> turns = new ArrayList<>();
        for (TutorSessionMessage message : messages.subList(fromIndex, messages.size())) {
            if (!isBlank(message.getContent())) {
                turns.add(new TutorLlmGateway.ChatTurn(
                        message.getRole() == null ? "user" : message.getRole(),
                        message.getContent()
                ));
            }
        }
        return turns;
    }

    private List<TutorReviewCard> loadUserCards(Long userId) {
        return reviewCardMapper.selectList(
                new LambdaQueryWrapper<TutorReviewCard>()
                        .eq(TutorReviewCard::getUserId, userId)
                        .orderByDesc(TutorReviewCard::getUpdatedAt)
                        .orderByDesc(TutorReviewCard::getId)
        );
    }

    private Map<Long, TutorReviewCard> mapCardsByPoint(List<TutorReviewCard> cards) {
        Map<Long, TutorReviewCard> byPoint = new LinkedHashMap<>();
        for (TutorReviewCard card : cards) {
            if (card.getPrimaryPointId() != null) {
                byPoint.putIfAbsent(card.getPrimaryPointId(), card);
            }
        }
        return byPoint;
    }

    private Map<Long, TutorKnowledgePoint> loadOwnedPoints(Long userId, Collection<Long> ids) {
        List<Long> distinctIds = ids == null ? List.of() : ids.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, TutorKnowledgePoint> owned = new LinkedHashMap<>();
        for (TutorKnowledgePoint point : knowledgePointMapper.selectBatchIds(distinctIds)) {
            if (point != null && Objects.equals(point.getUserId(), userId)) {
                owned.put(point.getId(), point);
            }
        }
        return owned;
    }

    private boolean isEligible(TutorKnowledgePoint point) {
        return point != null && ELIGIBLE_STATUSES.contains(point.getStatus());
    }

    private void requireEligible(TutorKnowledgePoint point) {
        if (!isEligible(point)) {
            throw BusinessException.badRequest(INELIGIBLE_MESSAGE);
        }
    }

    private boolean matchesKeyword(TutorReviewCard card,
                                   TutorKnowledgePoint primaryPoint,
                                   Map<Long, TutorKnowledgePoint> pointsById,
                                   String normalizedKeyword) {
        StringBuilder haystack = new StringBuilder();
        appendSearchText(haystack, card.getTitle());
        appendSearchText(haystack, card.getFront());
        appendSearchText(haystack, card.getSlug());
        appendSearchText(haystack, primaryPoint.getName());
        CardBackContent back = CardBackContent.fromJson(objectMapper, card.getBackJson());
        appendSearchText(haystack, back.getStandard());
        appendSearchText(haystack, back.getMisconception());
        appendSearchText(haystack, back.getReality());
        for (Long relatedId : parseLongList(card.getRelatedPointIdsJson())) {
            TutorKnowledgePoint relatedPoint = pointsById.get(relatedId);
            if (relatedPoint != null) {
                appendSearchText(haystack, relatedPoint.getName());
            }
        }
        return haystack.toString().toLowerCase(Locale.ROOT).contains(normalizedKeyword);
    }

    private void appendSearchText(StringBuilder builder, String value) {
        if (value != null) {
            builder.append(' ').append(value);
        }
    }

    private List<Long> parseLongList(String json) {
        if (isBlank(json)) {
            return List.of();
        }
        try {
            List<Long> values = objectMapper.readValue(json, new TypeReference<List<Long>>() {
            });
            if (values == null) {
                return List.of();
            }
            LinkedHashSet<Long> ids = new LinkedHashSet<>();
            for (Long value : values) {
                if (value != null) {
                    ids.add(value);
                }
            }
            return List.copyOf(ids);
        } catch (JsonProcessingException ex) {
            log.warn("Ignoring malformed related point ids JSON: {}", ex.getOriginalMessage());
            return List.of();
        }
    }

    private List<String> parseStringList(String json) {
        if (isBlank(json)) {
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
            log.warn("Ignoring malformed JSON list: {}", ex.getOriginalMessage());
            return List.of();
        }
    }

    private List<String> cleanTextList(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .toList();
    }

    private String defaultSlug(TutorKnowledgePoint point) {
        String name = point.getName() == null ? "" : point.getName();
        String ascii = Normalizer.normalize(name, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (ascii.isEmpty()) {
            ascii = "point";
        }
        String suffix = "-" + point.getId();
        int maxBaseLength = 128 - suffix.length();
        if (ascii.length() > maxBaseLength) {
            ascii = ascii.substring(0, Math.max(0, maxBaseLength)).replaceAll("-+$", "");
        }
        if (ascii.isEmpty()) {
            ascii = "point";
        }
        return ascii + suffix;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize card JSON", ex);
        }
    }

    private String safeText(String value) {
        return value == null ? "" : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private record PreparedCard(
            TutorKnowledgePoint primaryPoint,
            List<Long> relatedPointIds,
            String slug,
            String title,
            String front,
            CardBackContent back
    ) {
    }
}
