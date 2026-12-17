package com.joychen.getittutor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.dto.ProfileDashboardResponse;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorProfile;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorProfileMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ProfileDashboardService {

    private static final List<StatusMeta> STATUSES = List.of(
            new StatusMeta("unknown", "未知"),
            new StatusMeta("in_progress", "学习中"),
            new StatusMeta("learned", "新学会"),
            new StatusMeta("mastered", "已掌握"),
            new StatusMeta("parked", "已搁置"),
            new StatusMeta("blocked", "卡住")
    );

    private final TutorProfileMapper tutorProfileMapper;
    private final TutorKnowledgePointMapper knowledgePointMapper;
    private final TutorReviewCardMapper reviewCardMapper;
    private final ReviewService reviewService;
    private final DefaultVocabCatalog defaultVocabCatalog;
    private final ObjectMapper objectMapper;

    public ProfileDashboardResponse getDashboard(Long userId) {
        int domainCount = DefaultVocabCatalog.DOMAIN_KEYS.size();
        int[][] cells = new int[STATUSES.size()][domainCount];
        int[] statusTotals = new int[STATUSES.size()];

        List<TutorKnowledgePoint> points = knowledgePointMapper.selectList(
                new LambdaQueryWrapper<TutorKnowledgePoint>().eq(TutorKnowledgePoint::getUserId, userId));
        for (TutorKnowledgePoint point : points) {
            int statusIndex = statusIndex(point.getStatus());
            if (statusIndex < 0) {
                continue;
            }
            statusTotals[statusIndex]++;
            for (String domain : legalDomains(point.getDomainsJson())) {
                int domainIndex = DefaultVocabCatalog.DOMAIN_KEYS.indexOf(domain);
                cells[statusIndex][domainIndex]++;
            }
        }

        Map<String, String> domainNames = new LinkedHashMap<>();
        for (DefaultVocabCatalog.DomainMeta meta : defaultVocabCatalog.getDomains()) {
            domainNames.put(meta.key(), meta.name());
        }

        List<ProfileDashboardResponse.Axis> axes = new ArrayList<>();
        for (String domain : DefaultVocabCatalog.DOMAIN_KEYS) {
            axes.add(ProfileDashboardResponse.Axis.builder()
                    .key(domain)
                    .name(domainNames.get(domain))
                    .build());
        }

        int scaleMax = 1;
        List<ProfileDashboardResponse.Series> series = new ArrayList<>();
        Map<String, Integer> statusCounts = new LinkedHashMap<>();
        for (int statusIndex = 0; statusIndex < STATUSES.size(); statusIndex++) {
            StatusMeta meta = STATUSES.get(statusIndex);
            List<Integer> values = new ArrayList<>(domainCount);
            for (int value : cells[statusIndex]) {
                scaleMax = Math.max(scaleMax, value);
                values.add(value);
            }
            series.add(ProfileDashboardResponse.Series.builder()
                    .status(meta.status())
                    .name(meta.name())
                    .values(List.copyOf(values))
                    .build());
            statusCounts.put(meta.status(), statusTotals[statusIndex]);
        }

        return ProfileDashboardResponse.builder()
                .initialized(isInitialized(userId))
                .radar(ProfileDashboardResponse.Radar.builder()
                        .axes(List.copyOf(axes))
                        .series(List.copyOf(series))
                        .scaleMax(scaleMax)
                        .build())
                .statusCounts(Collections.unmodifiableMap(statusCounts))
                .cardCount(countSavedCardAppearances(userId))
                .dueTodayCount(reviewService.getReviewBoard(userId, null, null).getDueTodayCount())
                .build();
    }

    private int countSavedCardAppearances(Long userId) {
        List<TutorReviewCard> cards = reviewCardMapper.selectList(
                new LambdaQueryWrapper<TutorReviewCard>().eq(TutorReviewCard::getUserId, userId));
        int total = 0;
        for (TutorReviewCard card : cards) {
            total += 1 + relatedItemCount(card.getRelatedPointIdsJson());
        }
        return total;
    }

    private int relatedItemCount(String json) {
        if (json == null || json.isBlank()) {
            return 0;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node == null || !node.isArray()) {
                return 0;
            }
            return node.size();
        } catch (JsonProcessingException ex) {
            return 0;
        }
    }

    private boolean isInitialized(Long userId) {
        TutorProfile profile = tutorProfileMapper.selectById(userId);
        return profile != null && Boolean.TRUE.equals(profile.getInitialized());
    }

    private int statusIndex(String status) {
        if (status == null) {
            return -1;
        }
        for (int i = 0; i < STATUSES.size(); i++) {
            if (STATUSES.get(i).status().equals(status)) {
                return i;
            }
        }
        return -1;
    }

    private Set<String> legalDomains(String domainsJson) {
        LinkedHashSet<String> domains = new LinkedHashSet<>();
        for (String raw : parseStringList(domainsJson)) {
            if (raw == null) {
                continue;
            }
            String domain = raw.trim();
            if (DefaultVocabCatalog.DOMAIN_KEY_SET.contains(domain)) {
                domains.add(domain);
            }
        }
        return domains;
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> values = objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
            return values == null ? List.of() : values;
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private record StatusMeta(String status, String name) {
    }
}
