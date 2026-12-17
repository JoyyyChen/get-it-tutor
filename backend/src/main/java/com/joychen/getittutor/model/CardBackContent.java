package com.joychen.getittutor.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Persistent card back content. User words and AI notes are intentionally absent:
 * they must always be projected from the primary knowledge point at read time.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"standard", "causalChain", "diagram", "misconception", "reality", "signals"})
public class CardBackContent {

    private String standard = "";

    @JsonAlias("chain")
    private List<String> causalChain = new ArrayList<>();

    private String diagram = "";

    private String misconception = "";

    private String reality = "";

    private List<String> signals = new ArrayList<>();

    public static CardBackContent fromJson(ObjectMapper objectMapper, String json) {
        if (json == null || json.isBlank()) {
            return new CardBackContent();
        }
        try {
            CardBackContent parsed = objectMapper.readValue(json, CardBackContent.class);
            return (parsed == null ? new CardBackContent() : parsed).normalized();
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize card back_json", ex);
        }
    }

    public String toJson(ObjectMapper objectMapper) {
        try {
            return objectMapper.writeValueAsString(normalized());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize card back_json", ex);
        }
    }

    /**
     * Legacy card back_json may miss standard/reality or use the old chain alias.
     * Missing text is normalized to an empty string, never invented or back-filled.
     */
    public CardBackContent normalized() {
        return new CardBackContent(
                safeText(standard),
                cleanList(causalChain),
                safeText(diagram),
                safeText(misconception),
                safeText(reality),
                cleanList(signals)
        );
    }

    private static List<String> cleanList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> cleaned = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                cleaned.add(value.trim());
            }
        }
        return List.copyOf(cleaned);
    }

    private static String safeText(String value) {
        return value == null ? "" : value.strip();
    }
}
