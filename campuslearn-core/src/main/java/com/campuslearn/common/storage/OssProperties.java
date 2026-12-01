package com.campuslearn.common.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 阿里云 OSS 配置（密钥仅来自环境变量，RED-06；Bucket 全部公开读）。
 */
@ConfigurationProperties(prefix = "app.oss")
public record OssProperties(
        String endpoint,
        String bucket,
        String accessKeyId,
        String accessKeySecret,
        String publicDomain) {

    public boolean configured() {
        return notBlank(endpoint) && notBlank(bucket) && notBlank(accessKeyId) && notBlank(accessKeySecret);
    }

    public String resolvedPublicDomain() {
        return notBlank(publicDomain) ? publicDomain : bucket + "." + endpoint;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
