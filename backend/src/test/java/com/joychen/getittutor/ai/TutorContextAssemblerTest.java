package com.joychen.getittutor.ai;

import com.joychen.getittutor.dto.BannedWordRuleDto;
import com.joychen.getittutor.dto.SaveBaselineRequest;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.service.ProfileService;
import com.joychen.getittutor.vector.InMemoryKnowledgeVectorGateway;
import com.joychen.getittutor.vector.PublicKbIngestionRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class TutorContextAssemblerTest {

    @Autowired
    private TutorContextAssembler tutorContextAssembler;

    @Autowired
    private ProfileService profileService;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorKnowledgePointMapper tutorKnowledgePointMapper;

    @Autowired
    private PublicKbIngestionRunner publicKbIngestionRunner;

    @Autowired
    private InMemoryKnowledgeVectorGateway inMemoryKnowledgeVectorGateway;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        inMemoryKnowledgeVectorGateway.clearAll();
        publicKbIngestionRunner.ingestAll();
    }

    @Test
    void uninitializedUserFallsBackToAllL0WithEmptyKnownVocab() {
        TutorUser user = insertUser("uninit_user");

        TutorContextSnapshot snapshot = tutorContextAssembler.assemble(
                user.getId(),
                "Redis BGSAVE 为什么不会瞬间内存翻倍",
                List.of("systems", "database"),
                List.of()
        );

        assertThat(snapshot.profileInitialized()).isFalse();
        assertThat(snapshot.tiers().values()).containsOnly("L0");
        assertThat(snapshot.effectiveTier()).isEqualTo("L0");
        assertThat(snapshot.knownVocab()).isEmpty();
        assertThat(snapshot.publicKbHits()).isNotEmpty();
        assertThat(snapshot.renderedSystemContext()).contains("按全 L0 兜底");
    }

    @Test
    void initializedUserRespectsLowestCrossDomainTierUncheckedVocabBannedWordsAndBoundaries() {
        TutorUser user = insertUser("init_user");

        SaveBaselineRequest req = SaveBaselineRequest.builder()
                .tiers(Map.of(
                        "code", "L3",
                        "dsa", "L2",
                        "systems", "L1",
                        "network", "L2",
                        "database", "L3",
                        "tooling", "L2"
                ))
                .languages(List.of("Java", "Python"))
                .scaffolds(List.of("analogy", "diagram"))
                .uncheckedVocab(Map.of(
                        "network", List.of("TCP", "TLS")
                ))
                .bannedWords(List.of(
                        BannedWordRuleDto.builder().bad("心智负担").good("要记的东西多").except("").build(),
                        BannedWordRuleDto.builder().bad("颗粒度").good("细致程度").except("锁粒度").build()
                ))
                .boundaries(List.of("不要默认我会 Linux 内核源码和汇编"))
                .build();
        profileService.saveBaseline(user.getId(), req);

        OffsetDateTime now = OffsetDateTime.now();
        tutorKnowledgePointMapper.insert(TutorKnowledgePoint.builder()
                .userId(user.getId())
                .name("写时复制 (Copy-on-Write)")
                .domainsJson("[\"systems\"]")
                .status("mastered")
                .keyMaterialJson("[]")
                .signalsJson("[]")
                .box(4)
                .createdAt(now)
                .updatedAt(now)
                .build());

        tutorKnowledgePointMapper.insert(TutorKnowledgePoint.builder()
                .userId(user.getId())
                .name("多级页表与 TLB")
                .domainsJson("[\"systems\"]")
                .status("blocked")
                .keyMaterialJson("[]")
                .signalsJson("[]")
                .box(1)
                .createdAt(now)
                .updatedAt(now)
                .build());

        // Cross-domain query covering database (L3) + systems (L1) => effectiveTier MUST be L1
        TutorContextSnapshot snapshot = tutorContextAssembler.assemble(
                user.getId(),
                "Redis BGSAVE 写时复制 内存页",
                List.of("database", "systems"),
                List.of("已掌握写时复制，可只说明与本次问题的联系")
        );

        assertThat(snapshot.profileInitialized()).isTrue();
        assertThat(snapshot.effectiveTier()).isEqualTo("L1");
        assertThat(snapshot.knownVocab()).doesNotContain("TCP", "TLS");
        assertThat(snapshot.unknownPoints()).contains("TCP", "TLS", "多级页表与 TLB");
        assertThat(snapshot.learnedPoints()).contains("写时复制 (Copy-on-Write)");
        assertThat(snapshot.languages()).containsExactly("Java", "Python");
        assertThat(snapshot.scaffolds()).containsExactly("analogy", "diagram");
        assertThat(snapshot.renderedSystemContext())
                .contains("跨领域生效最低档位: L1")
                .contains("禁用「心智负担」→ 改用「要记的东西多」")
                .contains("例外保留：锁粒度")
                .contains("不要默认我会 Linux 内核源码和汇编")
                .contains("已掌握写时复制")
                .contains("写时复制");
    }

    private TutorUser insertUser(String username) {
        TutorUser user = TutorUser.builder()
                .username(username)
                .passwordHash("hash")
                .isGuest(false)
                .createdAt(OffsetDateTime.now())
                .build();
        tutorUserMapper.insert(user);
        return user;
    }
}
