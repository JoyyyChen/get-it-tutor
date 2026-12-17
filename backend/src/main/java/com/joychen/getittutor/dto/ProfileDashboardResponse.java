package com.joychen.getittutor.dto;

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
public class ProfileDashboardResponse {

    private boolean initialized;
    private Radar radar;
    private Map<String, Integer> statusCounts;
    private int cardCount;
    private int dueTodayCount;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Radar {
        private List<Axis> axes;
        private List<Series> series;
        private int scaleMax;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Axis {
        private String key;
        private String name;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Series {
        private String status;
        private String name;
        private List<Integer> values;
    }
}
