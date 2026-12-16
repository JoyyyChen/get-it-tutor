package com.joychen.getittutor.ai;

import com.joychen.getittutor.common.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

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
}
