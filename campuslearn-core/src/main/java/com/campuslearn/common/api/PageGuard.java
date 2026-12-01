package com.campuslearn.common.api;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;

/**
 * 分页守门（Implements.md §1.5）：page ≥1、1 ≤ pageSize ≤100、page*pageSize ≤10000，违规 1002。
 */
public final class PageGuard {

    public static final int MAX_PAGE_SIZE = 100;
    public static final long MAX_OFFSET = 10_000L;

    private PageGuard() {
    }

    public static void validate(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new BizException(ErrorCode.PAGINATION_INVALID,
                    "分页参数非法：page≥1，1≤pageSize≤" + MAX_PAGE_SIZE);
        }
        if ((long) page * pageSize > MAX_OFFSET) {
            throw new BizException(ErrorCode.PAGINATION_INVALID, "深翻页超出上限，请缩小范围或增加筛选条件");
        }
    }
}
