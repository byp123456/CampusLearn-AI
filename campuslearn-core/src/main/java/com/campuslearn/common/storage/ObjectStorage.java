package com.campuslearn.common.storage;

/**
 * 对象存储抽象：便于单测 mock，生产实现为阿里云 OSS。
 */
public interface ObjectStorage {

    /**
     * 上传字节内容并返回可公开访问的 HTTPS URL。
     */
    String upload(String objectKey, byte[] content, String contentType);

    /**
     * 生成公开访问 URL（不发起网络请求）。
     */
    String publicUrl(String objectKey);
}
