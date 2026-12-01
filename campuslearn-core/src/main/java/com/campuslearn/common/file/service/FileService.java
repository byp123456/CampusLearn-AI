package com.campuslearn.common.file.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.file.entity.FileRecord;
import com.campuslearn.common.file.mapper.FileRecordMapper;
import com.campuslearn.common.file.vo.FileVO;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.storage.ObjectStorage;
import com.campuslearn.common.storage.StorageKeyGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;

/**
 * 文件上传服务（M1.6）：UUID 命名、父目录 yy/MM/dd、阿里云 OSS 公开读。
 *
 * <p>权限：头像任意登录用户；课程封面/课程预览文档仅 TEACHER/OPERATOR/ADMIN。
 * 限制：图片 ≤5MB（jpg/jpeg/png/webp/gif），文档 ≤20MB（pdf/md/docx/pptx/txt）。
 */
@Service
public class FileService {

    public static final String BIZ_AVATAR = "AVATAR";
    public static final String BIZ_COURSE_COVER = "COURSE_COVER";
    public static final String BIZ_COURSE_DOC = "COURSE_DOC";

    private static final Set<String> IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp", "gif");
    private static final Set<String> DOCUMENT_EXTENSIONS = Set.of("pdf", "md", "markdown", "docx", "pptx", "txt");

    private final FileRecordMapper fileRecordMapper;
    private final ObjectStorage objectStorage;
    private final long imageMaxBytes;
    private final long documentMaxBytes;

    public FileService(FileRecordMapper fileRecordMapper, ObjectStorage objectStorage,
                       @Value("${app.upload.image-max-bytes:5242880}") long imageMaxBytes,
                       @Value("${app.upload.document-max-bytes:20971520}") long documentMaxBytes) {
        this.fileRecordMapper = fileRecordMapper;
        this.objectStorage = objectStorage;
        this.imageMaxBytes = imageMaxBytes;
        this.documentMaxBytes = documentMaxBytes;
    }

    public FileVO upload(MultipartFile file, String bizType) {
        UserPrincipal user = CurrentUser.get();
        String normalizedBiz = normalizeBizType(bizType);
        assertRoleAllowed(normalizedBiz, user.role());
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "上传文件为空");
        }
        String extension = extensionOf(file.getOriginalFilename());
        boolean image = BIZ_AVATAR.equals(normalizedBiz) || BIZ_COURSE_COVER.equals(normalizedBiz);
        Set<String> allowed = image ? IMAGE_EXTENSIONS : DOCUMENT_EXTENSIONS;
        if (!allowed.contains(extension)) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "不支持的文件类型：" + (extension.isEmpty() ? "(无扩展名)" : extension));
        }
        long limit = image ? imageMaxBytes : documentMaxBytes;
        if (file.getSize() > limit) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "文件超过大小限制：" + (limit / 1024 / 1024) + "MB");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "读取上传文件失败");
        }
        String contentType = detectContentType(extension, content);
        try {
            String key = StorageKeyGenerator.generate(LocalDate.now(), extension);
            String url = objectStorage.upload(key, content, contentType);
            FileRecord record = new FileRecord();
            record.setFileKey(key);
            record.setUrl(url);
            record.setOriginalName(file.getOriginalFilename() == null ? "file" : file.getOriginalFilename());
            record.setContentType(contentType);
            record.setSizeBytes(file.getSize());
            record.setBizType(normalizedBiz);
            record.setUploaderId(user.userId());
            fileRecordMapper.insert(record);
            return new FileVO(record.getId(), key, url, record.getOriginalName(), contentType, file.getSize(),
                    normalizedBiz);
        } catch (RuntimeException e) {
            throw e;
        }
    }

    public FileRecord requireFile(long fileId) {
        FileRecord record = fileRecordMapper.selectById(fileId);
        if (record == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "文件不存在");
        }
        return record;
    }

    private String normalizeBizType(String bizType) {
        if (bizType == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少 bizType");
        }
        String value = bizType.trim().toUpperCase(Locale.ROOT);
        if (!Set.of(BIZ_AVATAR, BIZ_COURSE_COVER, BIZ_COURSE_DOC).contains(value)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "非法的 bizType：" + bizType);
        }
        return value;
    }

    private void assertRoleAllowed(String bizType, Role role) {
        if (BIZ_AVATAR.equals(bizType)) {
            return;
        }
        if (role != Role.TEACHER && role != Role.OPERATOR && role != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅教师/运营/管理员可上传课程文件");
        }
    }

    /**
     * 魔数校验：仅扩展名白名单不够，需校验真实文件头（S-03），返回可信 Content-Type。
     */
    private String detectContentType(String extension, byte[] content) {
        if (content == null || content.length == 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "上传文件为空");
        }
        return switch (extension) {
            case "png" -> imageType(content, new int[]{0x89, 0x50, 0x4E, 0x47}, "image/png");
            case "jpg", "jpeg" -> imageType(content, new int[]{0xFF, 0xD8, 0xFF}, "image/jpeg");
            case "gif" -> imageType(content, new int[]{0x47, 0x49, 0x46, 0x38}, "image/gif");
            case "webp" -> webpType(content);
            case "pdf" -> documentType(content, "%PDF", "application/pdf");
            case "docx" -> documentType(content, "PK\u0003\u0004", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            case "pptx" -> documentType(content, "PK\u0003\u0004", "application/vnd.openxmlformats-officedocument.presentationml.presentation");
            case "md", "markdown" -> textType(content, "text/markdown");
            case "txt" -> textType(content, "text/plain");
            default -> throw new BizException(ErrorCode.PARAM_INVALID, "不支持的文件类型");
        };
    }

    private String imageType(byte[] content, int[] magic, String contentType) {
        if (content.length < magic.length) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件内容与扩展名不符");
        }
        for (int i = 0; i < magic.length; i++) {
            if ((content[i] & 0xFF) != magic[i]) {
                throw new BizException(ErrorCode.PARAM_INVALID, "文件内容与扩展名不符");
            }
        }
        return contentType;
    }

    private String webpType(byte[] content) {
        if (content.length < 12 || !startsWithAscii(content, 0, "RIFF") || !startsWithAscii(content, 8, "WEBP")) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件内容与扩展名不符");
        }
        return "image/webp";
    }

    private String documentType(byte[] content, String magic, String contentType) {
        if (!startsWithAscii(content, 0, magic)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件内容与扩展名不符");
        }
        return contentType;
    }

    private String textType(byte[] content, String contentType) {
        for (int i = 0; i < Math.min(content.length, 512); i++) {
            if (content[i] == 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "文件内容与扩展名不符");
            }
        }
        return contentType;
    }

    private boolean startsWithAscii(byte[] content, int offset, String prefix) {
        if (content.length < offset + prefix.length()) {
            return false;
        }
        for (int i = 0; i < prefix.length(); i++) {
            if (content[offset + i] != (byte) prefix.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        return dot < 0 || dot == filename.length() - 1
                ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}

