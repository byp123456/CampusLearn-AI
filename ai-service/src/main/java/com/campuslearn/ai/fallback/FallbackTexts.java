package com.campuslearn.ai.fallback;

/**
 * 兜底文案（Spec §8.3 / §10 AC-M2-02：「未找到可靠内容，建议联系教师」）。
 *
 * <p>统一常量避免各分支文案漂移（评测集 N 集按该文案判定兜底正确性）。
 */
public final class FallbackTexts {

    /** 低置信且无 FAQ 时的通用文案（fallbackType=NONE）。 */
    public static final String NOT_FOUND = "未找到可靠内容，建议联系教师。";

    private FallbackTexts() {
    }
}
