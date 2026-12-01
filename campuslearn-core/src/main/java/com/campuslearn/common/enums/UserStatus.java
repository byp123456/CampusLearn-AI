package com.campuslearn.common.enums;

/**
 * 用户状态：ACTIVE → FROZEN → ACTIVE；ACTIVE/FROZEN → CANCELLED（终态）。
 */
public enum UserStatus {
    ACTIVE,
    FROZEN,
    CANCELLED
}
