package com.campuslearn.common.enums;

/**
 * AI 答疑兜底类型（Implements.md §6.1，M2 使用；M0/M1 仅定义契约枚举）。
 */
public enum FallbackType {
    NONE,
    FAQ,
    OLLAMA,
    HOT_COURSE,
    AI_BUSY
}
