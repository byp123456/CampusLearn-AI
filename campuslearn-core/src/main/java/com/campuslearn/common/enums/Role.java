package com.campuslearn.common.enums;

/**
 * 角色（Implements.md §1.4/§17.3）。GUEST 不落库，仅表示未登录访问者；INTERNAL 用于内部调用。
 */
public enum Role {
    GUEST,
    STUDENT,
    TEACHER,
    OPERATOR,
    ADMIN,
    INTERNAL
}
