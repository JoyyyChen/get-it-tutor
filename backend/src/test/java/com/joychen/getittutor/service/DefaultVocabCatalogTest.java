package com.joychen.getittutor.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.common.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultVocabCatalogTest {

    private DefaultVocabCatalog catalog;

    @BeforeEach
    void setUp() {
        catalog = new DefaultVocabCatalog(new ObjectMapper());
    }

    @Test
    void metadataContainsAllSixDomainsLanguagesScaffoldsAndDefaultBannedWords() {
        assertThat(catalog.getDomains())
                .extracting(DefaultVocabCatalog.DomainMeta::key)
                .containsExactly("code", "dsa", "systems", "network", "database", "tooling");

        for (DefaultVocabCatalog.DomainMeta domain : catalog.getDomains()) {
            assertThat(domain.name()).isNotBlank();
            assertThat(domain.topics()).isNotBlank();
            assertThat(domain.tiers()).containsKeys("L0", "L1", "L2", "L3");
        }

        assertThat(catalog.getLanguageOptions()).contains("Python", "Java", "尽量少用代码");
        assertThat(catalog.getScaffoldOptions())
                .extracting(DefaultVocabCatalog.ScaffoldMeta::code)
                .containsExactly("analogy", "diagram", "code_trace");
        assertThat(catalog.getDefaultBannedWords())
                .isNotEmpty()
                .anySatisfy(rule -> {
                    assertThat(rule.bad()).isEqualTo("颗粒度");
                    assertThat(rule.good()).isNotBlank();
                    assertThat(rule.except()).isNotBlank();
                });
    }

    @Test
    void cumulativeVocabReturnsEmptyForL0AndAccumulatesL1L2L3() {
        assertThat(catalog.getCumulativeVocab("systems", "L0")).isEmpty();

        List<String> l1 = catalog.getCumulativeVocab("code", "L1");
        List<String> l2 = catalog.getCumulativeVocab("code", "L2");
        List<String> l3 = catalog.getCumulativeVocab("code", "L3");

        assertThat(l1).isNotEmpty();
        assertThat(l2).containsAll(l1);
        assertThat(l2.size()).isGreaterThan(l1.size());
        assertThat(l3).containsAll(l2);
        assertThat(l3.size()).isGreaterThan(l2.size());
        assertThat(l3).doesNotHaveDuplicates();
    }

    @Test
    void previewVocabComputesCumulativeVocabForAllRequestedDomains() {
        Map<String, String> tiers = new LinkedHashMap<>();
        tiers.put("code", "L2");
        tiers.put("dsa", "L1");
        tiers.put("systems", "L0");
        tiers.put("network", "L3");
        tiers.put("database", "L1");
        tiers.put("tooling", "L1");

        Map<String, List<String>> preview = catalog.previewVocab(tiers);

        assertThat(preview).containsKeys("code", "dsa", "systems", "network", "database", "tooling");
        assertThat(preview.get("systems")).isEmpty();
        assertThat(preview.get("code")).containsAll(catalog.getCumulativeVocab("code", "L1"));
        assertThat(preview.get("code")).isEqualTo(catalog.getCumulativeVocab("code", "L2"));
        assertThat(preview.get("network")).containsAll(catalog.getCumulativeVocab("network", "L2"));
        assertThat(preview.get("network")).isEqualTo(catalog.getCumulativeVocab("network", "L3"));
    }

    @Test
    void invalidDomainOrTierThrowsBadRequest() {
        assertThatThrownBy(() -> catalog.getCumulativeVocab("ai_magic", "L1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThatThrownBy(() -> catalog.getCumulativeVocab("code", "L4"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThatThrownBy(() -> catalog.previewVocab(Map.of("invalid_domain", "L1")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThatThrownBy(() -> catalog.validateFullTiers(Map.of("code", "L1")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThatThrownBy(() -> catalog.validateScaffolds(List.of("unknown_scaffold")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
