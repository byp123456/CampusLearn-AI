package com.campuslearn.common.file.vo;

/**
 * 上传文件响应：URL 为 HTTPS 公开直链。
 */
public record FileVO(
        long fileId,
        String fileKey,
        String url,
        String originalName,
        String contentType,
        long sizeBytes,
        String bizType) {
}
