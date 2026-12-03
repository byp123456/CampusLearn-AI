package com.campuslearn.ai.dependency;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * D-M2-09 / RED-01 验证：Spring AI Alibaba 传递的 Nacos 库必须被显式排除，classpath 不含 Nacos 类。
 *
 * <p>配套证据：{@code mvnw dependency:tree -Dincludes=com.alibaba.nacos,com.alibaba.cloud:spring-alibaba-nacos-config}
 * 输出为空（见 docs/evidence/self-M2-T2.1-T2.2.md）。
 * 同时断言 exclude 没有误伤 DashScope / pgvector 核心类。
 */
class NacosExclusionTest {

    @Test
    @DisplayName("classpath 不含 nacos-client（com.alibaba.nacos）")
    void nacosClientIsAbsent() {
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("com.alibaba.nacos.api.NacosFactory"));
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("com.alibaba.nacos.client.naming.NacosNamingService"));
        assertNull(getClass().getClassLoader().getResource("META-INF/maven/com.alibaba.nacos/"),
                "classpath 不应存在 com.alibaba.nacos 依赖的 Maven 元数据");
    }

    @Test
    @DisplayName("classpath 不含 spring-alibaba-nacos-config（com.alibaba.cloud.nacos）")
    void nacosConfigStarterIsAbsent() {
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("com.alibaba.cloud.nacos.NacosConfigProperties"));
        assertNull(getClass().getClassLoader()
                        .getResource("META-INF/maven/com.alibaba.cloud/spring-alibaba-nacos-config/pom.properties"),
                "classpath 不应存在 spring-alibaba-nacos-config 依赖");
    }

    @Test
    @DisplayName("exclude 未误伤 DashScope 与 Spring AI pgvector 核心类")
    void dashscopeAndPgVectorCoreClassesPresent() throws Exception {
        assertNotNull(Class.forName("com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel"));
        assertNotNull(Class.forName("com.alibaba.cloud.ai.dashscope.embedding.DashScopeEmbeddingModel"));
        assertNotNull(Class.forName("org.springframework.ai.vectorstore.pgvector.PgVectorStore"));
        assertNotNull(Class.forName("org.springframework.ai.embedding.EmbeddingModel"));
    }
}
