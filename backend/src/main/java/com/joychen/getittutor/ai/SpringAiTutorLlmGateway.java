package com.joychen.getittutor.ai;

import com.joychen.getittutor.common.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(name = "app.ai.llm-enabled", havingValue = "true")
public class SpringAiTutorLlmGateway implements TutorLlmGateway {

    private final ChatClient chatClient;

    public SpringAiTutorLlmGateway(ChatClient.Builder chatClientBuilder,
                                   TutorContextAdvisor tutorContextAdvisor) {
        this.chatClient = chatClientBuilder
                .defaultAdvisors(tutorContextAdvisor)
                .build();
    }

    @Override
    public DiagnosisMenuResult generateDiagnosisMenu(Long userId, String question, List<String> relatedHints) {
        String userPrompt = """
                学习者刚刚提出了一个 CS 问题：%s
                
                请你进入【第 2 阶段：选择卡点】，不要立刻展开长篇讲解，而是输出结构化 JSON：
                1. overview：用 1~2 句大白话先给出整体全貌；
                2. suggestedPointName：给出一个规范、简洁的知识点名称；
                3. suggestedDomains：从 [code, dsa, systems, network, database, tooling] 中选择 1~2 个最相关领域代号；
                4. options：列出 3~4 个具体的、学习者最可能卡住的细分卡点选项（每项简短明确）。
                """.formatted(question);
        try {
            DiagnosisMenuResult raw = chatClient.prompt()
                    .user(userPrompt)
                    .advisors(a -> a
                            .param(TutorContextAdvisor.CTX_USER_ID, userId)
                            .param(TutorContextAdvisor.CTX_QUERY, question)
                            .param(TutorContextAdvisor.CTX_RELATED_HINTS, relatedHints == null ? List.of() : relatedHints))
                    .call()
                    .entity(DiagnosisMenuResult.class);
            return StructuredOutputValidator.validateDiagnosisMenu(raw);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Failed to generate diagnosis menu via DeepSeek: {}", ex.getMessage(), ex);
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型卡点诊断调用失败，请稍后重试");
        }
    }

    @Override
    public Flux<String> streamExplainStep(ExplainStreamRequest request) {
        List<Message> messages = new ArrayList<>();
        if (request.history() != null) {
            for (ChatTurn turn : request.history()) {
                if ("assistant".equals(turn.role())) {
                    messages.add(new AssistantMessage(turn.content()));
                } else {
                    messages.add(new UserMessage(turn.content()));
                }
            }
        }

        String stepInstruction = """
                当前处于【第 3 阶段：分步拆解】第 %d 步。
                - 原始问题：%s
                - 绑定知识点：%s
                - 用户选定的卡点：%s
                %s
                - 用户本轮输入：%s
                
                要求：只推进这 1 步的核心因果，使用短句分段与生活类比/示意图，严守禁用词与档位规则，结尾留 1 个低门槛微互动问题。
                """.formatted(
                request.nextStepIndex(),
                request.question(),
                request.pointName(),
                request.selectedStickingPoint(),
                request.breakpoint() != null && !request.breakpoint().isBlank()
                        ? "- 恢复自上次断点：" + request.breakpoint()
                        : "",
                request.userInput()
        );
        messages.add(new UserMessage(stepInstruction));

        return chatClient.prompt()
                .messages(messages)
                .advisors(a -> a
                        .param(TutorContextAdvisor.CTX_USER_ID, request.userId())
                        .param(TutorContextAdvisor.CTX_QUERY, request.question() + " " + request.selectedStickingPoint())
                        .param(TutorContextAdvisor.CTX_TARGET_DOMAINS, request.domains() == null ? List.of() : request.domains())
                        .param(TutorContextAdvisor.CTX_RELATED_HINTS, request.relatedHints() == null ? List.of() : request.relatedHints()))
                .stream()
                .content();
    }

    @Override
    public QuizQuestionResult generateQuizQuestion(Long userId,
                                                   String question,
                                                   String pointName,
                                                   List<String> domains,
                                                   String stickingPoint,
                                                   List<ChatTurn> history) {
        String userPrompt = """
                当前进入【第 4 阶段：迁移小测验】。
                - 知识点：%s
                - 原始问题：%s
                - 刚才重点拆解的卡点：%s
                
                请设计 1 道「微变式迁移场景题」（不能照抄原题，需要把机制迁移到相邻工程场景中，让学习者用自己的话解释因果链），并输出结构化 JSON：
                1. scenarioPrompt：清晰、具体的迁移场景题干；
                2. rubricPoints：2~4 条内部必答因果要点（用于后续判分，不要在题干里泄露答案）。
                """.formatted(pointName, question, stickingPoint);
        try {
            QuizQuestionResult raw = chatClient.prompt()
                    .user(userPrompt)
                    .advisors(a -> a
                            .param(TutorContextAdvisor.CTX_USER_ID, userId)
                            .param(TutorContextAdvisor.CTX_QUERY, pointName + " " + stickingPoint)
                            .param(TutorContextAdvisor.CTX_TARGET_DOMAINS, domains == null ? List.of() : domains))
                    .call()
                    .entity(QuizQuestionResult.class);
            return StructuredOutputValidator.validateQuizQuestion(raw);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Failed to generate quiz question via DeepSeek: {}", ex.getMessage(), ex);
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型小测验出题失败，请稍后重试");
        }
    }

    @Override
    public QuizGradeResult gradeQuizAnswer(Long userId,
                                           String pointName,
                                           String quizPrompt,
                                           List<String> rubricPoints,
                                           String userAnswer,
                                           String mode) {
        String userPrompt = """
                请对学习者的【小测验作答】进行严格、温和的结构化判分（不得替学习者补全未说出的关键因果）。
                - 知识点：%s
                - 测验模式：%s（transfer=迁移题，retell=复述保底）
                - 题干：%s
                - 必答因果要点：%s
                - 学习者原话作答：%s
                
                请输出结构化 JSON：
                1. passed：仅当覆盖全部核心因果要点且无原理性错误时为 true，否则为 false；
                2. matchedPoints：学习者答对的要点列表；
                3. missingPoints：学习者遗漏或答偏的要点列表（passed=true 时必须为空）；
                4. feedback：温和具体的逐点反馈；若未通过，给出 1 个引导性反例提示但不直接泄底；
                5. aiNote：一句精炼的细微纠偏或补充说明；
                6. signals：2~3 个同类工程题的识别信号关键词；
                7. keyMaterial：1~2 条帮助记忆的关键比方或机制要点。
                """.formatted(pointName, mode, quizPrompt, rubricPoints, userAnswer);
        try {
            QuizGradeResult raw = chatClient.prompt()
                    .user(userPrompt)
                    .advisors(a -> a
                            .param(TutorContextAdvisor.CTX_USER_ID, userId)
                            .param(TutorContextAdvisor.CTX_QUERY, pointName))
                    .call()
                    .entity(QuizGradeResult.class);
            return StructuredOutputValidator.validateQuizGrade(raw);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Failed to grade quiz answer via DeepSeek: {}", ex.getMessage(), ex);
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型判分解析失败，请稍后重试");
        }
    }
}
