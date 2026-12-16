package com.joychen.getittutor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.BannedWordRuleDto;
import com.joychen.getittutor.dto.ProfileBaselineResponse;
import com.joychen.getittutor.dto.ProfileMetadataResponse;
import com.joychen.getittutor.dto.SaveBaselineRequest;
import com.joychen.getittutor.dto.UpdateRulesRequest;
import com.joychen.getittutor.dto.UpdateTierRequest;
import com.joychen.getittutor.dto.VocabPreviewRequest;
import com.joychen.getittutor.dto.VocabPreviewResponse;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorProfile;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorProfileMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ProfileService {

    private static final String STATUS_UNKNOWN = "unknown";

    private final DefaultVocabCatalog defaultVocabCatalog;
    private final TutorProfileMapper tutorProfileMapper;
    private final TutorKnowledgePointMapper tutorKnowledgePointMapper;
    private final ObjectMapper objectMapper;

    public ProfileMetadataResponse getMetadata() {
        return ProfileMetadataResponse.builder()
                .domains(defaultVocabCatalog.getDomains())
                .languageOptions(defaultVocabCatalog.getLanguageOptions())
                .scaffoldOptions(defaultVocabCatalog.getScaffoldOptions())
                .defaultBannedWords(toRuleDtos(defaultVocabCatalog.getDefaultBannedWords()))
                .build();
    }

    public VocabPreviewResponse previewVocab(VocabPreviewRequest request) {
        if (request == null) {
            throw BusinessException.badRequest("请求体不能为空");
        }
        Map<String, List<String>> domains = defaultVocabCatalog.previewVocab(request.getTiers());
        return VocabPreviewResponse.builder()
                .domains(domains)
                .build();
    }

    public ProfileBaselineResponse getBaseline(Long userId) {
        TutorProfile profile = tutorProfileMapper.selectById(userId);
        if (profile == null || !Boolean.TRUE.equals(profile.getInitialized())) {
            return ProfileBaselineResponse.builder()
                    .initialized(false)
                    .tiers(new LinkedHashMap<>(defaultVocabCatalog.getDefaultTiers()))
                    .languages(List.of())
                    .scaffolds(List.of("analogy", "diagram"))
                    .uncheckedVocab(new LinkedHashMap<>())
                    .bannedWords(toRuleDtos(defaultVocabCatalog.getDefaultBannedWords()))
                    .boundaries(List.of())
                    .updatedAt(null)
                    .build();
        }
        return toBaselineResponse(profile);
    }

    @Transactional
    public ProfileBaselineResponse saveBaseline(Long userId, SaveBaselineRequest request) {
        if (request == null) {
            throw BusinessException.badRequest("请求体不能为空");
        }

        defaultVocabCatalog.validateFullTiers(request.getTiers());
        defaultVocabCatalog.validateScaffolds(request.getScaffolds());

        Map<String, String> normalizedTiers = normalizeTiers(request.getTiers());
        List<String> normalizedLanguages = normalizeStringList(request.getLanguages());
        List<String> normalizedScaffolds = normalizeStringList(request.getScaffolds());
        Map<String, List<String>> normalizedUnchecked = normalizeUncheckedVocab(
                request.getUncheckedVocab(), normalizedTiers);
        List<BannedWordRuleDto> normalizedBannedWords = normalizeBannedWords(request.getBannedWords());
        List<String> normalizedBoundaries = normalizeStringList(request.getBoundaries());

        TutorProfile existing = tutorProfileMapper.selectById(userId);
        Set<String> oldUncheckedTerms = existing == null
                ? Set.of()
                : extractAllTerms(parseUncheckedVocab(existing.getUncheckedVocabJson()));

        OffsetDateTime now = OffsetDateTime.now();
        TutorProfile entity = TutorProfile.builder()
                .userId(userId)
                .initialized(true)
                .tiersJson(toJson(normalizedTiers))
                .languagesJson(toJson(normalizedLanguages))
                .scaffoldsJson(toJson(normalizedScaffolds))
                .uncheckedVocabJson(toJson(normalizedUnchecked))
                .bannedWordsJson(toJson(normalizedBannedWords))
                .boundariesJson(toJson(normalizedBoundaries))
                .updatedAt(now)
                .build();

        if (existing == null) {
            tutorProfileMapper.insert(entity);
        } else {
            tutorProfileMapper.updateById(entity);
        }

        syncUncheckedVocabPoints(userId, oldUncheckedTerms, normalizedUnchecked, now);

        return toBaselineResponse(entity);
    }

    @Transactional
    public ProfileBaselineResponse updateTier(Long userId, UpdateTierRequest request) {
        if (request == null) {
            throw BusinessException.badRequest("请求体不能为空");
        }
        defaultVocabCatalog.validateDomain(request.getDomain());
        defaultVocabCatalog.validateTier(request.getTier());

        TutorProfile existing = requireInitializedProfile(userId);

        Map<String, String> tiers = parseTiers(existing.getTiersJson());
        tiers.put(request.getDomain(), request.getTier());
        Map<String, String> normalizedTiers = normalizeTiers(tiers);

        OffsetDateTime now = OffsetDateTime.now();
        existing.setTiersJson(toJson(normalizedTiers));

        if ("L0".equals(request.getTier())) {
            Map<String, List<String>> currentUnchecked = parseUncheckedVocab(existing.getUncheckedVocabJson());
            if (currentUnchecked.containsKey(request.getDomain())) {
                Set<String> oldTerms = extractAllTerms(currentUnchecked);
                currentUnchecked.remove(request.getDomain());
                existing.setUncheckedVocabJson(toJson(currentUnchecked));
                syncUncheckedVocabPoints(userId, oldTerms, currentUnchecked, now);
            }
        }

        existing.setUpdatedAt(now);
        tutorProfileMapper.updateById(existing);

        return toBaselineResponse(existing);
    }

    @Transactional
    public ProfileBaselineResponse updateRules(Long userId, UpdateRulesRequest request) {
        if (request == null) {
            throw BusinessException.badRequest("请求体不能为空");
        }

        TutorProfile existing = requireInitializedProfile(userId);

        List<BannedWordRuleDto> normalizedBannedWords = normalizeBannedWords(request.getBannedWords());
        List<String> normalizedBoundaries = normalizeStringList(request.getBoundaries());

        existing.setBannedWordsJson(toJson(normalizedBannedWords));
        existing.setBoundariesJson(toJson(normalizedBoundaries));
        existing.setUpdatedAt(OffsetDateTime.now());
        tutorProfileMapper.updateById(existing);

        return toBaselineResponse(existing);
    }

    private TutorProfile requireInitializedProfile(Long userId) {
        TutorProfile existing = tutorProfileMapper.selectById(userId);
        if (existing == null || !Boolean.TRUE.equals(existing.getInitialized())) {
            throw BusinessException.badRequest("请先完成首次知识基线定级");
        }
        return existing;
    }

    private void syncUncheckedVocabPoints(
            Long userId,
            Set<String> oldTerms,
            Map<String, List<String>> newUncheckedByDomain,
            OffsetDateTime now
    ) {
        Map<String, LinkedHashSet<String>> newTermDomains = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : newUncheckedByDomain.entrySet()) {
            String domain = entry.getKey();
            for (String term : entry.getValue()) {
                newTermDomains.computeIfAbsent(term, k -> new LinkedHashSet<>()).add(domain);
            }
        }

        for (Map.Entry<String, LinkedHashSet<String>> entry : newTermDomains.entrySet()) {
            String term = entry.getKey();
            LinkedHashSet<String> targetDomains = entry.getValue();

            List<TutorKnowledgePoint> existingPoints = tutorKnowledgePointMapper.selectList(
                    new LambdaQueryWrapper<TutorKnowledgePoint>()
                            .eq(TutorKnowledgePoint::getUserId, userId)
                            .eq(TutorKnowledgePoint::getName, term)
            );

            if (existingPoints.isEmpty()) {
                TutorKnowledgePoint point = TutorKnowledgePoint.builder()
                        .userId(userId)
                        .name(term)
                        .domainsJson(toJson(new ArrayList<>(targetDomains)))
                        .status(STATUS_UNKNOWN)
                        .keyMaterialJson("[]")
                        .signalsJson("[]")
                        .box(1)
                        .createdAt(now)
                        .updatedAt(now)
                        .build();
                tutorKnowledgePointMapper.insert(point);
                continue;
            }

            // Never downgrade or modify any non-unknown knowledge point
            for (TutorKnowledgePoint point : existingPoints) {
                if (!STATUS_UNKNOWN.equals(point.getStatus())) {
                    continue;
                }
                LinkedHashSet<String> mergedDomains = new LinkedHashSet<>(parseStringList(point.getDomainsJson()));
                boolean changed = mergedDomains.addAll(targetDomains);
                if (changed) {
                    point.setDomainsJson(toJson(new ArrayList<>(mergedDomains)));
                    point.setUpdatedAt(now);
                    tutorKnowledgePointMapper.updateById(point);
                }
            }
        }

        // Remove previously unchecked terms that are no longer unchecked, ONLY if still status == "unknown"
        for (String oldTerm : oldTerms) {
            if (!newTermDomains.containsKey(oldTerm)) {
                tutorKnowledgePointMapper.delete(
                        new LambdaQueryWrapper<TutorKnowledgePoint>()
                                .eq(TutorKnowledgePoint::getUserId, userId)
                                .eq(TutorKnowledgePoint::getName, oldTerm)
                                .eq(TutorKnowledgePoint::getStatus, STATUS_UNKNOWN)
                );
            }
        }
    }

    private Map<String, String> normalizeTiers(Map<String, String> tiers) {
        Map<String, String> normalized = new LinkedHashMap<>();
        for (String domain : DefaultVocabCatalog.DOMAIN_KEYS) {
            normalized.put(domain, tiers.get(domain));
        }
        return normalized;
    }

    private Map<String, List<String>> normalizeUncheckedVocab(
            Map<String, List<String>> rawUnchecked,
            Map<String, String> normalizedTiers
    ) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        if (rawUnchecked == null || rawUnchecked.isEmpty()) {
            return result;
        }
        for (String domain : rawUnchecked.keySet()) {
            defaultVocabCatalog.validateDomain(domain);
        }
        for (String domain : DefaultVocabCatalog.DOMAIN_KEYS) {
            if ("L0".equals(normalizedTiers.get(domain))) {
                continue;
            }
            List<String> terms = normalizeStringList(rawUnchecked.get(domain));
            if (!terms.isEmpty()) {
                result.put(domain, terms);
            }
        }
        return result;
    }

    private List<BannedWordRuleDto> normalizeBannedWords(List<BannedWordRuleDto> rules) {
        if (rules == null || rules.isEmpty()) {
            return List.of();
        }
        List<BannedWordRuleDto> result = new ArrayList<>();
        for (BannedWordRuleDto rule : rules) {
            if (rule == null) {
                throw BusinessException.badRequest("禁用词规则不能包含空项");
            }
            String bad = rule.getBad() == null ? "" : rule.getBad().trim();
            String good = rule.getGood() == null ? "" : rule.getGood().trim();
            String except = rule.getExcept() == null ? "" : rule.getExcept().trim();
            if (bad.isEmpty() || good.isEmpty()) {
                throw BusinessException.badRequest("禁用词规则的禁用词(bad)与替换词(good)均不能为空");
            }
            result.add(BannedWordRuleDto.builder()
                    .bad(bad)
                    .good(good)
                    .except(except)
                    .build());
        }
        return result;
    }

    private List<String> normalizeStringList(List<String> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String item : items) {
            if (item != null) {
                String trimmed = item.trim();
                if (!trimmed.isEmpty()) {
                    set.add(trimmed);
                }
            }
        }
        return new ArrayList<>(set);
    }

    private Set<String> extractAllTerms(Map<String, List<String>> uncheckedByDomain) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        for (List<String> list : uncheckedByDomain.values()) {
            terms.addAll(list);
        }
        return terms;
    }

    private List<BannedWordRuleDto> toRuleDtos(List<DefaultVocabCatalog.BannedWordRule> rules) {
        return rules.stream()
                .map(r -> BannedWordRuleDto.builder()
                        .bad(r.bad())
                        .good(r.good())
                        .except(r.except() == null ? "" : r.except())
                        .build())
                .toList();
    }

    private ProfileBaselineResponse toBaselineResponse(TutorProfile profile) {
        return ProfileBaselineResponse.builder()
                .initialized(Boolean.TRUE.equals(profile.getInitialized()))
                .tiers(parseTiers(profile.getTiersJson()))
                .languages(parseStringList(profile.getLanguagesJson()))
                .scaffolds(parseStringList(profile.getScaffoldsJson()))
                .uncheckedVocab(parseUncheckedVocab(profile.getUncheckedVocabJson()))
                .bannedWords(parseBannedWords(profile.getBannedWordsJson()))
                .boundaries(parseStringList(profile.getBoundariesJson()))
                .updatedAt(profile.getUpdatedAt())
                .build();
    }

    private Map<String, String> parseTiers(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>(defaultVocabCatalog.getDefaultTiers());
        }
        try {
            Map<String, String> parsed = objectMapper.readValue(json, new TypeReference<>() {});
            Map<String, String> ordered = new LinkedHashMap<>();
            for (String domain : DefaultVocabCatalog.DOMAIN_KEYS) {
                ordered.put(domain, parsed.getOrDefault(domain, "L1"));
            }
            return ordered;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize tiersJson", e);
        }
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize JSON string list", e);
        }
    }

    private Map<String, List<String>> parseUncheckedVocab(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize uncheckedVocabJson", e);
        }
    }

    private List<BannedWordRuleDto> parseBannedWords(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize bannedWordsJson", e);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize profile JSON", e);
        }
    }
}
