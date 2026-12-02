package com.campuslearn.config;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;

/**
 * 单元测试辅助：为 MyBatis-Plus 的 Lambda 条件注册实体元数据。
 *
 * <p>纯 Mockito 单测没有 MyBatis 上下文，直接断言 {@code LambdaQueryWrapper.getSqlSegment()}
 * 会抛「can not find lambda cache」；在测试类 {@code @BeforeAll} 调用本方法注册即可。
 */
public final class MybatisTestSupport {

    private MybatisTestSupport() {
    }

    public static void initTableInfo(Class<?> entityClass) {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace(entityClass.getName());
        TableInfoHelper.initTableInfo(assistant, entityClass);
    }
}
