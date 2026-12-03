package com.campuslearn.ai.chat.citation;

import com.campuslearn.ai.rag.retrieval.RetrievedChunk;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 引用标记解析与强制校验（T2.6，Spec §8.2「引用强制」）。
 *
 * <p>格式：{@code [documentId#chunkNo]}（与 prompt 约定一致）；解析结果按答案中出现顺序去重；
 * 仅保留本次检索结果中真实存在的引用（模型幻觉文档/序号一律丢弃）——若最终无有效引用，
 * 服务层按兜底处理，**不返回无引用 answer**。
 */
@Component
public class CitationParser {

    /** 引用标记：{@code [documentId#chunkNo]}，数字 ID。 */
    public static final Pattern MARKER_PATTERN = Pattern.compile("\\[(\\d+)#(\\d+)]");

    /** 生成引用标记（prompt 组装与测试共用，保证格式唯一）。 */
    public static String formatMarker(long documentId, int chunkNo) {
        return "[" + documentId + "#" + chunkNo + "]";
    }

    /**
     * 解析答案中的引用标记。
     *
     * @return 按出现顺序去重的引用（无标记返回空列表）
     */
    public List<CitationKey> parse(String answer) {
        if (answer == null || answer.isEmpty()) {
            return List.of();
        }
        Map<CitationKey, Boolean> ordered = new LinkedHashMap<>();
        Matcher matcher = MARKER_PATTERN.matcher(answer);
        while (matcher.find()) {
            try {
                ordered.putIfAbsent(new CitationKey(
                        Long.parseLong(matcher.group(1)),
                        Integer.parseInt(matcher.group(2))), Boolean.TRUE);
            } catch (NumberFormatException e) {
                // 超长数字等非法标记：忽略，不视为有效引用（引用强制口径）
            }
        }
        return List.copyOf(ordered.keySet());
    }

    /**
     * 从检索结果中选出被答案真实引用的 chunk（按答案出现顺序去重）。
     *
     * @param chunks 本次检索命中的 chunk
     * @param answer 模型答案
     * @return 有效引用 chunk；无有效引用返回空列表（调用方必须兜底）
     */
    public List<RetrievedChunk> selectCitedChunks(List<RetrievedChunk> chunks, String answer) {
        List<CitationKey> keys = parse(answer);
        if (keys.isEmpty() || chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        Map<CitationKey, RetrievedChunk> byKey = new HashMap<>();
        for (RetrievedChunk chunk : chunks) {
            byKey.putIfAbsent(new CitationKey(chunk.documentId(), chunk.chunkNo()), chunk);
        }
        List<RetrievedChunk> cited = new ArrayList<>(keys.size());
        for (CitationKey key : keys) {
            RetrievedChunk chunk = byKey.get(key);
            if (chunk != null) {
                cited.add(chunk);
            }
        }
        return List.copyOf(cited);
    }

    /** 引用键：{@code documentId#chunkNo}。 */
    public record CitationKey(long documentId, int chunkNo) {
    }
}
