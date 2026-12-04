/**
 * 推荐模块（M3，{@code docs/spec/M3-recommend.md}）。
 *
 * <p>职责：为登录用户生成可解释推荐（HOME/COURSE_DETAIL/LEARNING）+ 埋点幂等上报。
 *
 * <p>边界（AGENTS §3.1 / §6.3，D-M3-01）：
 * <ul>
 *   <li><b>只读</b>：只经 user/api（{@code UserProfileApi}）、course/api（{@code CourseRecommendApi}）、
 *       learning/api（{@code LearningProfileApi}/{@code LearningAccessApi}）读数据；
 *       禁止注入其它模块 Mapper/Entity，禁止跨模块 JOIN；</li>
 *   <li><b>不侵入学习主链路</b>：学习写操作不调用推荐；推荐只在读路径被调用；</li>
 *   <li><b>不写业务主数据</b>：只写本模块 {@code recommend_events} 埋点表；</li>
 *   <li><b>LLM 只做重排解释</b>：不进入召回主链路；主响应不等待 LLM（解释异步 + Redis 缓存，
 *       后台预算 3000ms + 独立熔断含慢调用阈值），失败只丢解释（不空推荐、不 5xx，REC-03）；</li>
 *   <li>分层：controller → service（接口 + Impl）→ mapper；打分/理由为纯函数
 *       {@link com.campuslearn.recommend.scorer.RecommendScorer}（可单测）。</li>
 * </ul>
 */
package com.campuslearn.recommend;
