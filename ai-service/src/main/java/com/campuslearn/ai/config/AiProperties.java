package com.campuslearn.ai.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 业务参数（对齐 {@code docs/spec/M2-ai-chat.md} §9 / T2.1 交付要求）。
 *
 * <p>模型名不得硬编码在业务代码中（AGENTS §6.2），统一经本类读取；实际 DashScope 模型
 * 绑定由 {@code spring.ai.dashscope.*.options.model} 引用 {@code app.ai.model.*} 完成。
 * T2.5/T2.6 新增：检索阈值/efSearch 用于检索与答疑编排；低置信兜底 FAQ 条数可配；
 * 答疑温度/max_tokens 可配（Spec §8.2）。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {

    /** RAG 检索参数。 */
    private final Rag rag = new Rag();
    /** 文档切分参数。 */
    private final Chunk chunk = new Chunk();
    /** 模型名与生成参数（可配置切换，禁止硬编码）。 */
    private final Model model = new Model();
    /** 低置信兜底参数（FAQ 条数）。 */
    private final Fallback fallback = new Fallback();
    /** 低置信 query 缓存 TTL（秒），默认 10 分钟。 */
    private long lowconfCacheTtlSeconds = 600;
    /** 低置信缓存开关（T2.7；默认开启，测试/排障可关）。 */
    private boolean lowconfCacheEnabled = true;

    @Getter
    @Setter
    public static class Rag {
        /** 检索 topK，默认 5。 */
        private int topK = 5;
        /** 相似度阈值，低于该值走低置信兜底，默认 0.5。 */
        private double similarityThreshold = 0.5;
        /** HNSW hnsw.ef_search 会话参数，默认 40。 */
        private int efSearch = 40;
    }

    @Getter
    @Setter
    public static class Chunk {
        /** 切分块大小（字符），默认 800。 */
        private int size = 800;
        /** 切分重叠（字符），默认 100。 */
        private int overlap = 100;
    }

    @Getter
    @Setter
    public static class Model {
        /** 答疑模型，默认 qwen-plus（qwen-max 经配置切换）。 */
        private String chat = "qwen-plus";
        /** Embedding 模型，默认 text-embedding-v3（1024 维）。 */
        private String embedding = "text-embedding-v3";
        /** 答疑温度，默认 0.2（Spec §8.2）；禁止硬编码。 */
        private double temperature = 0.2d;
        /**
         * 答疑 max_tokens，默认 800（Spec §8.2 可配）；禁止硬编码。
         *
         * <p>注意：T2.14 发现 spring-ai-alibaba 1.0.0-M6.1 的 {@code DashScopeChatOptions#getMaxTokens()}
         * 恒返回 null（上游缺陷，见 {@code ChatPromptBuilder} 类注释），因此该值当前不会进入 DashScope
         * 请求体；配置保留以便上游修复/升级后自动生效，业务代码仍不得硬编码 max_tokens。
         */
        private int maxTokens = 800;
    }

    @Getter
    @Setter
    public static class Fallback {
        /** 低置信兜底返回 FAQ 条数，默认 3（§11.8.1 limit 1–10）。 */
        private int faqLimit = 3;
    }
}
