package com.joychen.getittutor.service;

import com.joychen.getittutor.ai.StubTutorLlmGateway;
import com.joychen.getittutor.dto.session.SessionRequests;
import com.joychen.getittutor.dto.session.SessionResponses;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.session.TutoringStateMachine;
import com.joychen.getittutor.vector.InMemoryKnowledgeVectorGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class TutoringSessionServiceTest {

    @Autowired
    private TutoringSessionService tutoringSessionService;

    @Autowired
    private TutorUserMapper tutorUserMapper;

    @Autowired
    private TutorKnowledgePointMapper knowledgePointMapper;

    @Autowired
    private InMemoryKnowledgeVectorGateway vectorGateway;

    @Autowired
    private StubTutorLlmGateway stubLlmGateway;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM tutor_users");
        vectorGateway.clearAll();
        stubLlmGateway.reset();
    }

    @Test
    void deduplicationRequiresSecondConfirmationBeforeEnteringExplain() {
        TutorUser user = insertUser("dedup_user");
        OffsetDateTime now = OffsetDateTime.now();

        // Existing point with box=4 (so it won't trigger flashback, goes to diagnose, then triggers dedup)
        TutorKnowledgePoint existing = TutorKnowledgePoint.builder()
                .userId(user.getId())
                .name("写时复制 (Copy-on-Write)")
                .domainsJson("[\"systems\"]")
                .status("mastered")
                .stickingPoint("页表只读标记触发缺页异常")
                .keyMaterialJson("[]")
                .signalsJson("[]")
                .box(4)
                .learnedAt(LocalDate.now().minusDays(10))
                .createdAt(now)
                .updatedAt(now)
                .build();
        knowledgePointMapper.insert(existing);
        vectorGateway.upsertPersonalPoint(existing);

        SessionResponses.SessionDetailResponse created = tutoringSessionService.createSession(
                user.getId(),
                new SessionRequests.CreateSessionRequest("Redis BGSAVE 写时复制为什么不立刻翻倍内存？")
        );
        assertThat(created.getPhase()).isEqualTo(TutoringStateMachine.PHASE_DIAGNOSE);
        assertThat(created.getRelatedHints()).isNotEmpty();

        // First checkpoint submit without pointId or forceNew => needsConfirmation = true
        SessionResponses.CheckpointConfirmResponse first = tutoringSessionService.confirmCheckpoint(
                user.getId(),
                created.getId(),
                SessionRequests.CheckpointConfirmRequest.builder()
                        .selectedOptions(List.of("页表只读标记触发缺页异常"))
                        .pointName("写时复制 (Copy-on-Write)")
                        .domains(List.of("systems"))
                        .build()
        );
        assertThat(first.isNeedsConfirmation()).isTrue();
        assertThat(first.getDuplicateCandidates()).isNotEmpty();
        assertThat(first.getSession().getPhase()).isEqualTo(TutoringStateMachine.PHASE_DIAGNOSE);

        // Second submit confirming binding to existing pointId => advances to explain, keeps mastered status
        SessionResponses.CheckpointConfirmResponse second = tutoringSessionService.confirmCheckpoint(
                user.getId(),
                created.getId(),
                SessionRequests.CheckpointConfirmRequest.builder()
                        .selectedOptions(List.of("页表只读标记触发缺页异常"))
                        .pointId(existing.getId())
                        .build()
        );
        assertThat(second.isNeedsConfirmation()).isFalse();
        assertThat(second.getSession().getPhase()).isEqualTo(TutoringStateMachine.PHASE_EXPLAIN);
        assertThat(second.getSession().getPoint().getId()).isEqualTo(existing.getId());
        assertThat(second.getSession().getPoint().getStatus()).isEqualTo(TutoringStateMachine.POINT_MASTERED);
    }

    @Test
    void streamExplainPersistsMessagesAndParkResumeRestoresBreakpointAndHistory() {
        TutorUser user = insertUser("resume_user");

        SessionResponses.SessionDetailResponse created = tutoringSessionService.createSession(
                user.getId(),
                new SessionRequests.CreateSessionRequest("MySQL 间隙锁为什么能防止幻读？")
        );
        SessionResponses.CheckpointConfirmResponse cp = tutoringSessionService.confirmCheckpoint(
                user.getId(),
                created.getId(),
                SessionRequests.CheckpointConfirmRequest.builder()
                        .selectedOptions(List.of("行锁锁不住还没插入的新行"))
                        .pointName("MySQL 间隙锁与幻读")
                        .domains(List.of("database"))
                        .forceNew(true)
                        .build()
        );
        Long pointId = cp.getSession().getPoint().getId();

        // Stream one explain step (Flux.just is synchronous, so messages persist immediately)
        stubLlmGateway.setNextExplainChunks(List.of("第一步：", "先区分快照读与当前读。"));
        tutoringSessionService.streamExplain(
                user.getId(),
                created.getId(),
                SessionRequests.ExplainStreamRequestDto.builder().action("continue").build()
        );

        // Refresh / reload session
        SessionResponses.SessionDetailResponse reloaded = tutoringSessionService.getSession(user.getId(), created.getId());
        assertThat(reloaded.getStepIndex()).isEqualTo(1);
        assertThat(reloaded.getMessages()).hasSize(3); // initial question + user continue + assistant step 1
        assertThat(reloaded.getMessages().get(2).getContent()).isEqualTo("第一步：先区分快照读与当前读。");

        // Park with breakpoint
        SessionResponses.SessionDetailResponse parked = tutoringSessionService.parkSession(
                user.getId(),
                created.getId(),
                new SessionRequests.ParkSessionRequest("讲完快照读与当前读，下一步讲间隙锁区间")
        );
        assertThat(parked.getStatus()).isEqualTo(TutoringStateMachine.SESSION_PARKED);
        assertThat(parked.getPoint().getStatus()).isEqualTo(TutoringStateMachine.POINT_PARKED);
        assertThat(parked.getPoint().getBreakpoint()).isEqualTo("讲完快照读与当前读，下一步讲间隙锁区间");

        // Unfinished list shows the parked point
        SessionResponses.SessionListResponse list = tutoringSessionService.listSessions(user.getId());
        assertThat(list.getUnfinishedPoints()).hasSize(1);
        assertThat(list.getUnfinishedPoints().get(0).getBreakpoint()).isEqualTo("讲完快照读与当前读，下一步讲间隙锁区间");

        // Resume from parked point restores active session with breakpoint & history
        SessionResponses.SessionDetailResponse resumed = tutoringSessionService.resumeFromPoint(user.getId(), pointId);
        assertThat(resumed.getId()).isEqualTo(created.getId());
        assertThat(resumed.getStatus()).isEqualTo(TutoringStateMachine.SESSION_ACTIVE);
        assertThat(resumed.getBreakpoint()).isEqualTo("讲完快照读与当前读，下一步讲间隙锁区间");
        assertThat(resumed.getMessages()).hasSize(3);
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
