package com.campuslearn.ai.internal.health;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * DashScope 健康探测：只检查 api-key 是否已配置，<b>不调用外网</b>（T2.1 要求）。
 *
 * <p>密钥值不入日志（RED-06）。
 */
@Component
public class DashScopeHealthProbe {

    private final String apiKey;

    public DashScopeHealthProbe(@Value("${spring.ai.dashscope.api-key:}") String apiKey) {
        this.apiKey = apiKey;
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }
}
