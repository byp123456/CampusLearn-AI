package com.campuslearn.common.storage;

import java.io.InputStream;

/**
 * 对象存储抽象：便于单测 mock，生产实现为阿里云 OSS。
 */
public interface ObjectStorage {

    /**
     * 上传字节内容并返回可公开访问的 HTTPS URL（仅限图片/文档等小文件）。
     */
    String upload(String objectKey, byte[] content, String contentType);

    /**
     * 流式上传并返回可公开访问的 HTTPS URL。
     *
     * <p>MAJ-03：视频（≤100MB）必须走本方法，禁止先全量读入 {@code byte[]}；
     * 调用方负责关闭 {@code inputStream}，{@code contentLength} 用于 OSS 元数据与签名。
     */
    String upload(String objectKey, InputStream inputStream, long contentLength, String contentType);

    /**
     * 生成公开访问 URL（不发起网络请求）。
     */
    String publicUrl(String objectKey);
}
