package com.campuslearn.common.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * 可信代理配置：默认不信任 X-Forwarded-For；仅在反向代理后部署时开启。
 */
@Configuration
public class RequestInfoConfig {

    public RequestInfoConfig(@Value("${app.network.trust-forwarded-for:false}") boolean trustForwardedFor) {
        RequestInfo.setTrustForwardedFor(trustForwardedFor);
    }
}
