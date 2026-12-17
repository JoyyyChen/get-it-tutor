package com.joychen.getittutor.dto.card;

import com.joychen.getittutor.model.CardBackContent;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

public final class CardRequests {

    private CardRequests() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PreviewRequest {
        private List<Long> pointIds;
        private Long sessionId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ConfirmRequest {
        private List<ConfirmCardItem> cards;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ConfirmCardItem {
        private Long primaryPointId;
        private List<Long> relatedPointIds;
        private String slug;
        private String title;
        private String front;
        private CardBackContent back;
    }
}
