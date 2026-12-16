package com.joychen.getittutor.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BannedWordRuleDto {

    @NotBlank(message = "禁用词不能为空")
    private String bad;

    @NotBlank(message = "替换词不能为空")
    private String good;

    private String except;
}
