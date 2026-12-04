package com.campuslearn.ai.recommend;

import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 推荐重排参数（{@code app.ai.recommend.*}，M3 T3.6 / M3 Spec §7.3）。
 *
 * <p>模型名禁止硬编码（AGENTS §6.2）：缺省复用 {@code app.ai.model.chat}，
 * 可用 {@code app.ai.recommend.model} 单独切换重排模型；温度/max_tokens 全部配置注入。
 *
 * <p>所有取值在 getter 中收敛到安全范围（配置写错不导致运行期异常）。
 */
@Setter
@ConfigurationProperties(prefix = "app.ai.recommend")
public class RecommendProperties {

    /** 单次最多候选数（契约 §11.2：≤10，防御性上限）。 */
    public static final int MAX_CANDIDATES_LIMIT = 10;
    /** Top-N 重排上限（REC-03：Top-5 重排）。 */
    public static final int MAX_TOP_N = 10;

    /** 单次最多候选数，默认 10。 */
    private int maxCandidates = MAX_CANDIDATES_LIMIT;
    /** 重排输出 Top-N，默认 5。 */
    private int topN = 5;
    /** explanation 最大字符数（超出截断，避免超长文本回传），默认 200。 */
    private int explanationMaxChars = 200;
    /** 重排温度（低温保证排序稳定），默认 0.1。 */
    private double temperature = 0.1d;
    /** 可选模型覆写；空白表示复用 {@code app.ai.model.chat}。 */
    private String model = "";

    public int getMaxCandidates() {
        return clamp(maxCandidates, 1, MAX_CANDIDATES_LIMIT, MAX_CANDIDATES_LIMIT);
    }

    public int getTopN() {
        int maxCandidatesSafe = getMaxCandidates();
        return clamp(topN, 1, Math.min(MAX_TOP_N, maxCandidatesSafe), Math.min(5, maxCandidatesSafe));
    }

    public int getExplanationMaxChars() {
        return clamp(explanationMaxChars, 20, 1000, 200);
    }

    public double getTemperature() {
        return temperature < 0.0d || temperature > 1.0d ? 0.1d : temperature;
    }

    public String getModel() {
        return model == null ? "" : model.trim();
    }

    /** 配置化模型覆写；空白表示不覆写（返回 null 且使用 {@code app.ai.model.chat}）。 */
    public String modelOrNull() {
        return getModel().isBlank() ? null : getModel();
    }

    private static int clamp(int value, int min, int max, int defaultValue) {
        if (value < min || value > max) {
            return defaultValue;
        }
        return value;
    }
}
