package com.campuslearn.ai.recommend;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 推荐重排模型输出解析单测（M3 T3.6 / M3 Spec §7.3）。
 *
 * <p>覆盖：合法 JSON（含前后噪声/代码块/字符串 id）、非法 JSON、ranking 越界/重复/空、
 * 超 Top-N 截断、explanation 归一；任一非法 → empty（服务返回 200 兜底，保留规则顺序）。
 */
class RecommendRerankParserTest {

    private static final List<Long> CANDIDATES = List.of(20001L, 20002L, 20003L);

    private final RecommendRerankParser parser = new RecommendRerankParser(new ObjectMapper());

    @Test
    @DisplayName("合法输出：解析 ranking/explanation，忽略前后解释性文字与代码块")
    void parsesValidJsonWithNoise() {
        Optional<RecommendRerankParser.Parsed> parsed = parser.parse(
                "好的，结果如下：\n```json\n{\"ranking\":[20002,20001],\"explanation\":\"按标签优先\"}\n```",
                CANDIDATES, 5);

        assertThat(parsed).isPresent();
        assertThat(parsed.get().ranking()).containsExactly(20002L, 20001L);
        assertThat(parsed.get().explanation()).isEqualTo("按标签优先");
    }

    @Test
    @DisplayName("ranking 兼容数字字符串（模型偶发输出 \"20001\"）")
    void parsesStringCourseIds() {
        Optional<RecommendRerankParser.Parsed> parsed = parser.parse(
                "{\"ranking\":[\"20001\",\"20002\"],\"explanation\":\"ok\"}", CANDIDATES, 5);

        assertThat(parsed).isPresent();
        assertThat(parsed.get().ranking()).containsExactly(20001L, 20002L);
    }

    @Test
    @DisplayName("非法输出：非 JSON / 空 ranking / ranking 含非候选 / 重复 courseId → empty")
    void invalidOutputsReturnEmpty() {
        assertThat(parser.parse("这不是 JSON", CANDIDATES, 5)).isEmpty();
        assertThat(parser.parse("{\"ranking\":[],\"explanation\":\"x\"}", CANDIDATES, 5)).isEmpty();
        assertThat(parser.parse("{\"ranking\":[99999],\"explanation\":\"x\"}", CANDIDATES, 5)).isEmpty();
        assertThat(parser.parse("{\"ranking\":[20001,20001],\"explanation\":\"x\"}", CANDIDATES, 5)).isEmpty();
        assertThat(parser.parse("{\"ranking\":[\"abc\"]}", CANDIDATES, 5)).isEmpty();
        assertThat(parser.parse(null, CANDIDATES, 5)).isEmpty();
        assertThat(parser.parse("{}", CANDIDATES, 5)).isEmpty();
    }

    @Test
    @DisplayName("超过 Top-N：截断为前 N 个（不视为失败）")
    void truncatesToTopN() {
        Optional<RecommendRerankParser.Parsed> parsed = parser.parse(
                "{\"ranking\":[20003,20002,20001],\"explanation\":\"x\"}",
                List.of(20001L, 20002L, 20003L, 20004L), 2);

        assertThat(parsed).isPresent();
        assertThat(parsed.get().ranking()).containsExactly(20003L, 20002L);
    }

    @Test
    @DisplayName("explanation 空/缺省 → null（解释可丢，排序保留）")
    void blankExplanationBecomesNull() {
        Optional<RecommendRerankParser.Parsed> noExplanation = parser.parse(
                "{\"ranking\":[20001]}", CANDIDATES, 5);
        assertThat(noExplanation).isPresent();
        assertThat(noExplanation.get().explanation()).isNull();

        Optional<RecommendRerankParser.Parsed> blankExplanation = parser.parse(
                "{\"ranking\":[20001],\"explanation\":\"   \"}", CANDIDATES, 5);
        assertThat(blankExplanation).isPresent();
        assertThat(blankExplanation.get().explanation()).isNull();
    }
}
