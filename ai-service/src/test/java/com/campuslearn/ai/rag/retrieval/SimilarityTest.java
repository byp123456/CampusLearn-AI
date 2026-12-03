package com.campuslearn.ai.rag.retrieval;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.5/T2.6 相似度/置信度舍入单测（契约 §11.6：similarity 保留 4 位小数；
 * §6.1/§8.2：confidence=round(top1, 2)）。
 */
class SimilarityTest {

    @Test
    @DisplayName("similarity 保留 4 位小数（HALF_UP：0.12345 → 0.1235）")
    void roundSimilarityToFourDecimals() {
        assertEquals(0, new BigDecimal("0.1235").compareTo(Similarity.round4(0.12345d)));
        assertEquals(0, new BigDecimal("0.9999").compareTo(Similarity.round4(0.99994d)));
        assertEquals(0, new BigDecimal("0.0000").compareTo(Similarity.round4(0.00004d)));
        assertEquals(4, Similarity.round4(0.5d).scale());
    }

    @Test
    @DisplayName("相似度边界：完全相同 → 1.0000；无相关 → 0.0000（不出现 -0.0000）")
    void similarityBoundaries() {
        BigDecimal exact = Similarity.round4(1.0d);
        assertEquals(0, BigDecimal.ONE.compareTo(exact));
        assertEquals(4, exact.scale());

        BigDecimal zero = Similarity.round4(-0.000001d);
        assertEquals(0, BigDecimal.ZERO.compareTo(zero), "负零应规整为 0.0000，实际=" + zero);
        assertTrue(zero.signum() == 0);
    }

    @Test
    @DisplayName("confidence 保留 2 位小数（HALF_UP：0.876 → 0.88；0.5 → 0.50）")
    void roundConfidenceToTwoDecimals() {
        assertEquals(0, new BigDecimal("0.88").compareTo(Similarity.round2(0.876d)));
        assertEquals(0, new BigDecimal("0.50").compareTo(Similarity.round2(0.5d)));
        assertEquals(2, Similarity.round2(0.5d).scale());
        assertEquals(0, BigDecimal.ONE.compareTo(Similarity.round2(0.999d)));
    }
}
