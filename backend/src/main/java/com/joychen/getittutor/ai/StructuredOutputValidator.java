package com.joychen.getittutor.ai;

import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.model.CardBackContent;
import com.joychen.getittutor.service.DefaultVocabCatalog;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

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

    public static TutorLlmGateway.ReviewGradeResult validateReviewGrade(TutorLlmGateway.ReviewGradeResult raw) {
        if (raw == null || isBlank(raw.feedback())) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型复习判分输出缺少反馈内容，请重试");
        }
        List<String> matched = cleanList(raw.matchedPoints());
        List<String> missing = cleanList(raw.missingPoints());
        boolean passed = raw.passed() && missing.isEmpty();
        return new TutorLlmGateway.ReviewGradeResult(passed, matched, missing, raw.feedback().trim());
    }

    public static String validateReviewWalkthrough(String raw) {
        if (isBlank(raw)) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型复习重讲引导为空，请重试");
        }
        StringBuilder kept = new StringBuilder();
        int count = 0;
        for (String part : raw.trim().split("(?<=[。！？])")) {
            if (part.isBlank()) {
                continue;
            }
            if (count == 3) {
                break;
            }
            kept.append(part.strip());
            count++;
        }
        if (count == 0) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型复习重讲引导为空，请重试");
        }
        String text = kept.toString();
        if (!text.endsWith("。") && !text.endsWith("！") && !text.endsWith("？")) {
            text = text + "。";
        }
        return text;
    }

    public static String fallbackReviewWalkthrough(TutorLlmGateway.ReviewWalkthroughRequest request) {
        String pointName = request == null || isBlank(request.pointName()) ? "这个知识点" : request.pointName().trim();
        String standard = request == null ? "" : cleanText(request.standard());
        List<String> chain = request == null ? List.of() : cleanList(request.causalChain());

        String first;
        String second;
        if (!chain.isEmpty()) {
            first = "先看「" + pointName + "」的因果：" + chain.get(0);
            if (chain.size() == 1) {
                second = standard.isBlank() ? "抓住这一步的触发条件和结果" : "标准说法是：" + standard;
            } else {
                second = "接着：" + String.join("，", chain.subList(1, Math.min(chain.size(), 3)));
            }
        } else if (!standard.isBlank()) {
            first = "「" + pointName + "」的标准说法是：" + standard;
            second = "把触发条件、状态变化和结果按这个顺序串起来";
        } else {
            first = "先回忆「" + pointName + "」的触发条件";
            second = "再说明状态如何变化，以及最后的结果";
        }
        return oneSentence(first) + oneSentence(second) + oneSentence("请用自己的话把这条因果链复述一遍");
    }

    private static String oneSentence(String text) {
        String cleaned = text == null ? "" : text.trim();
        cleaned = cleaned.replace("。", "，")
                .replace("！", "，")
                .replace("？", "，")
                .replace("!", "，")
                .replace("?", "，");
        cleaned = cleaned.replaceAll("，+$", "").trim();
        if (cleaned.isBlank()) {
            cleaned = "先把触发条件和结果串起来";
        }
        return cleaned + "。";
    }

    static boolean reviewAnswerLooksPassing(String userAnswer, String pointName, String standard, List<String> causalChain) {
        String answer = userAnswer == null ? "" : userAnswer.trim();
        if (answer.isEmpty()) {
            return false;
        }
        if (containsCoreKeyword(answer, pointName, standard, causalChain)) {
            return true;
        }
        return answer.length() >= 10 && distinctNonWhitespace(answer) >= 4;
    }

    private static boolean containsCoreKeyword(String answer, String pointName, String standard, List<String> causalChain) {
        String haystack = answer.toLowerCase(Locale.ROOT);
        List<String> keywords = new ArrayList<>();
        if (!isBlank(pointName)) {
            keywords.add(pointName.trim());
        }
        if (!isBlank(standard)) {
            keywords.add(standard.trim());
        }
        if (causalChain != null) {
            keywords.addAll(causalChain);
        }
        for (String keyword : keywords) {
            if (isBlank(keyword)) {
                continue;
            }
            String needle = keyword.trim().toLowerCase(Locale.ROOT);
            if (needle.length() >= 2 && haystack.contains(needle)) {
                return true;
            }
            if (haystack.length() >= 2 && needle.contains(haystack)) {
                return true;
            }
        }
        return false;
    }

    private static int distinctNonWhitespace(String value) {
        return (int) value.codePoints().filter(cp -> !Character.isWhitespace(cp)).distinct().count();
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
