package com.joychen.getittutor.vector;

import com.joychen.getittutor.entity.TutorKnowledgePoint;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PersonalPointDocumentFormatter {

    private static final Pattern ASCII_TOKEN = Pattern.compile("[a-z0-9_+#]+");

    private PersonalPointDocumentFormatter() {
    }

    public static String personalPointDocId(Long userId, Long pointId) {
        String key = KnowledgeVectorGateway.SOURCE_TYPE_PERSONAL_POINT + ":" + userId + ":" + pointId;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }

    public static String publicKbChunkDocId(String docSlug, int chunkIndex) {
        String key = KnowledgeVectorGateway.SOURCE_TYPE_PUBLIC_KB + ":" + docSlug + ":" + chunkIndex;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }

    public static String buildPersonalPointContent(TutorKnowledgePoint point) {
        StringBuilder sb = new StringBuilder();
        sb.append("知识点: ").append(safe(point.getName()));
        if (hasText(point.getDomainsJson())) {
            sb.append("\n领域: ").append(point.getDomainsJson());
        }
        if (hasText(point.getStickingPoint())) {
            sb.append("\n卡点: ").append(point.getStickingPoint());
        }
        if (hasText(point.getKeyMaterialJson()) && !"[]".equals(point.getKeyMaterialJson().trim())) {
            sb.append("\n关键材料: ").append(point.getKeyMaterialJson());
        }
        if (hasText(point.getUserWords())) {
            sb.append("\n用户原话: ").append(point.getUserWords());
        }
        if (hasText(point.getSignalsJson()) && !"[]".equals(point.getSignalsJson().trim())) {
            sb.append("\n识别信号: ").append(point.getSignalsJson());
        }
        return sb.toString();
    }

    /**
     * 轻量语义/关键词混合相似度（支持中英文混合 CS 术语），用于离线测试检索与向量服务不可用时的回退检索。
     */
    public static double computeSimilarity(String query, String content) {
        if (!hasText(query) || !hasText(content)) {
            return 0.0;
        }
        String normQ = query.toLowerCase(Locale.ROOT).trim();
        String normC = content.toLowerCase(Locale.ROOT).trim();
        if (normQ.equals(normC)) {
            return 1.0;
        }

        Set<String> qTokens = tokenize(normQ);
        Set<String> cTokens = tokenize(normC);
        if (qTokens.isEmpty() || cTokens.isEmpty()) {
            return 0.0;
        }

        int matched = 0;
        for (String token : qTokens) {
            if (cTokens.contains(token)) {
                matched++;
            }
        }
        if (matched == 0) {
            return 0.0;
        }

        double recall = (double) matched / qTokens.size();
        double jaccard = (double) matched / (qTokens.size() + cTokens.size() - matched);
        double score = 0.75 * recall + 0.25 * jaccard;

        // Strong boost when the full query or a core title concept matches directly
        if (normC.contains(normQ)) {
            score = Math.min(1.0, score + 0.25);
        }
        String firstLine = normC.split("\\R", 2)[0]
                .replaceFirst("^知识点:\\s*", "")
                .replaceFirst("^#\\s*", "");
        for (String segment : firstLine.split("[\\s()（）/、，,：:]+")) {
            if (segment.length() >= 3 && normQ.contains(segment)) {
                score = Math.min(1.0, Math.max(score, 0.55) + 0.15);
                break;
            }
        }
        return Math.min(1.0, score);
    }

    private static Set<String> tokenize(String text) {
        Set<String> tokens = new LinkedHashSet<>();

        Matcher m = ASCII_TOKEN.matcher(text);
        while (m.find()) {
            String word = m.group();
            if (word.length() >= 2) {
                tokens.add(word);
                if (word.contains("_")) {
                    for (String part : word.split("_")) {
                        if (part.length() >= 2) {
                            tokens.add(part);
                        }
                    }
                }
            }
        }

        // Extract CJK bigrams and single CJK chars if short
        StringBuilder cjkRun = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (isCjk(ch)) {
                cjkRun.append(ch);
            } else if (!cjkRun.isEmpty()) {
                addCjkNgrams(cjkRun.toString(), tokens);
                cjkRun.setLength(0);
            }
        }
        if (!cjkRun.isEmpty()) {
            addCjkNgrams(cjkRun.toString(), tokens);
        }

        return tokens;
    }

    private static void addCjkNgrams(String run, Set<String> tokens) {
        if (run.length() == 1) {
            tokens.add(run);
            return;
        }
        for (int i = 0; i < run.length() - 1; i++) {
            tokens.add(run.substring(i, i + 2));
        }
    }

    private static boolean isCjk(char ch) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(ch);
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
