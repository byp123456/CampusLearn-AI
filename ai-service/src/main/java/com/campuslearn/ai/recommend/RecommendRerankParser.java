package com.campuslearn.ai.recommend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 推荐重排模型输出解析与合法性校验（M3 T3.6 / M3 Spec §7.3）。
 *
 * <p>解析容错（模型输出不完全可控）：
 * <ul>
 *   <li>允许输出前后带解释性文字或 Markdown 代码块：只截取第一个 '{' 到最后一个 '}'；</li>
 *   <li>ranking 元素兼容数字与数字字符串（如 {@code "20001"}）。</li>
 * </ul>
 *
 * <p>合法性校验（任一不满足 → {@link Optional#empty()}，服务返回 200 兜底、保留规则顺序）：
 * <ul>
 *   <li>ranking 非空；</li>
 *   <li>只允许请求候选内的 courseId；</li>
 *   <li>无重复；</li>
 *   <li>超过 Top-N 时截断（模型偶发多输出，不视为失败）。</li>
 * </ul>
 */
@Component
public class RecommendRerankParser {

    private final ObjectMapper objectMapper;

    public RecommendRerankParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 解析模型输出。
     *
     * @param rawText      模型原始文本
     * @param candidateIds 请求候选 courseId（按原顺序；用于合法性校验）
     * @param topN         输出 Top-N 上限（超过截断）
     * @return 合法结果；非法/解析失败返回 empty
     */
    public Optional<Parsed> parse(String rawText, List<Long> candidateIds, int topN) {
        if (rawText == null || rawText.isBlank() || candidateIds == null || candidateIds.isEmpty()) {
            return Optional.empty();
        }
        int start = rawText.indexOf('{');
        int end = rawText.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return Optional.empty();
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(rawText.substring(start, end + 1));
        } catch (Exception e) {
            return Optional.empty();
        }
        if (root == null || !root.isObject()) {
            return Optional.empty();
        }
        JsonNode rankingNode = root.get("ranking");
        if (rankingNode == null || !rankingNode.isArray() || rankingNode.isEmpty()) {
            return Optional.empty();
        }
        Set<Long> allowed = new HashSet<>(candidateIds);
        List<Long> ranking = new ArrayList<>(Math.min(topN, rankingNode.size()));
        Set<Long> seen = new HashSet<>();
        for (JsonNode item : rankingNode) {
            Long courseId = parseCourseId(item);
            if (courseId == null || !allowed.contains(courseId) || !seen.add(courseId)) {
                return Optional.empty();
            }
            if (ranking.size() < topN) {
                ranking.add(courseId);
            }
        }
        if (ranking.isEmpty()) {
            return Optional.empty();
        }
        String explanation = root.hasNonNull("explanation") ? root.get("explanation").asText() : null;
        if (explanation != null) {
            explanation = explanation.trim();
            if (explanation.isEmpty()) {
                explanation = null;
            }
        }
        return Optional.of(new Parsed(List.copyOf(ranking), explanation));
    }

    private static Long parseCourseId(JsonNode item) {
        if (item == null) {
            return null;
        }
        if (item.isIntegralNumber()) {
            long value = item.asLong();
            return value > 0 ? value : null;
        }
        if (item.isTextual()) {
            try {
                long value = Long.parseLong(item.asText().trim());
                return value > 0 ? value : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /**
     * 解析结果。
     *
     * @param ranking     合法重排 courseId（非空、无重复、只含候选）
     * @param explanation 解释（可空）
     */
    public record Parsed(List<Long> ranking, String explanation) {
    }
}
