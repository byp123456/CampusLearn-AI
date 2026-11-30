/**
 * 订单模块边界（AGENTS.md §3.1）。
 *
 * <p>允许：controller → service → mapper 单向依赖；事务只标在 service public 方法。
 * 禁止：其他模块直接注入本模块 mapper/entity；事务内调用远程/AI 接口。
 */
package com.campuslearn.order;
