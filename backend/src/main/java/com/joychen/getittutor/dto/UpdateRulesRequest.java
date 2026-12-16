package com.joychen.getittutor.dto;

import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateRulesRequest {

    @Valid
    private List<BannedWordRuleDto> bannedWords;

    private List<String> boundaries;
}
