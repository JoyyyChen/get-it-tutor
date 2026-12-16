package com.joychen.getittutor.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewLog;
import com.joychen.getittutor.entity.TutorSessionMessage;
import com.joychen.getittutor.entity.TutorStudySession;
import com.joychen.getittutor.entity.TutorUser;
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
class SessionPersistenceTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorKnowledgePointMapper tutorKnowledgePointMapper;

    @Autowired
    private TutorStudySessionMapper tutorStudySessionMapper;

    @Autowired
    private TutorSessionMessageMapper tutorSessionMessageMapper;

    @Autowired
    private TutorReviewLogMapper tutorReviewLogMapper;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
    }

    @Test
    void crudSessionMessagesReviewLogsAndJsonbContext() {
        OffsetDateTime now = OffsetDateTime.now();

        TutorUser user = TutorUser.builder()
                .username("persist_user")
                .passwordHash("hash")
                .isGuest(false)
                .createdAt(now)
                .build();
        tutorUserMapper.insert(user);

        TutorKnowledgePoint point = TutorKnowledgePoint.builder()
                .userId(user.getId())
                .name("写时复制 (Copy-on-Write)")
                .domainsJson("[\"systems\"]")
                .status("in_progress")
                .keyMaterialJson("[]")
                .signalsJson("[]")
                .box(1)
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorKnowledgePointMapper.insert(point);

        String contextJson = "{\"stepIndex\":2,\"selectedStickingPoint\":\"页表只读标记触发缺页异常\",\"profileInitialized\":true}";
        TutorStudySession session = TutorStudySession.builder()
                .userId(user.getId())
                .pointId(point.getId())
                .phase("explain")
                .question("Redis BGSAVE 为什么不会瞬间内存翻倍？")
                .contextJson(contextJson)
                .status("active")
                .createdAt(now)
                .updatedAt(now)
                .build();
        tutorStudySessionMapper.insert(session);
        assertThat(session.getId()).isNotNull();

        TutorStudySession loaded = tutorStudySessionMapper.selectById(session.getId());
        assertThat(loaded).isNotNull();
        assertThat(loaded.getPhase()).isEqualTo("explain");
        assertThat(loaded.getContextJson()).contains("页表只读标记触发缺页异常");

        loaded.setPhase("quiz");
        loaded.setContextJson("{\"stepIndex\":3,\"hintUsed\":false}");
        loaded.setUpdatedAt(now.plusSeconds(10));
        tutorStudySessionMapper.updateById(loaded);

        TutorStudySession updated = tutorStudySessionMapper.selectById(session.getId());
        assertThat(updated.getPhase()).isEqualTo("quiz");
        assertThat(updated.getContextJson()).contains("\"stepIndex\":3");

        TutorSessionMessage m1 = TutorSessionMessage.builder()
                .sessionId(session.getId())
                .userId(user.getId())
                .role("user")
                .content("为什么 fork 之后内存没翻倍？")
                .createdAt(now)
                .build();
        TutorSessionMessage m2 = TutorSessionMessage.builder()
                .sessionId(session.getId())
                .userId(user.getId())
                .role("assistant")
                .content("因为父子进程先共享同一批物理页，并把页表项标记为只读。")
                .createdAt(now.plusSeconds(1))
                .build();
        tutorSessionMessageMapper.insert(m1);
        tutorSessionMessageMapper.insert(m2);

        List<TutorSessionMessage> messages = tutorSessionMessageMapper.selectList(
                new LambdaQueryWrapper<TutorSessionMessage>()
                        .eq(TutorSessionMessage::getSessionId, session.getId())
                        .orderByAsc(TutorSessionMessage::getId)
        );
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).getRole()).isEqualTo("user");
        assertThat(messages.get(1).getRole()).isEqualTo("assistant");

        TutorReviewLog log = TutorReviewLog.builder()
                .userId(user.getId())
                .pointId(point.getId())
                .result("solid")
                .via("session")
                .note("隔天独立答对迁移题")
                .reviewedAt(now.plusSeconds(2))
                .build();
        tutorReviewLogMapper.insert(log);
        assertThat(log.getId()).isNotNull();

        List<TutorReviewLog> logs = tutorReviewLogMapper.selectList(
                new LambdaQueryWrapper<TutorReviewLog>()
                        .eq(TutorReviewLog::getUserId, user.getId())
        );
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getVia()).isEqualTo("session");
        assertThat(logs.get(0).getResult()).isEqualTo("solid");
    }
}
