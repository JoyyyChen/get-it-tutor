package com.joychen.getittutor.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpdateTierRequest {

    @NotBlank(message = "领域代号不能为空")
    private String domain;

    @NotBlank(message = "能力档位不能为空")
    private String tier;
}
