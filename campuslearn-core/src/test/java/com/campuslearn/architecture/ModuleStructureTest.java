package com.campuslearn.architecture;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 模块骨架必须存在边界说明（package-info.java），防止后续阶段新增模块时遗漏约束文档。
 */
class ModuleStructureTest {

    private static final List<String> MODULES = List.of("user", "course", "order", "common", "config");

    @Test
    void everyModulePackageShouldDocumentItsBoundary() {
        for (String module : MODULES) {
            Path packageInfo = Path.of("src", "main", "java", "com", "campuslearn", module, "package-info.java");
            assertThat(Files.exists(packageInfo))
                    .as("module %s must document its boundary in package-info.java", module)
                    .isTrue();
        }
    }
}
