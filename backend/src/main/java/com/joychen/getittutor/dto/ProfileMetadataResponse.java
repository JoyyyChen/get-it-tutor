package com.joychen.getittutor.dto;

import com.joychen.getittutor.service.DefaultVocabCatalog;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProfileMetadataResponse {

    private List<DefaultVocabCatalog.DomainMeta> domains;
    private List<String> languageOptions;
    private List<DefaultVocabCatalog.ScaffoldMeta> scaffoldOptions;
    private List<BannedWordRuleDto> defaultBannedWords;
}
