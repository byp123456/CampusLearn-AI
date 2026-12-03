package com.campuslearn.ai.support;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptionsBuilder;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 可替换的确定性 Fake {@link EmbeddingModel}（T2.4 测试要求：不调用外网、1024 维）。
 *
 * <p>能力：
 * <ul>
 *   <li>按文本 sha256 种子生成确定性单位向量（同文本同向量，默认 1024 维）；</li>
 *   <li>统计 {@code call} 次数、embedding 文本条数与每批条数，用于断言“批量 ≤10”
 *       “幂等不重复执行”“失败重试 2 次”；</li>
 *   <li>可注入失败：{@link #failAlways(boolean)}、{@link #failWhenTextContains(String)}、
 *       {@link #failNextCalls(int)}（先失败 N 次后成功）；{@link #wrongDimensions(boolean)}
 *       返回 512 维用于维度校验分支。</li>
 * </ul>
 */
public class TestEmbeddingModel implements EmbeddingModel {

    /** 生产 embedding 维度（与 rag_chunks.embedding vector(1024) 对齐）。 */
    public static final int DIMENSIONS = 1024;

    private final AtomicInteger callCount = new AtomicInteger();
    private final AtomicInteger embeddedTextCount = new AtomicInteger();
    private final AtomicInteger remainingFailures = new AtomicInteger();
    private final List<Integer> batchSizes = new CopyOnWriteArrayList<>();
    private volatile boolean failAlways = false;
    private volatile boolean wrongDimensions = false;
    private volatile String failWhenTextContains = null;

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        callCount.incrementAndGet();
        List<String> texts = request.getInstructions() == null ? List.of() : request.getInstructions();
        batchSizes.add(texts.size());
        if (failAlways) {
            throw new IllegalStateException("fake embedding failure (always)");
        }
        if (drainOneFailure()) {
            throw new IllegalStateException("fake embedding failure (transient)");
        }
        String marker = failWhenTextContains;
        if (marker != null) {
            for (String text : texts) {
                if (text != null && text.contains(marker)) {
                    throw new IllegalStateException("fake embedding failure (marker)");
                }
            }
        }
        List<Embedding> results = new ArrayList<>(texts.size());
        for (int i = 0; i < texts.size(); i++) {
            results.add(new Embedding(deterministicVector(texts.get(i), wrongDimensions), i));
        }
        embeddedTextCount.addAndGet(texts.size());
        return new EmbeddingResponse(results);
    }

    @Override
    public float[] embed(Document document) {
        return call(new EmbeddingRequest(List.of(document.getText()),
                EmbeddingOptionsBuilder.builder().build())).getResults().get(0).getOutput();
    }

    public void failAlways(boolean value) {
        this.failAlways = value;
    }

    public void failWhenTextContains(String marker) {
        this.failWhenTextContains = marker;
    }

    /** 接下来 N 次调用失败（用于验证重试后成功）。 */
    public void failNextCalls(int failures) {
        this.remainingFailures.set(Math.max(0, failures));
    }

    public void wrongDimensions(boolean value) {
        this.wrongDimensions = value;
    }

    public int callCount() {
        return callCount.get();
    }

    public int embeddedTextCount() {
        return embeddedTextCount.get();
    }

    public List<Integer> batchSizes() {
        return List.copyOf(batchSizes);
    }

    public void resetCounters() {
        callCount.set(0);
        embeddedTextCount.set(0);
        remainingFailures.set(0);
        batchSizes.clear();
        wrongDimensions = false;
    }

    /** 确定性单位向量（sha256 → LCG，L2 归一化，便于后续余弦相似度使用）。 */
    public static float[] deterministicVector(String text) {
        return deterministicVector(text, false);
    }

    private static float[] deterministicVector(String text, boolean wrongDimensions) {
        byte[] digest = sha256(text == null ? "" : text);
        long seed = 0;
        for (int i = 0; i < 8; i++) {
            seed = (seed << 8) | (digest[i] & 0xFFL);
        }
        Random random = new Random(seed);
        int dimensions = wrongDimensions ? DIMENSIONS / 2 : DIMENSIONS;
        float[] vector = new float[dimensions];
        double norm = 0;
        for (int i = 0; i < vector.length; i++) {
            vector[i] = random.nextFloat() * 2f - 1f;
            norm += vector[i] * vector[i];
        }
        double sqrt = Math.sqrt(norm);
        if (sqrt > 0) {
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) (vector[i] / sqrt);
            }
        }
        return vector;
    }

    private boolean drainOneFailure() {
        while (true) {
            int current = remainingFailures.get();
            if (current <= 0) {
                return false;
            }
            if (remainingFailures.compareAndSet(current, current - 1)) {
                return true;
            }
        }
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
