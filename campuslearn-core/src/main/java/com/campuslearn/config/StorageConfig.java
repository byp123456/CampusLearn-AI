package com.campuslearn.config;

import com.campuslearn.common.storage.OssProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 对象存储配置注册。
 */
@Configuration
@EnableConfigurationProperties(OssProperties.class)
public class StorageConfig {
}
