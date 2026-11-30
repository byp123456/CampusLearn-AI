/**
 * 课程模块边界（AGENTS.md §3.1）。
 *
 * <p>允许：controller → service → mapper 单向依赖；模块间通过 service 接口调用。
 * 禁止：其他模块直接注入本模块 mapper/entity；controller 直接依赖 mapper。
 */
package com.campuslearn.course;
