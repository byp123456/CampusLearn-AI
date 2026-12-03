package com.campuslearn.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * ai-service 启动类（独立部署，端口 8081，无状态）。
 *
 * <p>边界（AGENTS.md §3.2 / RED-03）：本服务不连接业务 MySQL，不持有用户/课程/订单主数据；
 * 业务数据一律经内部签名接口从业务单体获取。
 */
@SpringBootApplication
@ConfigurationPropertiesScan("com.campuslearn.ai.config")
public class AiServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiServiceApplication.class, args);
    }
}
