package com.joychen.getittutor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.ai.StructuredOutputValidator;
import com.joychen.getittutor.ai.TutorLlmGateway;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.ProfileBaselineResponse;
import com.joychen.getittutor.dto.session.SessionRequests;
import com.joychen.getittutor.dto.session.SessionResponses;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorReviewLog;
import com.joychen.getittutor.entity.TutorSessionMessage;
import com.joychen.getittutor.entity.TutorStudySession;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorReviewLogMapper;
import com.joychen.getittutor.mapper.TutorSessionMessageMapper;
import com.joychen.getittutor.mapper.TutorStudySessionMapper;
import com.joychen.getittutor.session.SessionContextData;
import com.joychen.getittutor.session.TutoringStateMachine;
import com.joychen.getittutor.vector.KnowledgeVectorGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class TutoringSessionService {

    private static final List<String> UNFINISHED_STATUSES = List.of(
            TutoringStateMachine.POINT_IN_PROGRESS,
            TutoringStateMachine.POINT_PARKED,
            TutoringStateMachine.POINT_BLOCKED
    );

    private final TutorStudySessionMapper sessionMapper;
    private final TutorSessionMessageMapper messageMapper;
    private final TutorKnowledgePointMapper knowledgePointMapper;
    private final TutorReviewLogMapper reviewLogMapper;
    private final ProfileService profileService;
    private final KnowledgeVectorGateway knowledgeVectorGateway;
    private final TutorLlmGateway tutorLlmGateway;
    private final TutoringStateMachine stateMachine;
    private final ObjectMapper objectMapper;

    public SessionResponses.SessionListResponse listSessions(Long userId) {
        List<TutorStudySession> sessions = sessionMapper.selectList(
                new LambdaQueryWrapper<TutorStudySession>()
                        .eq(TutorStudySession::getUserId, userId)
                        .orderByDesc(TutorStudySession::getUpdatedAt)
                        .orderByDesc(TutorStudySession::getId)
                        .last("LIMIT 30")
        );

        Map<Long, String> pointNames = new LinkedHashMap<>();
        List<Long> pointIds = sessions.stream()
                .map(TutorStudySession::getPointId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (!pointIds.isEmpty()) {
            List<TutorKnowledgePoint> boundPoints = knowledgePointMapper.selectBatchIds(pointIds);
            for (TutorKnowledgePoint p : boundPoints) {
                if (p.getUserId().equals(userId)) {
                    pointNames.put(p.getId(), p.getName());
                }
            }
        }

        List<SessionResponses.SessionSummaryDto> sessionDtos = sessions.stream()
                .map(s -> SessionResponses.SessionSummaryDto.builder()
                        .id(s.getId())
                        .pointId(s.getPointId())
                        .pointName(s.getPointId() != null ? pointNames.get(s.getPointId()) : null)
                        .phase(s.getPhase())
                        .status(s.getStatus())
                        .question(s.getQuestion())
                        .createdAt(s.getCreatedAt())
                        .updatedAt(s.getUpdatedAt())
                        .build())
                .toList();

        List<TutorKnowledgePoint> unfinished = knowledgePointMapper.selectList(
                new LambdaQueryWrapper<TutorKnowledgePoint>()
                        .eq(TutorKnowledgePoint::getUserId, userId)
                        .in(TutorKnowledgePoint::getStatus, UNFINISHED_STATUSES)
                        .orderByDesc(TutorKnowledgePoint::getUpdatedAt)
        );

        List<SessionResponses.UnfinishedPointDto> unfinishedDtos = unfinished.stream()
                .map(p -> SessionResponses.UnfinishedPointDto.builder()
                        .id(p.getId())
                        .name(p.getName())
                        .domains(parseStringList(p.getDomainsJson()))
                        .status(p.getStatus())
                        .stickingPoint(p.getStickingPoint())
                        .breakpoint(p.getBreakpoint())
                        .stuckReason(p.getStuckReason())
                        .blockedBy(p.getBlockedBy())
                        .updatedAt(p.getUpdatedAt())
                        .build())
                .toList();

        return SessionResponses.SessionListResponse.builder()
                .sessions(sessionDtos)
                .unfinishedPoints(unfinishedDtos)
                .build();
    }

    @Transactional
    public SessionResponses.SessionDetailResponse createSession(Long userId, SessionRequests.CreateSessionRequest request) {
        String question = request.getQuestion().trim();
        ProfileBaselineResponse baseline = profileService.getBaseline(userId);
        boolean profileInitialized = Boolean.TRUE.equals(baseline.getInitialized());
        LocalDate today = LocalDate.now();
        OffsetDateTime now = OffsetDateTime.now();

        List<KnowledgeVectorGateway.PersonalPointHit> personalHits =
                knowledgeVectorGateway.searchPersonalPoints(userId, question, 5);

        TutorKnowledgePoint flashbackPoint = null;
        List<String> relatedHints = new ArrayList<>();

        for (KnowledgeVectorGateway.PersonalPointHit hit : personalHits) {
            TutorKnowledgePoint candidate = knowledgePointMapper.selectById(hit.pointId());
            if (candidate == null || !candidate.getUserId().equals(userId)) {
                continue;
            }
            if (flashbackPoint == null && stateMachine.isEligibleForFlashback(candidate, hit.score(), today)) {
                flashbackPoint = candidate;
            } else if (hit.score() >= TutoringStateMachine.DEDUP_SIMILARITY_THRESHOLD) {
                relatedHints.add("你之前学过「" + candidate.getName() + "」（状态：" + candidate.getStatus()
                        + "，第 " + (candidate.getBox() == null ? 1 : candidate.getBox()) + " 盒），本次将重点说明它与当前问题的联系。");
            }
        }

        SessionContextData ctx = SessionContextData.builder()
                .profileInitialized(profileInitialized)
                .relatedHints(relatedHints)
                .stepIndex(0)
                .estimatedSteps(3)
                .build();

        String initialPhase;
        if (flashbackPoint != null) {
            initialPhase = TutoringStateMachine.PHASE_FLASHBACK;
            ctx.setFlashbackCandidate(SessionContextData.FlashbackCandidate.builder()
                    .pointId(flashbackPoint.getId())
                    .pointName(flashbackPoint.getName())
                    .status(flashbackPoint.getStatus())
                    .box(flashbackPoint.getBox())
                    .learnedAt(flashbackPoint.getLearnedAt())
                    .stickingPoint(flashbackPoint.getStickingPoint())
                    .keyMaterial(parseStringList(flashbackPoint.getKeyMaterialJson()))
                    .userWords(flashbackPoint.getUserWords())
                    .aiNote(flashbackPoint.getAiNote())
                    .build());
        } else {
            initialPhase = TutoringStateMachine.PHASE_DIAGNOSE;
            TutorLlmGateway.DiagnosisMenuResult menu = tutorLlmGateway.generateDiagnosisMenu(userId, question, relatedHints);
            ctx.setOverview(menu.overview());
            ctx.setSuggestedPointName(menu.suggestedPointName());
            ctx.setSuggestedDomains(new ArrayList<>(menu.suggestedDomains()));
            ctx.setStickingOptions(new ArrayList<>(menu.options()));
        }

        TutorStudySession session = TutorStudySession.builder()
                .userId(userId)
                .pointId(null)
                .phase(initialPhase)
                .question(question)
                .contextJson(toJson(ctx))
                .status(TutoringStateMachine.SESSION_ACTIVE)
                .createdAt(now)
                .updatedAt(now)
                .build();
        sessionMapper.insert(session);

        // Save initial user question message
        messageMapper.insert(TutorSessionMessage.builder()
                .sessionId(session.getId())
                .userId(userId)
                .role("user")
                .content(question)
                .createdAt(now)
                .build());

        return buildDetailResponse(session, ctx);
    }

    public SessionResponses.SessionDetailResponse getSession(Long userId, Long sessionId) {
        TutorStudySession session = requireOwnedSession(userId, sessionId);
        SessionContextData ctx = parseContext(session.getContextJson());
        return buildDetailResponse(session, ctx);
    }

    @Transactional
    public SessionResponses.SessionDetailResponse resumeFromPoint(Long userId, Long pointId) {
        TutorKnowledgePoint point = knowledgePointMapper.selectById(pointId);
        if (point == null || !point.getUserId().equals(userId)) {
            throw BusinessException.notFound("知识点不存在");
        }

        TutorStudySession latest = sessionMapper.selectOne(
                new LambdaQueryWrapper<TutorStudySession>()
                        .eq(TutorStudySession::getUserId, userId)
                        .eq(TutorStudySession::getPointId, pointId)
                        .orderByDesc(TutorStudySession::getUpdatedAt)
                        .orderByDesc(TutorStudySession::getId)
                        .last("LIMIT 1")
        );

        OffsetDateTime now = OffsetDateTime.now();
        if (latest != null && !TutoringStateMachine.SESSION_COMPLETED.equals(latest.getStatus())) {
            SessionContextData ctx = parseContext(latest.getContextJson());
            if (!TutoringStateMachine.SESSION_ACTIVE.equals(latest.getStatus())) {
                latest.setStatus(TutoringStateMachine.SESSION_ACTIVE);
                if (TutoringStateMachine.PHASE_FLASHBACK.equals(latest.getPhase())) {
                    latest.setPhase(TutoringStateMachine.PHASE_EXPLAIN);
                }
                if (point.getBreakpoint() != null && !point.getBreakpoint().isBlank()) {
                    ctx.setBreakpoint(point.getBreakpoint());
                }
                latest.setContextJson(toJson(ctx));
                latest.setUpdatedAt(now);
                sessionMapper.updateById(latest);
            }
            if (!TutoringStateMachine.POINT_MASTERED.equals(point.getStatus())) {
                point.setStatus(TutoringStateMachine.POINT_IN_PROGRESS);
                point.setUpdatedAt(now);
                knowledgePointMapper.updateById(point);
            }
            return buildDetailResponse(latest, ctx);
        }

        // Create a fresh resume session for a parked/blocked/in_progress point without prior session
        ProfileBaselineResponse baseline = profileService.getBaseline(userId);
        String sticking = point.getStickingPoint() != null && !point.getStickingPoint().isBlank()
                ? point.getStickingPoint()
                : point.getName();
        SessionContextData ctx = SessionContextData.builder()
                .profileInitialized(Boolean.TRUE.equals(baseline.getInitialized()))
                .selectedStickingPoint(sticking)
                .suggestedPointName(point.getName())
                .suggestedDomains(new ArrayList<>(parseStringList(point.getDomainsJson())))
                .breakpoint(point.getBreakpoint())
                .stepIndex(0)
                .estimatedSteps(3)
                .build();

        TutorStudySession session = TutorStudySession.builder()
                .userId(userId)
                .pointId(point.getId())
                .phase(TutoringStateMachine.PHASE_EXPLAIN)
                .question("继续学习：" + point.getName())
                .contextJson(toJson(ctx))
                .status(TutoringStateMachine.SESSION_ACTIVE)
                .createdAt(now)
                .updatedAt(now)
                .build();
        sessionMapper.insert(session);

        StringBuilder resumeNote = new StringBuilder("欢迎回到「").append(point.getName()).append("」。");
        if (point.getBreakpoint() != null && !point.getBreakpoint().isBlank()) {
            resumeNote.append("\n上次断点：").append(point.getBreakpoint());
        }
        if (point.getBlockedBy() != null && !point.getBlockedBy().isBlank()) {
            resumeNote.append("\n上次卡住前置：").append(point.getBlockedBy());
            if (point.getStuckReason() != null && !point.getStuckReason().isBlank()) {
                resumeNote.append("（").append(point.getStuckReason()).append("）");
            }
        }
        resumeNote.append("\n点击「继续」从断点往下推进，或输入你的新疑问。");

        messageMapper.insert(TutorSessionMessage.builder()
                .sessionId(session.getId())
                .userId(userId)
                .role("assistant")
                .content(resumeNote.toString())
                .createdAt(now)
                .build());

        if (!TutoringStateMachine.POINT_MASTERED.equals(point.getStatus())) {
            point.setStatus(TutoringStateMachine.POINT_IN_PROGRESS);
            point.setUpdatedAt(now);
            knowledgePointMapper.updateById(point);
        }

        return buildDetailResponse(session, ctx);
    }

    @Transactional
    public SessionResponses.SessionDetailResponse submitFlashbackDecision(
            Long userId, Long sessionId, SessionRequests.FlashbackDecisionRequest request) {
        TutorStudySession session = requireOwnedSession(userId, sessionId);
        SessionContextData ctx = parseContext(session.getContextJson());

        stateMachine.applyFlashbackDecision(session, ctx, request.getDecision());

        if (TutoringStateMachine.PHASE_DIAGNOSE.equals(session.getPhase())) {
            TutorLlmGateway.DiagnosisMenuResult menu = tutorLlmGateway.generateDiagnosisMenu(
                    userId, session.getQuestion(), ctx.getRelatedHints());
            ctx.setOverview(menu.overview());
            ctx.setSuggestedPointName(menu.suggestedPointName());
            ctx.setSuggestedDomains(new ArrayList<>(menu.suggestedDomains()));
            ctx.setStickingOptions(new ArrayList<>(menu.options()));
        }

        session.setContextJson(toJson(ctx));
        session.setUpdatedAt(OffsetDateTime.now());
        sessionMapper.updateById(session);
        return buildDetailResponse(session, ctx);
    }

    @Transactional
    public SessionResponses.CheckpointConfirmResponse confirmCheckpoint(
            Long userId, Long sessionId, SessionRequests.CheckpointConfirmRequest request) {
        TutorStudySession session = requireOwnedSession(userId, sessionId);
        SessionContextData ctx = parseContext(session.getContextJson());

        if (!TutoringStateMachine.SESSION_ACTIVE.equals(session.getStatus())
                || !TutoringStateMachine.PHASE_DIAGNOSE.equals(session.getPhase())) {
            throw BusinessException.badRequest("当前阶段不允许确认卡点，要求处于 active + diagnose 阶段");
        }

        String stickingPoint = buildSelectedStickingPoint(request);
        if (stickingPoint.isBlank()) {
            throw BusinessException.badRequest("请至少勾选一个卡点或填写自定义卡点");
        }

        String pointName = (request.getPointName() != null && !request.getPointName().isBlank())
                ? request.getPointName().trim()
                : (ctx.getSuggestedPointName() != null && !ctx.getSuggestedPointName().isBlank()
                        ? ctx.getSuggestedPointName()
                        : session.getQuestion());

        List<String> domains = normalizeDomains(request.getDomains(), ctx.getSuggestedDomains());

        // Deduplication check if no explicit pointId bound yet and not forceNew
        Long resolvedPointId = request.getPointId() != null ? request.getPointId() : session.getPointId();
        boolean forceNew = Boolean.TRUE.equals(request.getForceNew());

        if (resolvedPointId == null && !forceNew) {
            List<SessionResponses.DuplicateCandidateDto> candidates = findDuplicateCandidates(userId, pointName + " " + stickingPoint);
            if (!candidates.isEmpty()) {
                return SessionResponses.CheckpointConfirmResponse.builder()
                        .needsConfirmation(true)
                        .duplicateCandidates(candidates)
                        .session(buildDetailResponse(session, ctx))
                        .build();
            }
        }

        OffsetDateTime now = OffsetDateTime.now();
        TutorKnowledgePoint point;
        if (resolvedPointId != null) {
            point = knowledgePointMapper.selectById(resolvedPointId);
            if (point == null || !point.getUserId().equals(userId)) {
                throw BusinessException.notFound("指定的知识点不存在");
            }
        } else {
            point = TutorKnowledgePoint.builder()
                    .userId(userId)
                    .name(pointName)
                    .domainsJson(toJson(domains))
                    .status(TutoringStateMachine.POINT_IN_PROGRESS)
                    .stickingPoint(stickingPoint)
                    .keyMaterialJson("[]")
                    .signalsJson("[]")
                    .box(1)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            knowledgePointMapper.insert(point);
        }

        stateMachine.applyCheckpointConfirmed(session, ctx, point, stickingPoint);
        point.setUpdatedAt(now);
        knowledgePointMapper.updateById(point);
        knowledgeVectorGateway.upsertPersonalPoint(point);

        session.setContextJson(toJson(ctx));
        session.setUpdatedAt(now);
        sessionMapper.updateById(session);

        return SessionResponses.CheckpointConfirmResponse.builder()
                .needsConfirmation(false)
                .duplicateCandidates(List.of())
                .session(buildDetailResponse(session, ctx))
                .build();
    }

    public SseEmitter streamExplain(Long userId, Long sessionId, SessionRequests.ExplainStreamRequestDto request) {
        TutorStudySession session = requireOwnedSession(userId, sessionId);
        // Validate phase synchronously before returning SseEmitter so invalid phase returns HTTP 400
        stateMachine.requireExplainAllowed(session);

        SessionContextData ctx = parseContext(session.getContextJson());
        TutorKnowledgePoint point = session.getPointId() != null ? knowledgePointMapper.selectById(session.getPointId()) : null;
        String userText = resolveExplainUserInput(request);

        List<TutorSessionMessage> existingMessages = loadMessages(sessionId);
        List<TutorLlmGateway.ChatTurn> history = existingMessages.stream()
                .map(m -> new TutorLlmGateway.ChatTurn(m.getRole(), m.getContent()))
                .toList();

        int nextStep = ctx.getStepIndex() + 1;
        String pointName = point != null ? point.getName() : (ctx.getSuggestedPointName() != null ? ctx.getSuggestedPointName() : session.getQuestion());
        List<String> domains = point != null ? parseStringList(point.getDomainsJson()) : ctx.getSuggestedDomains();
        String stickingPoint = ctx.getSelectedStickingPoint() != null ? ctx.getSelectedStickingPoint() : session.getQuestion();

        TutorLlmGateway.ExplainStreamRequest llmRequest = new TutorLlmGateway.ExplainStreamRequest(
                userId,
                session.getQuestion(),
                pointName,
                domains,
                stickingPoint,
                nextStep,
                history,
                userText,
                ctx.getRelatedHints(),
                ctx.getBreakpoint()
        );

        SseEmitter emitter = new SseEmitter(300_000L);
        StringBuilder assistantBuffer = new StringBuilder();

        try {
            emitter.send(SseEmitter.event()
                    .name("meta")
                    .data(Map.of("stepIndex", nextStep, "phase", TutoringStateMachine.PHASE_EXPLAIN), MediaType.APPLICATION_JSON));
        } catch (IOException ex) {
            emitter.completeWithError(ex);
            return emitter;
        }

        tutorLlmGateway.streamExplainStep(llmRequest).subscribe(
                chunk -> {
                    if (chunk != null && !chunk.isEmpty()) {
                        assistantBuffer.append(chunk);
                        try {
                            emitter.send(SseEmitter.event()
                                    .name("delta")
                                    .data(Map.of("text", chunk), MediaType.APPLICATION_JSON));
                        } catch (IOException ex) {
                            log.debug("SSE client disconnected during streaming: {}", ex.getMessage());
                        }
                    }
                },
                error -> {
                    log.warn("SSE explain stream error for sessionId={}: {}", sessionId, error.getMessage());
                    try {
                        emitter.send(SseEmitter.event()
                                .name("error")
                                .data(Map.of("message", error.getMessage() != null ? error.getMessage() : "讲解流中断，请重试"),
                                        MediaType.APPLICATION_JSON));
                    } catch (IOException ignored) {
                    }
                    emitter.complete();
                },
                () -> {
                    try {
                        OffsetDateTime now = OffsetDateTime.now();
                        messageMapper.insert(TutorSessionMessage.builder()
                                .sessionId(sessionId)
                                .userId(userId)
                                .role("user")
                                .content(userText)
                                .createdAt(now)
                                .build());

                        TutorSessionMessage assistantMsg = TutorSessionMessage.builder()
                                .sessionId(sessionId)
                                .userId(userId)
                                .role("assistant")
                                .content(assistantBuffer.toString())
                                .createdAt(now.plusNanos(1_000_000))
                                .build();
                        messageMapper.insert(assistantMsg);

                        ctx.setStepIndex(nextStep);
                        session.setContextJson(toJson(ctx));
                        session.setUpdatedAt(now);
                        sessionMapper.updateById(session);

                        emitter.send(SseEmitter.event()
                                .name("done")
                                .data(Map.of(
                                        "stepIndex", nextStep,
                                        "messageId", assistantMsg.getId()
                                ), MediaType.APPLICATION_JSON));
                    } catch (Exception ex) {
                        log.error("Failed to persist streamed explain messages for sessionId={}: {}", sessionId, ex.getMessage(), ex);
                        try {
                            emitter.send(SseEmitter.event()
                                    .name("error")
                                    .data(Map.of("message", "消息持久化失败，请重试"), MediaType.APPLICATION_JSON));
                        } catch (IOException ignored) {
                        }
                    } finally {
                        emitter.complete();
                    }
                }
        );

        return emitter;
    }

    @Transactional
    public SessionResponses.SessionDetailResponse startQuiz(Long userId, Long sessionId) {
        TutorStudySession session = requireOwnedSession(userId, sessionId);
        SessionContextData ctx = parseContext(session.getContextJson());
        stateMachine.requireExplainAllowed(session);

        TutorKnowledgePoint point = session.getPointId() != null ? knowledgePointMapper.selectById(session.getPointId()) : null;
        String pointName = point != null ? point.getName() : (ctx.getSuggestedPointName() != null ? ctx.getSuggestedPointName() : session.getQuestion());
        List<String> domains = point != null ? parseStringList(point.getDomainsJson()) : ctx.getSuggestedDomains();
        String sticking = ctx.getSelectedStickingPoint() != null ? ctx.getSelectedStickingPoint() : session.getQuestion();

        List<TutorLlmGateway.ChatTurn> history = loadMessages(sessionId).stream()
                .map(m -> new TutorLlmGateway.ChatTurn(m.getRole(), m.getContent()))
                .toList();

        TutorLlmGateway.QuizQuestionResult quiz = tutorLlmGateway.generateQuizQuestion(
                userId, session.getQuestion(), pointName, domains, sticking, history);

        stateMachine.applyQuizStart(session, ctx, quiz.scenarioPrompt(), quiz.rubricPoints());

        OffsetDateTime now = OffsetDateTime.now();
        session.setContextJson(toJson(ctx));
        session.setUpdatedAt(now);
        sessionMapper.updateById(session);

        messageMapper.insert(TutorSessionMessage.builder()
                .sessionId(sessionId)
                .userId(userId)
                .role("assistant")
                .content("【迁移小测验】\n" + quiz.scenarioPrompt())
                .createdAt(now)
                .build());

        return buildDetailResponse(session, ctx);
    }

    @Transactional
    public SessionResponses.QuizSubmitResponse submitQuiz(
            Long userId, Long sessionId, SessionRequests.QuizSubmitRequest request) {
        TutorStudySession session = requireOwnedSession(userId, sessionId);
        SessionContextData ctx = parseContext(session.getContextJson());

        if (!TutoringStateMachine.SESSION_ACTIVE.equals(session.getStatus())
                || !TutoringStateMachine.PHASE_QUIZ.equals(session.getPhase())) {
            throw BusinessException.badRequest("当前阶段不允许提交小测验，要求处于 active + quiz 阶段");
        }
        if (session.getPointId() == null) {
            throw BusinessException.badRequest("当前会话未绑定知识点");
        }
        TutorKnowledgePoint point = knowledgePointMapper.selectById(session.getPointId());
        if (point == null || !point.getUserId().equals(userId)) {
            throw BusinessException.notFound("绑定的知识点不存在");
        }

        String mode = (request.getMode() == null || request.getMode().isBlank()) ? "transfer" : request.getMode().trim();
        boolean hintRequested = Boolean.TRUE.equals(request.getHintRequested());
        String rawAnswer = request.getAnswer();

        TutorLlmGateway.QuizGradeResult grade = tutorLlmGateway.gradeQuizAnswer(
                userId,
                point.getName(),
                ctx.getQuizPrompt(),
                ctx.getQuizRubric(),
                rawAnswer,
                mode
        );

        TutoringStateMachine.QuizOutcome outcome = stateMachine.applyQuizResult(
                session, ctx, point, rawAnswer, mode, hintRequested, grade, LocalDate.now()
        );

        OffsetDateTime now = OffsetDateTime.now();
        if (outcome.passed()) {
            if (!grade.signals().isEmpty()) {
                point.setSignalsJson(toJson(grade.signals()));
            }
            if (!grade.keyMaterial().isEmpty()) {
                point.setKeyMaterialJson(toJson(grade.keyMaterial()));
            }
            point.setUpdatedAt(now);
            knowledgePointMapper.updateById(point);
            knowledgeVectorGateway.upsertPersonalPoint(point);

            if (outcome.shouldCreateReviewLog()) {
                reviewLogMapper.insert(TutorReviewLog.builder()
                        .userId(userId)
                        .pointId(point.getId())
                        .result("solid")
                        .via("session")
                        .note("隔天及以后独立通过迁移小测验")
                        .reviewedAt(now)
                        .build());
            }
        }

        session.setContextJson(toJson(ctx));
        session.setUpdatedAt(now);
        sessionMapper.updateById(session);

        messageMapper.insert(TutorSessionMessage.builder()
                .sessionId(sessionId)
                .userId(userId)
                .role("user")
                .content(rawAnswer)
                .createdAt(now)
                .build());
        messageMapper.insert(TutorSessionMessage.builder()
                .sessionId(sessionId)
                .userId(userId)
                .role("assistant")
                .content("【判分反馈】" + grade.feedback()
                        + (grade.aiNote() != null && !grade.aiNote().isBlank() ? "\n补充纠偏：" + grade.aiNote() : ""))
                .createdAt(now.plusNanos(1_000_000))
                .build());

        return SessionResponses.QuizSubmitResponse.builder()
                .passed(outcome.passed())
                .matchedPoints(grade.matchedPoints())
                .missingPoints(grade.missingPoints())
                .feedback(grade.feedback())
                .aiNote(grade.aiNote())
                .pointStatus(outcome.pointStatus())
                .evidence(outcome.evidence())
                .upgradedToMastered(TutoringStateMachine.POINT_MASTERED.equals(outcome.pointStatus()) && outcome.shouldCreateReviewLog())
                .session(buildDetailResponse(session, ctx))
                .build();
    }

    @Transactional
    public SessionResponses.SessionDetailResponse parkSession(
            Long userId, Long sessionId, SessionRequests.ParkSessionRequest request) {
        TutorStudySession session = requireOwnedSession(userId, sessionId);
        SessionContextData ctx = parseContext(session.getContextJson());
        TutorKnowledgePoint point = session.getPointId() != null ? knowledgePointMapper.selectById(session.getPointId()) : null;

        String breakpoint = request != null ? request.getBreakpoint() : null;
        stateMachine.applyPark(session, ctx, point, breakpoint);

        OffsetDateTime now = OffsetDateTime.now();
        if (point != null) {
            point.setUpdatedAt(now);
            knowledgePointMapper.updateById(point);
            knowledgeVectorGateway.upsertPersonalPoint(point);
        }
        session.setContextJson(toJson(ctx));
        session.setUpdatedAt(now);
        sessionMapper.updateById(session);
        return buildDetailResponse(session, ctx);
    }

    @Transactional
    public SessionResponses.SessionDetailResponse blockSession(
            Long userId, Long sessionId, SessionRequests.BlockSessionRequest request) {
        TutorStudySession session = requireOwnedSession(userId, sessionId);
        SessionContextData ctx = parseContext(session.getContextJson());
        TutorKnowledgePoint point = session.getPointId() != null ? knowledgePointMapper.selectById(session.getPointId()) : null;

        stateMachine.applyBlock(session, ctx, point, request.getStuckReason(), request.getBlockedBy());

        OffsetDateTime now = OffsetDateTime.now();
        if (point != null) {
            point.setUpdatedAt(now);
            knowledgePointMapper.updateById(point);
            knowledgeVectorGateway.upsertPersonalPoint(point);
        }
        session.setContextJson(toJson(ctx));
        session.setUpdatedAt(now);
        sessionMapper.updateById(session);
        return buildDetailResponse(session, ctx);
    }

    private TutorStudySession requireOwnedSession(Long userId, Long sessionId) {
        TutorStudySession session = sessionMapper.selectById(sessionId);
        if (session == null || !session.getUserId().equals(userId)) {
            throw BusinessException.notFound("会话不存在");
        }
        return session;
    }

    private List<SessionResponses.DuplicateCandidateDto> findDuplicateCandidates(Long userId, String query) {
        List<KnowledgeVectorGateway.PersonalPointHit> hits = knowledgeVectorGateway.searchPersonalPoints(userId, query, 3);
        List<SessionResponses.DuplicateCandidateDto> candidates = new ArrayList<>();
        for (KnowledgeVectorGateway.PersonalPointHit hit : hits) {
            if (hit.score() < TutoringStateMachine.DEDUP_SIMILARITY_THRESHOLD) {
                continue;
            }
            TutorKnowledgePoint p = knowledgePointMapper.selectById(hit.pointId());
            if (p != null && p.getUserId().equals(userId)) {
                candidates.add(SessionResponses.DuplicateCandidateDto.builder()
                        .pointId(p.getId())
                        .name(p.getName())
                        .status(p.getStatus())
                        .stickingPoint(p.getStickingPoint())
                        .similarity(hit.score())
                        .build());
            }
        }
        return candidates;
    }

    private String buildSelectedStickingPoint(SessionRequests.CheckpointConfirmRequest request) {
        List<String> parts = new ArrayList<>();
        if (request.getSelectedOptions() != null) {
            for (String opt : request.getSelectedOptions()) {
                if (opt != null && !opt.isBlank() && !StructuredOutputValidator.CUSTOM_STICKING_OPTION.equals(opt.trim())) {
                    parts.add(opt.trim());
                }
            }
        }
        if (request.getCustomStickingPoint() != null && !request.getCustomStickingPoint().isBlank()) {
            parts.add(request.getCustomStickingPoint().trim());
        }
        return String.join("；", parts);
    }

    private List<String> normalizeDomains(List<String> requested, List<String> fallback) {
        List<String> source = (requested != null && !requested.isEmpty()) ? requested : fallback;
        List<String> valid = new ArrayList<>();
        if (source != null) {
            for (String d : source) {
                if (d != null && DefaultVocabCatalog.DOMAIN_KEY_SET.contains(d.trim()) && !valid.contains(d.trim())) {
                    valid.add(d.trim());
                }
            }
        }
        if (valid.isEmpty()) {
            valid.add("systems");
        }
        return valid;
    }

    private String resolveExplainUserInput(SessionRequests.ExplainStreamRequestDto request) {
        if (request != null && request.getUserInput() != null && !request.getUserInput().isBlank()) {
            return request.getUserInput().trim();
        }
        String action = request != null && request.getAction() != null ? request.getAction().trim().toLowerCase() : "continue";
        return switch (action) {
            case "confused" -> "这一步我没太听懂，请用更生活化的例子慢一点再讲一遍。";
            case "rephrase" -> "请换一个角度或用示意图的方式重新讲这一步。";
            default -> "我跟上了，请继续讲下一步。";
        };
    }

    private List<TutorSessionMessage> loadMessages(Long sessionId) {
        return messageMapper.selectList(
                new LambdaQueryWrapper<TutorSessionMessage>()
                        .eq(TutorSessionMessage::getSessionId, sessionId)
                        .orderByAsc(TutorSessionMessage::getId)
        );
    }

    private SessionResponses.SessionDetailResponse buildDetailResponse(TutorStudySession session, SessionContextData ctx) {
        TutorKnowledgePoint point = session.getPointId() != null ? knowledgePointMapper.selectById(session.getPointId()) : null;
        SessionResponses.KnowledgePointSummaryDto pointDto = null;
        if (point != null && point.getUserId().equals(session.getUserId())) {
            pointDto = SessionResponses.KnowledgePointSummaryDto.builder()
                    .id(point.getId())
                    .name(point.getName())
                    .domains(parseStringList(point.getDomainsJson()))
                    .status(point.getStatus())
                    .evidence(point.getEvidence())
                    .stickingPoint(point.getStickingPoint())
                    .userWords(point.getUserWords())
                    .aiNote(point.getAiNote())
                    .keyMaterial(parseStringList(point.getKeyMaterialJson()))
                    .signals(parseStringList(point.getSignalsJson()))
                    .breakpoint(point.getBreakpoint())
                    .stuckReason(point.getStuckReason())
                    .blockedBy(point.getBlockedBy())
                    .box(point.getBox())
                    .learnedAt(point.getLearnedAt())
                    .nextReviewDate(point.getNextReviewDate())
                    .build();
        }

        List<SessionResponses.SessionMessageDto> messageDtos = loadMessages(session.getId()).stream()
                .map(m -> SessionResponses.SessionMessageDto.builder()
                        .id(m.getId())
                        .role(m.getRole())
                        .content(m.getContent())
                        .createdAt(m.getCreatedAt())
                        .build())
                .toList();

        return SessionResponses.SessionDetailResponse.builder()
                .id(session.getId())
                .phase(session.getPhase())
                .status(session.getStatus())
                .question(session.getQuestion())
                .profileInitialized(ctx.isProfileInitialized())
                .point(pointDto)
                .flashbackCandidate(ctx.getFlashbackCandidate())
                .relatedHints(ctx.getRelatedHints())
                .overview(ctx.getOverview())
                .suggestedPointName(ctx.getSuggestedPointName())
                .suggestedDomains(ctx.getSuggestedDomains())
                .stickingOptions(ctx.getStickingOptions())
                .selectedStickingPoint(ctx.getSelectedStickingPoint())
                .stepIndex(ctx.getStepIndex())
                .estimatedSteps(ctx.getEstimatedSteps())
                .quizPrompt(ctx.getQuizPrompt())
                .hintUsed(ctx.isHintUsed())
                .breakpoint(ctx.getBreakpoint())
                .lastFeedback(ctx.getLastFeedback())
                .lastMatchedPoints(ctx.getLastMatchedPoints())
                .lastMissingPoints(ctx.getLastMissingPoints())
                .lastQuizPassed(ctx.getLastQuizPassed())
                .messages(messageDtos)
                .createdAt(session.getCreatedAt())
                .updatedAt(session.getUpdatedAt())
                .build();
    }

    private SessionContextData parseContext(String json) {
        if (json == null || json.isBlank()) {
            return new SessionContextData();
        }
        try {
            return objectMapper.readValue(json, SessionContextData.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize session context_json", e);
        }
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize JSON", e);
        }
    }
}
