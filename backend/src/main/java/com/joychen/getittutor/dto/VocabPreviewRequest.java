package com.joychen.getittutor.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class VocabPreviewRequest {

    @NotEmpty(message = "领域档位不能为空")
    private Map<String, String> tiers;
}
