package com.joychen.getittutor.ai;

import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.model.CardBackContent;
import com.joychen.getittutor.service.DefaultVocabCatalog;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public final class StructuredOutputValidator {

    public static final String CUSTOM_STICKING_OPTION = "其他（我自己补充卡点）";

    private StructuredOutputValidator() {
    }

    public static TutorLlmGateway.DiagnosisMenuResult validateDiagnosisMenu(TutorLlmGateway.DiagnosisMenuResult raw) {
        if (raw == null || isBlank(raw.overview()) || isBlank(raw.suggestedPointName())) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型卡点诊断输出缺少必要字段，请重试");
        }
        List<String> domains = new ArrayList<>();
        if (raw.suggestedDomains() != null) {
            for (String d : raw.suggestedDomains()) {
                if (d != null && DefaultVocabCatalog.DOMAIN_KEY_SET.contains(d.trim()) && !domains.contains(d.trim())) {
                    domains.add(d.trim());
                }
            }
        }
        if (domains.isEmpty()) {
            domains.add("systems");
        }

        LinkedHashSet<String> options = new LinkedHashSet<>();
        if (raw.options() != null) {
            for (String opt : raw.options()) {
                if (!isBlank(opt) && !opt.trim().equals(CUSTOM_STICKING_OPTION)) {
                    options.add(opt.trim());
                }
            }
        }
        if (options.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型未返回有效的卡点选项，请重试");
        }
        List<String> normalizedOptions = new ArrayList<>(options);
        normalizedOptions.add(CUSTOM_STICKING_OPTION);

        return new TutorLlmGateway.DiagnosisMenuResult(
                raw.overview().trim(),
                raw.suggestedPointName().trim(),
                List.copyOf(domains),
                List.copyOf(normalizedOptions)
        );
    }

    public static TutorLlmGateway.QuizQuestionResult validateQuizQuestion(TutorLlmGateway.QuizQuestionResult raw) {
        if (raw == null || isBlank(raw.scenarioPrompt())) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型出题结果缺少题干内容，请重试");
        }
        List<String> rubric = cleanList(raw.rubricPoints());
        if (rubric.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型出题结果缺少必答要点，请重试");
        }
        return new TutorLlmGateway.QuizQuestionResult(raw.scenarioPrompt().trim(), rubric);
    }

    public static TutorLlmGateway.QuizGradeResult validateQuizGrade(TutorLlmGateway.QuizGradeResult raw) {
        if (raw == null || isBlank(raw.feedback())) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型判分输出缺少反馈内容，请重试");
        }
        List<String> matched = cleanList(raw.matchedPoints());
        List<String> missing = cleanList(raw.missingPoints());
        if (raw.passed() && !missing.isEmpty()) {
            // Safeguard: cannot mark passed if there are still missing required causal points
            return new TutorLlmGateway.QuizGradeResult(
                    false,
                    matched,
                    missing,
                    raw.feedback().trim(),
                    raw.aiNote() == null ? "" : raw.aiNote().trim(),
                    cleanList(raw.signals()),
                    cleanList(raw.keyMaterial())
            );
        }
        return new TutorLlmGateway.QuizGradeResult(
                raw.passed(),
                matched,
                missing,
                raw.feedback().trim(),
                raw.aiNote() == null ? "" : raw.aiNote().trim(),
                cleanList(raw.signals()),
                cleanList(raw.keyMaterial())
        );
    }

    public static TutorLlmGateway.CardDraftResult validateCardDraft(TutorLlmGateway.CardDraftResult raw) {
        if (raw == null || isBlank(raw.title()) || isBlank(raw.front())
                || raw.back() == null || isBlank(raw.back().getStandard())) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型制卡结果缺少必要字段，请重试");
        }
        List<String> causalChain = cleanList(raw.back().getCausalChain());
        if (causalChain.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型制卡结果缺少有效的因果链步骤，请重试");
        }
        CardBackContent normalizedBack = new CardBackContent(
                raw.back().getStandard().trim(),
                causalChain,
                cleanText(raw.back().getDiagram()),
                cleanText(raw.back().getMisconception()),
                cleanText(raw.back().getReality()),
                cleanList(raw.back().getSignals())
        );
        return new TutorLlmGateway.CardDraftResult(
                raw.title().trim(),
                raw.front().trim(),
                normalizedBack
        );
    }

    private static List<String> cleanList(List<String> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<String> res = new ArrayList<>();
        for (String item : items) {
            if (!isBlank(item)) {
                res.add(item.trim());
            }
        }
        return List.copyOf(res);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String cleanText(String value) {
        return value == null ? "" : value.strip();
    }
}
