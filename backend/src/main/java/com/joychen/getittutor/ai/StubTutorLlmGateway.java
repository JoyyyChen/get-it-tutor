package com.joychen.getittutor.ai;

import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.model.CardBackContent;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.ArrayList;

@Component
@ConditionalOnProperty(name = "app.ai.llm-enabled", havingValue = "false", matchIfMissing = true)
public class StubTutorLlmGateway implements TutorLlmGateway {

    private volatile DiagnosisMenuResult nextDiagnosisMenu;
    private volatile List<String> nextExplainChunks;
    private volatile QuizQuestionResult nextQuizQuestion;
    private volatile QuizGradeResult nextQuizGrade;
    private volatile CardDraftResult nextCardDraft;
    private volatile ReviewGradeResult nextReviewGrade;
    private volatile String nextReviewWalkthrough;
    private volatile boolean throwParseError = false;

    public void setNextDiagnosisMenu(DiagnosisMenuResult nextDiagnosisMenu) {
        this.nextDiagnosisMenu = nextDiagnosisMenu;
    }

    public void setNextExplainChunks(List<String> nextExplainChunks) {
        this.nextExplainChunks = nextExplainChunks;
    }

    public void setNextQuizQuestion(QuizQuestionResult nextQuizQuestion) {
        this.nextQuizQuestion = nextQuizQuestion;
    }

    public void setNextQuizGrade(QuizGradeResult nextQuizGrade) {
        this.nextQuizGrade = nextQuizGrade;
    }

    public void setNextCardDraft(CardDraftResult nextCardDraft) {
        this.nextCardDraft = nextCardDraft;
    }

    public void setNextReviewGrade(ReviewGradeResult nextReviewGrade) {
        this.nextReviewGrade = nextReviewGrade;
    }

    public void setNextReviewWalkthrough(String nextReviewWalkthrough) {
        this.nextReviewWalkthrough = nextReviewWalkthrough;
    }

    public void setThrowParseError(boolean throwParseError) {
        this.throwParseError = throwParseError;
    }

    public void reset() {
        this.nextDiagnosisMenu = null;
        this.nextExplainChunks = null;
        this.nextQuizQuestion = null;
        this.nextQuizGrade = null;
        this.nextCardDraft = null;
        this.nextReviewGrade = null;
        this.nextReviewWalkthrough = null;
        this.throwParseError = false;
    }

    @Override
    public DiagnosisMenuResult generateDiagnosisMenu(Long userId, String question, List<String> relatedHints) {
        if (throwParseError) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型输出解析失败，请稍后重试");
        }
        if (nextDiagnosisMenu != null) {
            return StructuredOutputValidator.validateDiagnosisMenu(nextDiagnosisMenu);
        }
        String inferredName = inferPointName(question);
        List<String> inferredDomains = inferDomains(question);
        DiagnosisMenuResult fallback = new DiagnosisMenuResult(
                "这个问题核心在于底层资源如何在性能与一致性之间做权衡。我们先定位你最卡的那一环。",
                inferredName,
                inferredDomains,
                List.of(
                        "核心触发条件与状态变化顺序不清楚",
                        "为什么不能用最直觉的简单方案替代",
                        "落到真实工程场景时的代价与边界"
                )
        );
        return StructuredOutputValidator.validateDiagnosisMenu(fallback);
    }

    @Override
    public Flux<String> streamExplainStep(ExplainStreamRequest request) {
        if (throwParseError) {
            return Flux.error(new BusinessException(HttpStatus.BAD_GATEWAY, "流式讲解连接中断，请重试"));
        }
        if (nextExplainChunks != null && !nextExplainChunks.isEmpty()) {
            return Flux.fromIterable(nextExplainChunks);
        }
        String p1 = "【第 " + request.nextStepIndex() + " 步】围绕「" + request.selectedStickingPoint() + "」，";
        String p2 = "我们先拆开关键因果链：系统通过延迟或隔离机制避免不必要的全局代价。";
        String p3 = "\n\n微互动：按刚才的思路，如果此时并发请求突然翻倍，你觉得最先受影响的是哪一环？";
        return Flux.just(p1, p2, p3);
    }

    @Override
    public QuizQuestionResult generateQuizQuestion(Long userId,
                                                   String question,
                                                   String pointName,
                                                   List<String> domains,
                                                   String stickingPoint,
                                                   List<ChatTurn> history) {
        if (throwParseError) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型出题解析失败，请稍后重试");
        }
        if (nextQuizQuestion != null) {
            return StructuredOutputValidator.validateQuizQuestion(nextQuizQuestion);
        }
        return StructuredOutputValidator.validateQuizQuestion(new QuizQuestionResult(
                "迁移场景题：假设线上服务在高峰期遇到与「" + pointName + "」相似的异常现象，请用自己的话说明它的核心触发因果链，以及为什么简单方案会失效？",
                List.of("说清核心触发机制与状态变化", "解释为何存在对应代价或边界")
        ));
    }

    @Override
    public QuizGradeResult gradeQuizAnswer(Long userId,
                                           String pointName,
                                           String quizPrompt,
                                           List<String> rubricPoints,
                                           String userAnswer,
                                           String mode) {
        if (throwParseError) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型判分解析失败，请稍后重试");
        }
        if (nextQuizGrade != null) {
            return StructuredOutputValidator.validateQuizGrade(nextQuizGrade);
        }
        boolean passed = userAnswer != null && userAnswer.trim().length() >= 15;
        if (passed) {
            return StructuredOutputValidator.validateQuizGrade(new QuizGradeResult(
                    true,
                    rubricPoints == null || rubricPoints.isEmpty() ? List.of("完整说清核心因果链") : rubricPoints,
                    List.of(),
                    "你已经用自己的话把核心因果讲清楚了，关键触发条件和边界都覆盖到了。",
                    "注意在工程排查时结合具体粒度与超时参数一起验证。",
                    List.of(pointName, "因果链排查"),
                    List.of("关键机制与边界对照")
            ));
        }
        return StructuredOutputValidator.validateQuizGrade(new QuizGradeResult(
                false,
                List.of("提到了初步现象"),
                List.of("未说清触发机制背后的核心因果"),
                "方向对了，但还缺少关键因果。试想：如果跳过这一步保护机制，最坏会发生什么？",
                "补充触发条件与反例后果会更完整。",
                List.of(pointName),
                List.of()
        ));
    }

    @Override
    public CardDraftResult generateCardDraft(CardDraftRequest request) {
        if (throwParseError) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型制卡草稿解析失败，请稍后重试");
        }
        if (nextCardDraft != null) {
            return StructuredOutputValidator.validateCardDraft(nextCardDraft);
        }
        return StructuredOutputValidator.validateCardDraft(buildDefaultCardDraft(request));
    }

    @Override
    public ReviewGradeResult gradeReviewAnswer(ReviewGradeRequest request) {
        if (throwParseError) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型复习判分解析失败，请稍后重试");
        }
        if (nextReviewGrade != null) {
            return StructuredOutputValidator.validateReviewGrade(nextReviewGrade);
        }
        boolean passed = StructuredOutputValidator.reviewAnswerLooksPassing(
                request.userAnswer(),
                request.pointName(),
                request.standard(),
                request.causalChain()
        );
        if (passed) {
            List<String> matched = cleanList(request.causalChain());
            if (matched.isEmpty()) {
                matched = List.of("覆盖了核心因果");
            }
            return StructuredOutputValidator.validateReviewGrade(new ReviewGradeResult(
                    true,
                    matched,
                    List.of(),
                    "你已经把核心因果说出来了。"
            ));
        }
        return StructuredOutputValidator.validateReviewGrade(new ReviewGradeResult(
                false,
                List.of(),
                List.of("未说清核心因果"),
                "还没有把触发条件和结果串起来。可以再试一次，或进入下一阶看看提示。"
        ));
    }

    @Override
    public String generateReviewWalkthrough(ReviewWalkthroughRequest request) {
        if (nextReviewWalkthrough != null && !nextReviewWalkthrough.isBlank()) {
            try {
                return StructuredOutputValidator.validateReviewWalkthrough(nextReviewWalkthrough);
            } catch (BusinessException ex) {
                return StructuredOutputValidator.fallbackReviewWalkthrough(request);
            }
        }
        return StructuredOutputValidator.fallbackReviewWalkthrough(request);
    }

    private CardDraftResult buildDefaultCardDraft(CardDraftRequest request) {
        String pointName = firstNonBlank(request.pointName(), "CS 核心机制");
        List<String> keyMaterial = cleanList(request.keyMaterial());
        List<String> signals = cleanList(request.signals());

        String standard = firstNonBlank(
                request.evidence(),
                "「" + pointName + "」的核心原理需要把触发条件、状态变化与代价边界串成一条完整因果链。"
        );

        List<String> causalChain = new ArrayList<>();
        causalChain.add("识别「" + pointName + "」在当前场景中的触发条件与初始状态");
        if (!keyMaterial.isEmpty()) {
            causalChain.addAll(keyMaterial);
        } else {
            causalChain.add("沿「" + pointName + "」的关键机制推导状态如何变化");
        }
        if (causalChain.size() < 3) {
            causalChain.add("落到可观察的结果、代价与边界条件");
        }

        String diagram = "flowchart LR\n"
                + "  A[\"触发条件与初始状态\"] --> B[\"" + safeMermaidLabel(pointName) + " 的关键机制\"]\n"
                + "  B --> C[\"状态变化与工程结果\"]";

        String misconception = firstNonBlank(
                request.stickingPoint(),
                "只记住「" + pointName + "」的结论，忽略触发条件与适用边界"
        );
        if (!misconception.startsWith("常见误区")) {
            misconception = "常见误区：" + misconception;
        }
        String reality = "实际要区分触发条件、关键状态变化与代价边界，不能只背结论。";
        if (signals.isEmpty()) {
            signals = List.of(
                    "题干出现与「" + pointName + "」相关的现象",
                    "要求解释触发条件、状态变化或性能代价"
            );
        }

        return new CardDraftResult(
                pointName + "：把触发条件与关键因果讲清楚",
                "场景题：线上遇到与「" + pointName + "」相关的异常现象。请用自己的话说明：它为什么会发生？"
                        + "请按触发条件、关键状态变化和结果代价讲清完整因果链。",
                new CardBackContent(
                        standard,
                        causalChain,
                        diagram,
                        misconception,
                        reality,
                        signals
                )
        );
    }

    private String firstNonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private List<String> cleanList(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .toList();
    }

    private String safeMermaidLabel(String value) {
        String cleaned = value.replaceAll("[\\[\\]\"\\\\\\r\\n]", " ").trim();
        return cleaned.isBlank() ? "知识点" : cleaned;
    }

    private String inferPointName(String question) {
        String q = question == null ? "" : question.toLowerCase();
        if (q.contains("bgsave") || q.contains("cow") || q.contains("写时复制") || q.contains("fork")) {
            return "写时复制 (Copy-on-Write)";
        }
        if (q.contains("time_wait") || q.contains("挥手") || q.contains("2msl")) {
            return "TCP TIME_WAIT 与四次挥手";
        }
        if (q.contains("间隙锁") || q.contains("幻读") || q.contains("gap")) {
            return "MySQL 间隙锁与幻读";
        }
        if (q.contains("b+") || q.contains("回表") || q.contains("索引")) {
            return "B+ 树索引与回表查询";
        }
        if (q.contains("页表") || q.contains("tlb") || q.contains("虚拟内存")) {
            return "虚拟内存与多级页表";
        }
        return question != null && question.length() > 24 ? question.substring(0, 24) : (question == null ? "CS 核心机制" : question);
    }

    private List<String> inferDomains(String question) {
        String q = question == null ? "" : question.toLowerCase();
        if (q.contains("time_wait") || q.contains("tcp") || q.contains("http") || q.contains("挥手")) {
            return List.of("network");
        }
        if (q.contains("间隙锁") || q.contains("幻读") || q.contains("b+") || q.contains("回表") || q.contains("mysql")) {
            return List.of("database");
        }
        return List.of("systems");
    }
}
