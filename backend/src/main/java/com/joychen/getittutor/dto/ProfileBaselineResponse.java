package com.joychen.getittutor.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProfileBaselineResponse {

    private Boolean initialized;
    private Map<String, String> tiers;
    private List<String> languages;
    private List<String> scaffolds;
    private Map<String, List<String>> uncheckedVocab;
    private List<BannedWordRuleDto> bannedWords;
    private List<String> boundaries;
    private OffsetDateTime updatedAt;
}
