package com.campuslearn.common.storage;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.model.ObjectMetadata;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

/**
 * 阿里云 OSS 实现：Endpoint/Bucket 固定为项目配置，AccessKey 来自环境变量。
 *
 * <p>对象路径由调用方生成（yy/MM/dd/uuid.ext）；Bucket 公共读，URL 直出 HTTPS。
 * 视频等大文件走 {@link #upload(String, InputStream, long, String)} 流式上传（MAJ-03），
 * 不把 100MB 内容读入内存。
 */
@Component
public class AliyunOssStorage implements ObjectStorage {

    private final OssProperties properties;
    private volatile OSS client;

    public AliyunOssStorage(OssProperties properties) {
        this.properties = properties;
    }

    @Override
    public String upload(String objectKey, byte[] content, String contentType) {
        return upload(objectKey, new ByteArrayInputStream(content), content.length, contentType);
    }

    @Override
    public String upload(String objectKey, InputStream inputStream, long contentLength, String contentType) {
        if (!properties.configured()) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "对象存储未配置（缺少 OSS 环境变量）");
        }
        try {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentLength(contentLength);
            metadata.setContentType(contentType);
            metadata.setCacheControl("public, max-age=31536000");
            client().putObject(properties.bucket(), objectKey, inputStream, metadata);
            return publicUrl(objectKey);
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件上传失败，请稍后重试");
        }
    }

    @Override
    public String publicUrl(String objectKey) {
        return "https://" + properties.resolvedPublicDomain() + "/" + objectKey;
    }

    private OSS client() {
        OSS current = client;
        if (current == null) {
            synchronized (this) {
                if (client == null) {
                    client = new OSSClientBuilder().build(properties.endpoint(),
                            properties.accessKeyId(), properties.accessKeySecret());
                }
                current = client;
            }
        }
        return current;
    }
}
