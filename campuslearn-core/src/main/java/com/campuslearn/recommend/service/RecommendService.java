package com.campuslearn.recommend.service;

import com.campuslearn.recommend.dto.RecommendQuery;
import com.campuslearn.recommend.vo.RecommendResponseVO;

/**
 * 推荐读路径编排（M3 T3.4，{@code Implements.md} v1.5.2 §7.1 / REC-01~03）。
 *
 * <p>边界（AGENTS §3.1 / §6.3）：
 * <ul>
 *   <li>只读：画像经 {@link com.campuslearn.learning.api.LearningProfileApi}、权益经
 *       {@link com.campuslearn.learning.api.LearningAccessApi}、课程经
 *       {@link com.campuslearn.course.api.CourseRecommendApi}、用户标签经
 *       {@link com.campuslearn.user.api.UserProfileApi}；不写学习/订单数据；</li>
 *   <li>不侵入学习主链路；<b>主响应不等待 LLM</b>：LLM 只做 Top-5 重排解释，
 *       经 Redis 解释缓存异步生成（首次 explainAvailable=false，后续命中 true），失败只丢解释
 *       （不空推荐/不 5xx/不阻塞）；</li>
 *   <li>本服务<b>不开事务</b>：异步 AI 调用在事务外（AGENTS §5.1）。</li>
 * </ul>
 */
public interface RecommendService {

    /**
     * 生成推荐列表。
     *
     * @param query 场景/课程/条数（Controller 已完成基础参数校验）
     * @return §7.1 结构；有候选时 items 非空；无候选时 fallback=true；
     *         解释未就绪/失败时 explainAvailable=false（fallback 不因此变 true）
     * @throws com.campuslearn.common.exception.BizException 1001（scene/courseId/limit 非法）、
     *         2001（未登录，由安全链/CurrentUser 抛出）
     */
    RecommendResponseVO recommend(RecommendQuery query);
}
