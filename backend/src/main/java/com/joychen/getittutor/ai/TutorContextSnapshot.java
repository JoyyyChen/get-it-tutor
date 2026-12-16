package com.joychen.getittutor.ai;

import com.joychen.getittutor.dto.BannedWordRuleDto;
import com.joychen.getittutor.vector.KnowledgeVectorGateway;

import java.util.List;
import java.util.Map;

public record TutorContextSnapshot(
        Long userId,
        boolean profileInitialized,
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
        List<KnowledgeVectorGateway.PublicKbHit> publicKbHits,
        String renderedSystemContext
) {
}
