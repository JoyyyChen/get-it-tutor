package com.joychen.getittutor.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CardBackContentTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void serializesOnlyTheSixOwnedFieldsAndNeverPersistsUserWordsOrAiNote() throws Exception {
        String incoming = """
                {
                  "standard": "标准说法",
                  "causalChain": ["步骤一", "步骤二"],
                  "diagram": "flowchart LR\\n  A --> B",
                  "misconception": "误区",
                  "reality": "事实",
                  "signals": ["信号一"],
                  "userWords": "不应持久化",
                  "aiNote": "不应持久化"
                }
                """;

        CardBackContent content = CardBackContent.fromJson(objectMapper, incoming);
        JsonNode serialized = objectMapper.readTree(content.toJson(objectMapper));

        assertThat(serialized.fieldNames()).toIterable()
                .containsExactly("standard", "causalChain", "diagram", "misconception", "reality", "signals");
        assertThat(serialized.has("userWords")).isFalse();
        assertThat(serialized.has("aiNote")).isFalse();
        assertThat(serialized.path("standard").asText()).isEqualTo("标准说法");
        assertThat(serialized.path("causalChain")).hasSize(2);
    }

    @Test
    void readsLegacySeedJsonWithMissingStandardAndRealityAsEmptyStrings() {
        String legacy = """
                {
                  "causalChain": ["旧步骤一", "旧步骤二"],
                  "diagram": "graph LR\\n  A --> B",
                  "misconception": "旧误区",
                  "signals": ["旧信号"],
                  "userWords": "旧副本",
                  "aiNote": "旧副本"
                }
                """;

        CardBackContent content = CardBackContent.fromJson(objectMapper, legacy);

        assertThat(content.getStandard()).isEmpty();
        assertThat(content.getReality()).isEmpty();
        assertThat(content.getCausalChain()).containsExactly("旧步骤一", "旧步骤二");
        assertThat(content.getDiagram()).isEqualTo("graph LR\n  A --> B");
        assertThat(content.getMisconception()).isEqualTo("旧误区");
        assertThat(content.getSignals()).containsExactly("旧信号");
    }

    @Test
    void acceptsTheLegacyChainAliasAndNormalizesNullValues() {
        String legacy = """
                {
                  "chain": ["旧步骤一", "  "],
                  "standard": null,
                  "reality": null,
                  "diagram": null,
                  "signals": null
                }
                """;

        CardBackContent content = CardBackContent.fromJson(objectMapper, legacy);

        assertThat(content.getCausalChain()).containsExactly("旧步骤一");
        assertThat(content.getStandard()).isEmpty();
        assertThat(content.getReality()).isEmpty();
        assertThat(content.getDiagram()).isEmpty();
        assertThat(content.getSignals()).isEmpty();
    }

    @Test
    void blankJsonAndNullCollectionsProduceACompleteEmptyStructure() {
        CardBackContent blank = CardBackContent.fromJson(objectMapper, "");
        CardBackContent normalized = new CardBackContent(
                null,
                new ArrayList<>(Arrays.asList(null, " ", "保留")),
                null,
                null,
                null,
                null
        ).normalized();

        assertThat(blank.getStandard()).isEmpty();
        assertThat(blank.getCausalChain()).isEmpty();
        assertThat(blank.getSignals()).isEmpty();
        assertThat(normalized.getStandard()).isEmpty();
        assertThat(normalized.getReality()).isEmpty();
        assertThat(normalized.getCausalChain()).isEqualTo(List.of("保留"));
        assertThat(normalized.getSignals()).isEmpty();
    }
}
