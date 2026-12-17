package com.joychen.getittutor.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.model.CardBackContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class TutorLlmGatewayTest {

    @Autowired
    private TutorLlmGateway tutorLlmGateway;

    @Autowired
    private StubTutorLlmGateway stubTutorLlmGateway;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        stubTutorLlmGateway.reset();
    }

    @Test
    void streamExplainProducesMultipleChunksAndDiagnosisAppendsCustomOption() {
        TutorLlmGateway.DiagnosisMenuResult menu = tutorLlmGateway.generateDiagnosisMenu(
                1L, "Redis BGSAVE 为什么不会瞬间内存翻倍？", List.of());
        assertThat(menu.overview()).isNotBlank();
        assertThat(menu.suggestedPointName()).contains("写时复制");
        assertThat(menu.options()).last().isEqualTo(StructuredOutputValidator.CUSTOM_STICKING_OPTION);

        stubTutorLlmGateway.setNextExplainChunks(List.of("第一段：", "页表只读标记", "触发缺页异常。"));
        List<String> chunks = tutorLlmGateway.streamExplainStep(new TutorLlmGateway.ExplainStreamRequest(
                1L, "Redis BGSAVE", "写时复制", List.of("systems"), "页表只读标记", 1, List.of(), "继续", List.of(), null
        )).collectList().block();
        assertThat(chunks).containsExactly("第一段：", "页表只读标记", "触发缺页异常。");
    }

    @Test
    void structuredOutputValidatorEnforcesRequiredFieldsAndPreventsFalsePass() {
        assertThatThrownBy(() -> StructuredOutputValidator.validateDiagnosisMenu(
                new TutorLlmGateway.DiagnosisMenuResult("", "名称", List.of("systems"), List.of("选项"))))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> StructuredOutputValidator.validateQuizQuestion(
                new TutorLlmGateway.QuizQuestionResult("题干", List.of())))
                .isInstanceOf(BusinessException.class);

        // If model claims passed=true but still lists missingPoints, validator downgrades passed to false
        TutorLlmGateway.QuizGradeResult sanitized = StructuredOutputValidator.validateQuizGrade(
                new TutorLlmGateway.QuizGradeResult(true, List.of("要点1"), List.of("遗漏要点2"), "反馈", "纠偏", List.of(), List.of()));
        assertThat(sanitized.passed()).isFalse();
        assertThat(sanitized.missingPoints()).containsExactly("遗漏要点2");
    }

    @Test
    void parseErrorProtectionThrowsRetryableBusinessException() {
        stubTutorLlmGateway.setThrowParseError(true);
        assertThatThrownBy(() -> tutorLlmGateway.gradeQuizAnswer(
                1L, "写时复制", "题干", List.of("要点1"), "我的作答", "transfer"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("重试");
    }

    @Test
    void validateCardDraftAcceptsCompleteOutputAndRetainsEmptyOptionalFields() {
        TutorLlmGateway.CardDraftResult raw = new TutorLlmGateway.CardDraftResult(
                "  写时复制场景题  ",
                "  线上 BGSAVE 时内存为何不会瞬间翻倍？  ",
                new CardBackContent(
                        "  写时只复制被修改的 4KB 页  ",
                        Arrays.asList("  ", "  fork 只复制页表  ", null, "写入触发缺页异常  "),
                        null,
                        "",
                        null,
                        null
                )
        );

        TutorLlmGateway.CardDraftResult validated = StructuredOutputValidator.validateCardDraft(raw);

        assertThat(validated.title()).isEqualTo("写时复制场景题");
        assertThat(validated.front()).isEqualTo("线上 BGSAVE 时内存为何不会瞬间翻倍？");
        assertThat(validated.back().getStandard()).isEqualTo("写时只复制被修改的 4KB 页");
        assertThat(validated.back().getCausalChain()).containsExactly("fork 只复制页表", "写入触发缺页异常");
        assertThat(validated.back().getDiagram()).isEmpty();
        assertThat(validated.back().getMisconception()).isEmpty();
        assertThat(validated.back().getReality()).isEmpty();
        assertThat(validated.back().getSignals()).isEmpty();
    }

    @Test
    void validateCardDraftRejectsMissingRequiredFieldsWithHttp502() {
        CardBackContent completeBack = new CardBackContent(
                "标准说法", List.of("步骤一"), "", "", "", List.of());

        assertCardDraftRejected(new TutorLlmGateway.CardDraftResult("", "正面", completeBack));
        assertCardDraftRejected(new TutorLlmGateway.CardDraftResult("标题", " ", completeBack));
        assertCardDraftRejected(new TutorLlmGateway.CardDraftResult(
                "标题", "正面", new CardBackContent("", List.of("步骤一"), "", "", "", List.of())));
        assertCardDraftRejected(new TutorLlmGateway.CardDraftResult(
                "标题", "正面", new CardBackContent("标准说法", List.of("  "), "", "", "", List.of())));
        assertCardDraftRejected(new TutorLlmGateway.CardDraftResult(null, "正面", completeBack));
        assertCardDraftRejected(new TutorLlmGateway.CardDraftResult("标题", "正面", null));
    }

    @Test
    void stubCardDraftIsDeterministicCompleteAndContainsNoStateOrCopyFields() throws Exception {
        TutorLlmGateway.CardDraftRequest request = sampleCardDraftRequest();

        TutorLlmGateway.CardDraftResult first = tutorLlmGateway.generateCardDraft(request);
        TutorLlmGateway.CardDraftResult second = tutorLlmGateway.generateCardDraft(request);

        assertThat(first).isEqualTo(second);
        assertThat(first.title()).contains("B+ 树索引与回表查询");
        assertThat(first.front()).contains("B+ 树索引与回表查询");
        assertThat(first.back().getStandard()).isNotBlank();
        assertThat(first.back().getCausalChain()).contains("二级索引叶子只存主键");
        assertThat(first.back().getDiagram()).startsWith("flowchart LR");
        assertThat(first.back().getDiagram()).doesNotContain("```");
        assertThat(first.back().getMisconception()).isNotBlank();
        assertThat(first.back().getReality()).isNotBlank();
        assertThat(first.back().getSignals()).isEqualTo(List.of("EXPLAIN Extra 出现 Using index"));

        JsonNode serialized = objectMapper.readTree(objectMapper.writeValueAsString(first));
        JsonNode back = serialized.path("back");
        assertThat(back.has("standard")).isTrue();
        assertThat(back.has("causalChain")).isTrue();
        assertThat(back.has("diagram")).isTrue();
        assertThat(back.has("misconception")).isTrue();
        assertThat(back.has("reality")).isTrue();
        assertThat(back.has("signals")).isTrue();
        assertThat(back.has("status")).isFalse();
        assertThat(back.has("box")).isFalse();
        assertThat(back.has("userWords")).isFalse();
        assertThat(back.has("aiNote")).isFalse();
    }

    @Test
    void stubCardDraftCanBeInjectedAndParseErrorIsRetryable() {
        TutorLlmGateway.CardDraftRequest request = sampleCardDraftRequest();
        stubTutorLlmGateway.setNextCardDraft(new TutorLlmGateway.CardDraftResult(
                "注入标题",
                "注入正面",
                new CardBackContent("注入标准", List.of("注入步骤"), "graph LR\nA-->B", "注入误区", "注入现实", List.of("注入信号"))
        ));

        TutorLlmGateway.CardDraftResult injected = tutorLlmGateway.generateCardDraft(request);
        assertThat(injected.title()).isEqualTo("注入标题");
        assertThat(injected.back().getDiagram()).isEqualTo("graph LR\nA-->B");

        stubTutorLlmGateway.setThrowParseError(true);
        assertThatThrownBy(() -> tutorLlmGateway.generateCardDraft(request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY))
                .hasMessageContaining("重试");
    }

    @Test
    void stubReviewGradeIsDeterministicAndDoesNotCarryStateFields() throws Exception {
        TutorLlmGateway.ReviewGradeRequest request = sampleReviewGradeRequest(
                "主动关闭后要等 2MSL，这样迟到报文就不会被当成新连接。");

        TutorLlmGateway.ReviewGradeResult first = tutorLlmGateway.gradeReviewAnswer(request);
        TutorLlmGateway.ReviewGradeResult second = tutorLlmGateway.gradeReviewAnswer(request);

        assertThat(first).isEqualTo(second);
        assertThat(first.passed()).isTrue();
        assertThat(first.missingPoints()).isEmpty();
        assertThat(first.matchedPoints()).contains("等待 2MSL");
        assertThat(first.feedback()).isNotBlank();

        JsonNode serialized = objectMapper.readTree(objectMapper.writeValueAsString(first));
        assertThat(serialized.has("passed")).isTrue();
        assertThat(serialized.has("matchedPoints")).isTrue();
        assertThat(serialized.has("missingPoints")).isTrue();
        assertThat(serialized.has("feedback")).isTrue();
        assertThat(serialized.has("status")).isFalse();
        assertThat(serialized.has("box")).isFalse();
        assertThat(serialized.has("nextReviewDate")).isFalse();
        assertThat(Arrays.stream(TutorLlmGateway.ReviewGradeResult.class.getRecordComponents())
                .map(RecordComponent::getName))
                .containsExactly("passed", "matchedPoints", "missingPoints", "feedback");
    }

    @Test
    void stubReviewGradeUsesLengthOrKeywordAndRejectsBlankOrRepetitiveAnswers() {
        assertThat(tutorLlmGateway.gradeReviewAnswer(sampleReviewGradeRequest("2MSL")).passed()).isTrue();
        assertThat(tutorLlmGateway.gradeReviewAnswer(
                sampleReviewGradeRequest("今天先把触发和结果按顺序讲完")).passed()).isTrue();

        TutorLlmGateway.ReviewGradeResult repetitive = tutorLlmGateway.gradeReviewAnswer(
                sampleReviewGradeRequest("aaaaaaaaaa"));
        assertThat(repetitive.passed()).isFalse();
        assertThat(repetitive.missingPoints()).containsExactly("未说清核心因果");

        TutorLlmGateway.ReviewGradeResult blank = tutorLlmGateway.gradeReviewAnswer(sampleReviewGradeRequest("   "));
        assertThat(blank.passed()).isFalse();
        assertThat(blank.feedback()).contains("触发条件");
    }

    @Test
    void reviewGradeValidatorRejectsBrokenOutputAndDowngradesFalsePass() {
        assertThatThrownBy(() -> StructuredOutputValidator.validateReviewGrade(null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY))
                .hasMessageContaining("重试");
        assertThatThrownBy(() -> StructuredOutputValidator.validateReviewGrade(
                new TutorLlmGateway.ReviewGradeResult(true, List.of("要点"), List.of(), "  ")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("重试");

        TutorLlmGateway.ReviewGradeResult sanitized = StructuredOutputValidator.validateReviewGrade(
                new TutorLlmGateway.ReviewGradeResult(true, List.of("触发"), List.of("结果"), "还差结果"));
        assertThat(sanitized.passed()).isFalse();
        assertThat(sanitized.missingPoints()).containsExactly("结果");

        stubTutorLlmGateway.setNextReviewGrade(
                new TutorLlmGateway.ReviewGradeResult(false, List.of(" 主动关闭 "), List.of(" ", "迟到报文"), " 方向对，但结果没说完 "));
        TutorLlmGateway.ReviewGradeResult injected = tutorLlmGateway.gradeReviewAnswer(sampleReviewGradeRequest("随便"));
        assertThat(injected.passed()).isFalse();
        assertThat(injected.matchedPoints()).containsExactly("主动关闭");
        assertThat(injected.missingPoints()).containsExactly("迟到报文");
        assertThat(injected.feedback()).isEqualTo("方向对，但结果没说完");

        stubTutorLlmGateway.setThrowParseError(true);
        assertThatThrownBy(() -> tutorLlmGateway.gradeReviewAnswer(sampleReviewGradeRequest("主动关闭")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY))
                .hasMessageContaining("重试");
    }

    @Test
    void stubReviewWalkthroughIsThreeSentencesAndFallsBackWhenModelOutputIsUnusable() {
        TutorLlmGateway.ReviewWalkthroughRequest request = sampleWalkthroughRequest();

        String first = tutorLlmGateway.generateReviewWalkthrough(request);
        String second = tutorLlmGateway.generateReviewWalkthrough(request);
        assertThat(first).isEqualTo(second);
        assertThat(first).contains("TCP TIME_WAIT");
        assertThat(first).contains("主动关闭");
        assertThat(first).contains("复述");
        assertThat(countSentences(first)).isLessThanOrEqualTo(3);
        assertThat(first).doesNotContain("status");
        assertThat(first).doesNotContain("box");

        stubTutorLlmGateway.setNextReviewWalkthrough("第一句。第二句。第三句。第四句不应该出现。");
        String capped = tutorLlmGateway.generateReviewWalkthrough(request);
        assertThat(capped).isEqualTo("第一句。第二句。第三句。");
        assertThat(countSentences(capped)).isEqualTo(3);

        stubTutorLlmGateway.setNextReviewWalkthrough("   ");
        String fallback = tutorLlmGateway.generateReviewWalkthrough(request);
        assertThat(fallback).isEqualTo(first);

        assertThatThrownBy(() -> StructuredOutputValidator.validateReviewWalkthrough("  "))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("重试");

        stubTutorLlmGateway.reset();
        stubTutorLlmGateway.setThrowParseError(true);
        assertThat(tutorLlmGateway.generateReviewWalkthrough(request)).isEqualTo(first);
    }

    private int countSentences(String text) {
        return text.split("[。！？]").length;
    }

    private TutorLlmGateway.ReviewGradeRequest sampleReviewGradeRequest(String answer) {
        return new TutorLlmGateway.ReviewGradeRequest(
                1L,
                "TCP TIME_WAIT",
                1,
                "连接关闭后为什么端口不能马上复用？",
                "主动关闭方要等待 2MSL，避免迟到报文被当成新连接。",
                List.of("主动关闭", "等待 2MSL", "迟到报文"),
                answer
        );
    }

    private TutorLlmGateway.ReviewWalkthroughRequest sampleWalkthroughRequest() {
        return new TutorLlmGateway.ReviewWalkthroughRequest(
                1L,
                "TCP TIME_WAIT",
                "主动关闭方要等待 2MSL。",
                List.of("主动关闭", "等待 2MSL", "迟到报文不会被当成新连接"),
                "以为关闭后端口可以立刻复用",
                "必须等 2MSL，旧报文才会失效"
        );
    }

    private void assertCardDraftRejected(TutorLlmGateway.CardDraftResult raw) {
        assertThatThrownBy(() -> StructuredOutputValidator.validateCardDraft(raw))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY))
                .hasMessageContaining("重试");
    }

    private TutorLlmGateway.CardDraftRequest sampleCardDraftRequest() {
        return new TutorLlmGateway.CardDraftRequest(
                1L,
                42L,
                "B+ 树索引与回表查询",
                List.of("database"),
                "能判断何时用覆盖索引避免回表",
                "容易忽略二级索引回表",
                "二级索引叶子只存主键",
                "结合执行计划再验证",
                List.of("二级索引叶子只存主键", "覆盖索引避免回表"),
                List.of("EXPLAIN Extra 出现 Using index"),
                "为什么 SELECT * 会回表？",
                List.of(new TutorLlmGateway.ChatTurn("user", "回表发生在什么时候？"))
        );
    }
}
