package com.campuslearn.contract;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OpenAPI 一致性测试（T1.23）：`docs/openapi/v1.yaml` 必须覆盖全部 /api/v1 路由（方法+路径），
 * 且 yaml 中声明的每个 /api/v1 路由都必须真实存在。
 */
@SpringBootTest
@ActiveProfiles("test")
class OpenApiConsistencyTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    @SuppressWarnings("unchecked")
    void yamlShouldMatchControllerMappings() throws Exception {
        Path yamlPath = Path.of("..", "docs", "openapi", "v1.yaml");
        assertThat(Files.exists(yamlPath)).as("docs/openapi/v1.yaml 必须存在").isTrue();
        Map<String, Object> root;
        try (InputStream input = Files.newInputStream(yamlPath)) {
            root = new Yaml().load(input);
        }
        Map<String, Map<String, Object>> paths = (Map<String, Map<String, Object>>) root.get("paths");
        assertThat(paths).isNotEmpty();

        Set<String> documented = new HashSet<>();
        paths.forEach((path, operations) -> operations.keySet().stream()
                .filter(method -> List.of("get", "post", "put", "patch", "delete", "head", "options")
                        .contains(method.toLowerCase(Locale.ROOT)))
                .forEach(method -> documented.add(method.toUpperCase(Locale.ROOT) + " " + path)));

        RequestMappingHandlerMapping handlerMapping = applicationContext.getBean(
                "requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        Set<String> actual = new HashSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
            for (String pattern : entry.getKey().getPatternValues()) {
                if (!pattern.startsWith("/api/v1/")) {
                    continue;
                }
                var methods = entry.getKey().getMethodsCondition().getMethods();
                if (methods.isEmpty()) {
                    actual.add("GET " + pattern);
                } else {
                    methods.forEach(method -> actual.add(method.name() + " " + pattern));
                }
            }
        }

        Set<String> undocumented = new HashSet<>(actual);
        undocumented.removeAll(documented);
        Set<String> stale = new HashSet<>(documented);
        stale.removeAll(actual);
        // 仅 local profile 注册的模拟支付接口在 test profile 不存在，不属于契约漂移
        stale.remove("POST /api/v1/orders/{orderId}/mock-pay");

        assertThat(undocumented).as("存在未写入 OpenAPI 的接口").isEmpty();
        assertThat(stale).as("OpenAPI 声明了不存在的接口").isEmpty();
    }
}


