package com.campuslearn.common.util;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 标签归一化（Implements.md §1.10）：去空、trim、转小写、大小写不敏感去重，最多 10 个。
 */
public final class TagNormalizer {

    public static final int MAX_TAGS = 10;

    private TagNormalizer() {
    }

    /**
     * @return 归一化后的不可变列表；入参为 null 时返回 null
     * @throws BizException 1001 标签数量超限
     */
    public static List<String> normalize(List<String> tags) {
        if (tags == null) {
            return null;
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String tag : tags) {
            if (tag == null) {
                continue;
            }
            String value = tag.trim().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                normalized.add(value);
            }
        }
        if (normalized.size() > MAX_TAGS) {
            throw new BizException(ErrorCode.PARAM_INVALID, "标签最多 " + MAX_TAGS + " 个");
        }
        return List.copyOf(normalized);
    }

    /**
     * 统计并校验原始入参数量（用于请求体显式超过上限时提前失败）。
     */
    public static boolean isWithinLimit(List<String> tags) {
        return tags == null || tags.stream().filter(Objects::nonNull).count() <= MAX_TAGS;
    }
}
