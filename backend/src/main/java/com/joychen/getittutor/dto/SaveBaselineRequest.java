package com.joychen.getittutor.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SaveBaselineRequest {

    @NotEmpty(message = "领域档位不能为空")
    private Map<String, String> tiers;

    private List<String> languages;

    @NotEmpty(message = "请至少选择一种讲解方式")
    private List<String> scaffolds;

    private Map<String, List<String>> uncheckedVocab;

    @Valid
    private List<BannedWordRuleDto> bannedWords;

    private List<String> boundaries;
}
