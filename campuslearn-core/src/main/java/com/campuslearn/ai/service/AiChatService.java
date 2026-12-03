package com.campuslearn.ai.service;

import com.campuslearn.ai.dto.AiChatRequest;
import com.campuslearn.ai.vo.AiChatResponseVO;

/**
 * 公网 AI 答疑编排（M2 T2.9，{@code Implements.md} v1.4 §6.1 / §11.1）。
 *
 * <p>职责边界（AGENTS §3.1）：
 * <ul>
 *   <li>鉴权由安全链完成，本服务只读取 {@link com.campuslearn.common.security.CurrentUser}；</li>
 *   <li>限流（§1.7）、可访问课程校验（3003）、内部签名调用（事务外）与降级（AI_BUSY/热门课程）；</li>
 *   <li><b>不得开启事务</b>：远程调用在事务外执行（AGENTS §5.1 / RED-07）。</li>
 * </ul>
 */
public interface AiChatService {

    /**
     * 非流式答疑（P0）。
     *
     * @param request 已通过 Bean Validation 的公网请求
     * @return §6.1 data 结构；ai-service 不可达/超时/7002/7003/熔断时返回
     *         {@code fallback=true, fallbackType=AI_BUSY} 的热门课程降级，不抛 5xx
     * @throws com.campuslearn.common.exception.BizException 1001（stream=true）、
     *         3003（未开通/无可访问课程）、6001（限流，经 RateLimitExceededException 映射）
     */
    AiChatResponseVO chat(AiChatRequest request);
}
