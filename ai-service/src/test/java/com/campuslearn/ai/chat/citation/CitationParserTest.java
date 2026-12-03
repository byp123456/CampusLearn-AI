package com.campuslearn.ai.chat.citation;

import com.campuslearn.ai.rag.retrieval.RetrievedChunk;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.6 引用解析单测（Spec §8.2「引用强制」）：合法/无标记/多个/重复/非法格式；
 * citations 按 answer 中出现顺序去重，且只保留检索 chunks 中真实存在的引用。
 */
class CitationParserTest {

    private final CitationParser parser = new CitationParser();

    @Test
    @DisplayName("解析单个/多个合法标记，按出现顺序返回")
    void parsesMultipleMarkersInOrder() {
        List<CitationParser.CitationKey> keys = parser.parse(
                "第一点 [90002#3]。第二点 [90001#0]。第三点 [90002#3]。");
        assertEquals(List.of(
                new CitationParser.CitationKey(90002L, 3),
                new CitationParser.CitationKey(90001L, 0)), keys);
    }

    @Test
    @DisplayName("无标记/空文本 → 空列表（触发兜底，不返回无引用 answer）")
    void noMarkerReturnsEmpty() {
        assertTrue(parser.parse(null).isEmpty());
        assertTrue(parser.parse("").isEmpty());
        assertTrue(parser.parse("这段答案没有任何引用标记。").isEmpty());
    }

    @Test
    @DisplayName("非法格式忽略（非数字/多 #/缺序号/空括号）")
    void invalidMarkersIgnored() {
        assertTrue(parser.parse("[abc#1] [1#2#3] [1#] [#0] [] [1#x]").isEmpty());
    }

    @Test
    @DisplayName("formatMarker 与解析互逆：[documentId#chunkNo]")
    void formatMarkerRoundTrip() {
        String marker = CitationParser.formatMarker(90001L, 0);
        assertEquals("[90001#0]", marker);
        assertEquals(List.of(new CitationParser.CitationKey(90001L, 0)), parser.parse("见 " + marker + "。"));
    }

    @Test
    @DisplayName("selectCitedChunks：按 answer 出现顺序去重，只保留命中检索结果的引用")
    void selectsCitedChunksInAnswerOrderDeduplicated() {
        RetrievedChunk chunk0 = new RetrievedChunk(10L, 90001L, 20001L, "文档", 0, "内容0", 0.9d);
        RetrievedChunk chunk1 = new RetrievedChunk(11L, 90001L, 20001L, "文档", 1, "内容1", 0.8d);
        RetrievedChunk chunk2 = new RetrievedChunk(12L, 90002L, 20001L, "文档二", 0, "内容2", 0.7d);
        List<RetrievedChunk> chunks = List.of(chunk0, chunk1, chunk2);

        List<RetrievedChunk> cited = parser.selectCitedChunks(chunks,
                "先 [90001#1]，再 [90001#0]，重复 [90001#1]，幻觉 [88888#9]。");

        assertEquals(List.of(chunk1, chunk0), cited, "引用顺序按 answer 首次出现，幻觉引用被丢弃");
    }

    @Test
    @DisplayName("selectCitedChunks：无标记/空 chunks → 空（服务层据此兜底）")
    void selectsNothingWithoutValidMarker() {
        RetrievedChunk chunk = new RetrievedChunk(10L, 90001L, 20001L, "文档", 0, "内容", 0.9d);
        assertTrue(parser.selectCitedChunks(List.of(chunk), "无引用答案").isEmpty());
        assertTrue(parser.selectCitedChunks(List.of(), "[90001#0]").isEmpty());
    }
}
