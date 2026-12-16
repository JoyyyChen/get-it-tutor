package com.joychen.getittutor.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.joychen.getittutor.dto.BannedWordRuleDto;
import com.joychen.getittutor.dto.ProfileBaselineResponse;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.service.DefaultVocabCatalog;
import com.joychen.getittutor.service.ProfileService;
import com.joychen.getittutor.vector.KnowledgeVectorGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class TutorContextAssembler {

    private static final Map<String, Integer> TIER_ORDER = Map.of(
            "L0", 0,
            "L1", 1,
            "L2", 2,
            "L3", 3
    );

    private final ProfileService profileService;
    private final DefaultVocabCatalog defaultVocabCatalog;
    private final TutorKnowledgePointMapper tutorKnowledgePointMapper;
    private final KnowledgeVectorGateway knowledgeVectorGateway;

    public TutorContextSnapshot assemble(Long userId,
                                         String query,
                                         List<String> targetDomains,
                                         List<String> relatedHints) {
        ProfileBaselineResponse baseline = profileService.getBaseline(userId);
        boolean initialized = Boolean.TRUE.equals(baseline.getInitialized());

        Map<String, String> tiers = new LinkedHashMap<>();
        if (!initialized) {
            for (String domain : DefaultVocabCatalog.DOMAIN_KEYS) {
                tiers.put(domain, "L0");
            }
        } else {
            for (String domain : DefaultVocabCatalog.DOMAIN_KEYS) {
                tiers.put(domain, baseline.getTiers().getOrDefault(domain, "L0"));
            }
        }

        List<String> validTargetDomains = normalizeTargetDomains(targetDomains);
        String effectiveTier = computeEffectiveTier(tiers, validTargetDomains, initialized);

        // Compute known vocab = cumulative default vocab minus unchecked vocab
        Set<String> uncheckedSet = new LinkedHashSet<>();
        if (initialized && baseline.getUncheckedVocab() != null) {
            baseline.getUncheckedVocab().values().forEach(list -> {
                if (list != null) {
                    uncheckedSet.addAll(list);
                }
            });
        }

        Set<String> knownVocabSet = new LinkedHashSet<>();
        if (initialized) {
            Map<String, List<String>> preview = defaultVocabCatalog.previewVocab(tiers);
            for (List<String> domainTerms : preview.values()) {
                for (String term : domainTerms) {
                    if (!uncheckedSet.contains(term)) {
                        knownVocabSet.add(term);
                    }
                }
            }
        }

        // Load user's knowledge points
        List<TutorKnowledgePoint> allPoints = tutorKnowledgePointMapper.selectList(
                new LambdaQueryWrapper<TutorKnowledgePoint>()
                        .eq(TutorKnowledgePoint::getUserId, userId)
        );
        Set<String> learnedSet = new LinkedHashSet<>();
        Set<String> unknownSet = new LinkedHashSet<>(uncheckedSet);
        for (TutorKnowledgePoint point : allPoints) {
            String status = point.getStatus();
            if ("mastered".equals(status) || "learned".equals(status)) {
                learnedSet.add(point.getName());
            } else if ("unknown".equals(status) || "parked".equals(status) || "blocked".equals(status)) {
                unknownSet.add(point.getName());
            }
        }

        List<String> languages = initialized && baseline.getLanguages() != null ? baseline.getLanguages() : List.of();
        List<String> scaffolds = baseline.getScaffolds() != null ? baseline.getScaffolds() : List.of("analogy", "diagram");
        List<BannedWordRuleDto> bannedWords = baseline.getBannedWords() != null ? baseline.getBannedWords() : List.of();
        List<String> boundaries = initialized && baseline.getBoundaries() != null ? baseline.getBoundaries() : List.of();
        List<String> safeHints = relatedHints == null ? List.of() : List.copyOf(relatedHints);

        List<KnowledgeVectorGateway.PublicKbHit> publicKbHits = (query == null || query.isBlank())
                ? List.of()
                : knowledgeVectorGateway.searchPublicKb(query, 3);

        List<String> knownVocab = List.copyOf(knownVocabSet);
        List<String> learnedPoints = List.copyOf(learnedSet);
        List<String> unknownPoints = List.copyOf(unknownSet);

        String rendered = renderSystemContext(
                initialized,
                tiers,
                validTargetDomains,
                effectiveTier,
                knownVocab,
                learnedPoints,
                unknownPoints,
                languages,
                scaffolds,
                bannedWords,
                boundaries,
                safeHints,
                publicKbHits
        );

        return new TutorContextSnapshot(
                userId,
                initialized,
                Map.copyOf(tiers),
                validTargetDomains,
                effectiveTier,
                knownVocab,
                learnedPoints,
                unknownPoints,
                languages,
                scaffolds,
                bannedWords,
                boundaries,
                safeHints,
                publicKbHits,
                rendered
        );
    }

    private List<String> normalizeTargetDomains(List<String> targetDomains) {
        if (targetDomains == null || targetDomains.isEmpty()) {
            return List.of();
        }
        List<String> valid = new ArrayList<>();
        for (String d : targetDomains) {
            if (d != null && DefaultVocabCatalog.DOMAIN_KEY_SET.contains(d.trim()) && !valid.contains(d.trim())) {
                valid.add(d.trim());
            }
        }
        return List.copyOf(valid);
    }

    private String computeEffectiveTier(Map<String, String> tiers, List<String> targetDomains, boolean initialized) {
        if (!initialized) {
            return "L0";
        }
        List<String> domainsToCheck = targetDomains.isEmpty() ? DefaultVocabCatalog.DOMAIN_KEYS : targetDomains;
        String lowest = "L3";
        int lowestRank = TIER_ORDER.get(lowest);
        for (String domain : domainsToCheck) {
            String tier = tiers.getOrDefault(domain, "L0");
            int rank = TIER_ORDER.getOrDefault(tier, 0);
            if (rank < lowestRank) {
                lowestRank = rank;
                lowest = tier;
            }
        }
        return lowest;
    }

    private String renderSystemContext(
            boolean initialized,
            Map<String, String> tiers,
            List<String> targetDomains,
            String effectiveTier,
            List<String> knownVocab,
            List<String> learnedPoints,
            List<String> unknownPoints,
            List<String> languages,
            List<String> scaffolds,
            List<BannedWordRuleDto> bannedWords,
            List<String> boundaries,
            List<String> relatedHints,
            List<KnowledgeVectorGateway.PublicKbHit> publicKbHits
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("【学习者个人知识基线与教学约束】\n");
        sb.append("- 定级状态: ").append(initialized ? "已完成个人定级" : "尚未定级（按全 L0 兜底，用最通俗白话讲解，结束时温和提醒可前往定级）").append("\n");
        sb.append("- 6 领域档位: ").append(tiers).append("\n");
        if (!targetDomains.isEmpty()) {
            sb.append("- 本题涉及领域: ").append(targetDomains).append("，跨领域生效最低档位: ").append(effectiveTier).append("\n");
        } else {
            sb.append("- 本题生效档位: ").append(effectiveTier).append("\n");
        }
        sb.append("- 熟悉编程语言: ").append(languages.isEmpty() ? "未指定（尽量用伪代码或白话）" : String.join("、", languages)).append("\n");
        sb.append("- 讲解方式偏好: ").append(String.join("、", scaffolds)).append("\n");
        sb.append("- 默认已知词（可直接使用）: ").append(knownVocab.isEmpty() ? "无" : String.join("、", knownVocab)).append("\n");
        sb.append("- 已学/已掌握知识点: ").append(learnedPoints.isEmpty() ? "无" : String.join("、", learnedPoints)).append("\n");
        sb.append("- 未知/未掌握词（出现时必须先用白话解释）: ").append(unknownPoints.isEmpty() ? "无" : String.join("、", unknownPoints)).append("\n");

        if (!bannedWords.isEmpty()) {
            sb.append("- 禁用词替换规则（严格遵守）:\n");
            for (BannedWordRuleDto rule : bannedWords) {
                sb.append("  * 禁用「").append(rule.getBad()).append("」→ 改用「").append(rule.getGood()).append("」");
                if (rule.getExcept() != null && !rule.getExcept().isBlank()) {
                    sb.append("（例外保留：").append(rule.getExcept()).append("）");
                }
                sb.append("\n");
            }
        }

        if (!boundaries.isEmpty()) {
            sb.append("- 防高估边界（不得默认用户已会以下能力）:\n");
            for (String b : boundaries) {
                sb.append("  * ").append(b).append("\n");
            }
        }

        if (!relatedHints.isEmpty()) {
            sb.append("- 与已学知识的关联提示（仅简要说明关系，不展开完整闪回）:\n");
            for (String hint : relatedHints) {
                sb.append("  * ").append(hint).append("\n");
            }
        }

        if (!publicKbHits.isEmpty()) {
            sb.append("- 公共教材核心因果链参考（只读素材，按学习者档位转译后讲解）:\n");
            for (KnowledgeVectorGateway.PublicKbHit hit : publicKbHits) {
                sb.append("  [教材: ").append(hit.title()).append("]\n");
                sb.append(hit.content()).append("\n");
            }
        }

        sb.append("\n【苏格拉底式分步教学铁律】\n");
        sb.append("1. 每次回复只推进 1 个逻辑步骤，短句分段，严禁一次性把完整长篇答案倾倒出来。\n");
        sb.append("2. 每一步结尾必须附带 1 个低门槛微互动问题，引导学习者自己推演下一步。\n");
        sb.append("3. 严禁修改数据库状态或直接宣布知识点已掌握；只负责诊断、拆解、出题与判分。\n");
        return sb.toString();
    }
}
