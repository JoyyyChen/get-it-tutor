package com.joychen.getittutor.vector;

import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class KnowledgeRetrievalTest {

    @Autowired
    private PublicKbIngestionRunner publicKbIngestionRunner;

    @Autowired
    private KnowledgeVectorGateway knowledgeVectorGateway;

    @Autowired
    private InMemoryKnowledgeVectorGateway inMemoryKnowledgeVectorGateway;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorKnowledgePointMapper tutorKnowledgePointMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        inMemoryKnowledgeVectorGateway.clearAll();
    }

    @Test
    void publicKbIngestionIsIdempotentAndHitsCoreCausalChains() {
        PublicKbIngestionRunner.IngestionSummary first = publicKbIngestionRunner.ingestAll();
        assertThat(first.totalDocs()).isEqualTo(5);
        assertThat(first.ingestedDocs()).isEqualTo(5);
        assertThat(first.skippedDocs()).isEqualTo(0);
        long chunksAfterFirst = knowledgeVectorGateway.countPublicKbChunks();
        assertThat(chunksAfterFirst).isGreaterThanOrEqualTo(15);

        // Second ingestion must skip all 5 unchanged documents
        PublicKbIngestionRunner.IngestionSummary second = publicKbIngestionRunner.ingestAll();
        assertThat(second.ingestedDocs()).isEqualTo(0);
        assertThat(second.skippedDocs()).isEqualTo(5);
        assertThat(knowledgeVectorGateway.countPublicKbChunks()).isEqualTo(chunksAfterFirst);

        // Query Redis BGSAVE Copy-on-Write
        List<KnowledgeVectorGateway.PublicKbHit> cowHits =
                knowledgeVectorGateway.searchPublicKb("Redis BGSAVE 为什么不会瞬间内存翻倍", 3);
        assertThat(cowHits).isNotEmpty();
        assertThat(cowHits.get(0).docSlug()).isEqualTo("01-copy-on-write");
        assertThat(cowHits.stream().map(KnowledgeVectorGateway.PublicKbHit::content).toList())
                .anyMatch(c -> c.contains("只读") || c.contains("缺页异常") || c.contains("页表"));

        // Query TCP TIME_WAIT
        List<KnowledgeVectorGateway.PublicKbHit> twHits =
                knowledgeVectorGateway.searchPublicKb("短连接压测出现大量 TIME_WAIT 端口耗尽", 3);
        assertThat(twHits).isNotEmpty();
        assertThat(twHits.get(0).docSlug()).isEqualTo("03-tcp-time-wait");
        assertThat(twHits.stream().map(KnowledgeVectorGateway.PublicKbHit::content).toList())
                .anyMatch(c -> c.contains("2MSL") || c.contains("主动关闭"));
    }

    @Test
    void personalPointsAreStrictlyIsolatedAndUpdatedWithoutDuplicates() {
        OffsetDateTime now = OffsetDateTime.now();
        TutorUser userA = insertUser("vec_user_a", now);
        TutorUser userB = insertUser("vec_user_b", now);

        TutorKnowledgePoint p1 = TutorKnowledgePoint.builder()
                .userId(userA.getId())
                .name("TCP TIME_WAIT 与四次挥手")
                .domainsJson("[\"network\"]")
                .status("learned")
                .stickingPoint("为什么主动关闭方要等 2MSL")
                .userWords("为了防止最后一个 ACK 丢了")
                .keyMaterialJson("[]")
                .signalsJson("[\"TIME_WAIT\"]")
                .box(2)
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorKnowledgePointMapper.insert(p1);
        knowledgeVectorGateway.upsertPersonalPoint(p1);

        // User A finds P1
        List<KnowledgeVectorGateway.PersonalPointHit> hitsA =
                knowledgeVectorGateway.searchPersonalPoints(userA.getId(), "TIME_WAIT 为什么等 2MSL", 5);
        assertThat(hitsA).isNotEmpty();
        assertThat(hitsA.get(0).pointId()).isEqualTo(p1.getId());

        // User B must NOT see User A's point
        List<KnowledgeVectorGateway.PersonalPointHit> hitsB =
                knowledgeVectorGateway.searchPersonalPoints(userB.getId(), "TIME_WAIT 为什么等 2MSL", 5);
        assertThat(hitsB).isEmpty();

        // Updating P1 overwrites deterministic ID without creating duplicates
        p1.setStickingPoint("防止迷途报文污染复用四元组的新连接");
        p1.setUserWords("等 2MSL 让旧包消亡且兜底重传 FIN");
        tutorKnowledgePointMapper.updateById(p1);
        knowledgeVectorGateway.upsertPersonalPoint(p1);

        assertThat(knowledgeVectorGateway.countPersonalPoints(userA.getId())).isEqualTo(1);
        List<KnowledgeVectorGateway.PersonalPointHit> updatedHits =
                knowledgeVectorGateway.searchPersonalPoints(userA.getId(), "迷途报文污染新连接", 5);
        assertThat(updatedHits).hasSize(1);
        assertThat(updatedHits.get(0).content()).contains("迷途报文");
    }

    @Test
    void onDemandSyncAndKeywordFallbackWorkForUnsyncedUserPoints() {
        OffsetDateTime now = OffsetDateTime.now();
        TutorUser user = insertUser("vec_sync_user", now);

        TutorKnowledgePoint p = TutorKnowledgePoint.builder()
                .userId(user.getId())
                .name("MySQL 间隙锁与幻读")
                .domainsJson("[\"database\"]")
                .status("parked")
                .stickingPoint("为什么行锁锁不住还没插入的新行")
                .keyMaterialJson("[]")
                .signalsJson("[\"Gap Lock\"]")
                .box(1)
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorKnowledgePointMapper.insert(p);

        // Before first search, vector store has 0 records for this user (non-blocking creation)
        assertThat(knowledgeVectorGateway.countPersonalPoints(user.getId())).isZero();

        // First search triggers on-demand sync
        List<KnowledgeVectorGateway.PersonalPointHit> syncedHits =
                knowledgeVectorGateway.searchPersonalPoints(user.getId(), "间隙锁 幻读 行锁", 5);
        assertThat(syncedHits).isNotEmpty();
        assertThat(syncedHits.get(0).pointId()).isEqualTo(p.getId());
        assertThat(knowledgeVectorGateway.countPersonalPoints(user.getId())).isEqualTo(1);

        // Even when vector backend fails, keyword fallback still finds the point
        inMemoryKnowledgeVectorGateway.setSimulateVectorFailure(true);
        List<KnowledgeVectorGateway.PersonalPointHit> fallbackHits =
                knowledgeVectorGateway.searchPersonalPoints(user.getId(), "间隙锁 幻读", 5);
        assertThat(fallbackHits).isNotEmpty();
        assertThat(fallbackHits.get(0).pointId()).isEqualTo(p.getId());
    }

    private TutorUser insertUser(String username, OffsetDateTime now) {
        TutorUser user = TutorUser.builder()
                .username(username)
                .passwordHash("hash")
                .isGuest(false)
                .createdAt(now)
                .build();
        tutorUserMapper.insert(user);
        return user;
    }
}
