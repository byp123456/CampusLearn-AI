/**
 * 业务单体 ↔ ai-service 适配层（M2 AI 答疑，T2.3 内部签名客户端 + T2.9 公网答疑/降级）。
 *
 * <p>边界（{@code AGENTS.md} §3.1 / {@code docs/plan/M2-tdd.md} §1）：
 * <ul>
 *   <li>{@code client}：内部签名（{@code Implements.md} §2）与 {@code /internal/v1/**} 调用；</li>
 *   <li>{@code config}：{@code app.ai.*} 配置、RestClient/JDK HttpClient 超时与熔断装配；</li>
 *   <li>{@code dto}：内部接口 DTO + 公网请求 DTO（record + Jackson），字段对齐 {@code Implements.md} §11/§6.1；</li>
 *   <li>{@code vo}：公网响应 VO（§6.1，含降级 hotCourses）；</li>
 *   <li>{@code service}：答疑编排（限流、可访问课程 3003、事务外调用、AI_BUSY/热门课程降级）；</li>
 *   <li>{@code controller}：{@code POST /api/v1/ai/chat}，只做参数校验与路由；</li>
 *   <li>{@code exception}：内部调用错误映射（不透传内部错误码给前端）。</li>
 * </ul>
 *
 * <p>红线：不引入 OpenFeign/Nacos/Gateway（RED-01）；密钥只来自环境变量（RED-06）；
 * 远程调用不得在数据库事务内执行（AGENTS §5.1）；不在 {@code synchronized} 内做阻塞调用（RED-07）；
 * ai-service 故障时返回 200 + fallback 而非 5xx（AC-M2-08）。
 */
package com.campuslearn.ai;
