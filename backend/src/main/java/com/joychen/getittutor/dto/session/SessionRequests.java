package com.joychen.getittutor.dto.session;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

public final class SessionRequests {

    private SessionRequests() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateSessionRequest {
        @NotBlank(message = "问题内容不能为空")
        private String question;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FlashbackDecisionRequest {
        @NotBlank(message = "请选择 remembered 或 forgot")
        private String decision;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CheckpointConfirmRequest {
        private List<String> selectedOptions;
        private String customStickingPoint;
        private String pointName;
        private List<String> domains;
        private Long pointId;
        private Boolean forceNew;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ExplainStreamRequestDto {
        private String userInput;
        private String action;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class QuizSubmitRequest {
        @NotBlank(message = "请先写下你的理解作答")
        private String answer;
        private String mode;
        private Boolean hintRequested;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParkSessionRequest {
        private String breakpoint;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BlockSessionRequest {
        @NotBlank(message = "请说明卡住的原因")
        private String stuckReason;
        @NotBlank(message = "请填写所缺的前置概念名称")
        private String blockedBy;
    }
}
