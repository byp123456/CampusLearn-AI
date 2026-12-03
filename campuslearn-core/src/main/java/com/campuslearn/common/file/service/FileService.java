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
import java.io.InputStream;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 文件上传服务（M1.6）：UUID 命名、父目录 yy/MM/dd、阿里云 OSS 公开读。
 *
 * <p>权限：头像任意登录用户；课程封面/课程预览文档/课程视频仅 TEACHER/OPERATOR/ADMIN。
 * 限制：图片 ≤5MB（jpg/jpeg/png/webp/gif），文档 ≤20MB（pdf/md/docx/pptx/txt），
 * 视频 ≤100MB（mp4/webm）。
 *
 * <p>BLK-02/MAJ-03：魔数校验只读取文件头 512 字节；视频通过输入流直接交给 OSS
 * （不再 {@code file.getBytes()} 全量缓冲 100MB）。
 */
@Service
public class FileService {

    public static final String BIZ_AVATAR = "AVATAR";
    public static final String BIZ_COURSE_COVER = "COURSE_COVER";
    public static final String BIZ_COURSE_DOC = "COURSE_DOC";
    public static final String BIZ_COURSE_VIDEO = "COURSE_VIDEO";

    private static final Set<String> IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp", "gif");
    private static final Set<String> DOCUMENT_EXTENSIONS = Set.of("pdf", "md", "markdown", "docx", "pptx", "txt");
    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "webm");

    /** WebM 的 EBML 文件头：1A 45 DF A3（BLK-02：必须是字节，不是 unicode 转义字符串）。 */
    private static final byte[] EBML_MAGIC = {(byte) 0x1A, (byte) 0x45, (byte) 0xDF, (byte) 0xA3};

    /** 魔数校验只需文件头（文本类 NUL 扫描上限也是 512）。 */
    private static final int MAGIC_HEADER_BYTES = 512;

    private final FileRecordMapper fileRecordMapper;
    private final ObjectStorage objectStorage;
    private final long imageMaxBytes;
    private final long documentMaxBytes;
    private final long videoMaxBytes;

    public FileService(FileRecordMapper fileRecordMapper, ObjectStorage objectStorage,
                       @Value("${app.upload.image-max-bytes:5242880}") long imageMaxBytes,
                       @Value("${app.upload.document-max-bytes:20971520}") long documentMaxBytes,
                       @Value("${app.upload.video-max-bytes:104857600}") long videoMaxBytes) {
        this.fileRecordMapper = fileRecordMapper;
        this.objectStorage = objectStorage;
        this.imageMaxBytes = imageMaxBytes;
        this.documentMaxBytes = documentMaxBytes;
        this.videoMaxBytes = videoMaxBytes;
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
        boolean video = BIZ_COURSE_VIDEO.equals(normalizedBiz);
        Set<String> allowed = image ? IMAGE_EXTENSIONS : (video ? VIDEO_EXTENSIONS : DOCUMENT_EXTENSIONS);
        if (!allowed.contains(extension)) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "不支持的文件类型：" + (extension.isEmpty() ? "(无扩展名)" : extension));
        }
        long limit = image ? imageMaxBytes : (video ? videoMaxBytes : documentMaxBytes);
        if (file.getSize() > limit) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "文件超过大小限制：" + (limit / 1024 / 1024) + "MB");
        }

        // 只读文件头做魔数校验（视频不整读；文本 NUL 扫描上限同为 512 字节）
        byte[] header = readHeader(file);
        String contentType = detectContentType(extension, header);

        String key = StorageKeyGenerator.generate(LocalDate.now(), extension);
        String url;
        try {
            if (video) {
                // 视频流式上传：重新打开输入流交给 OSS，禁止 file.getBytes() 全量缓冲（MAJ-03）
                try (InputStream inputStream = file.getInputStream()) {
                    url = objectStorage.upload(key, inputStream, file.getSize(), contentType);
                }
            } else {
                url = objectStorage.upload(key, file.getBytes(), contentType);
            }
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "读取上传文件失败");
        }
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
    }

    public FileRecord requireFile(long fileId) {
        FileRecord record = fileRecordMapper.selectById(fileId);
        if (record == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "文件不存在");
        }
        return record;
    }

    /**
     * 按公开 URL 反查文件元数据（M2 T2.11 RAG 入库：公网仅传 {@code fileUrl}，内部契约 §11.4 需 fileId）。
     *
     * <p>{@code files.url} 无唯一索引（同一文件可重复上传得到不同 key），按 {@code LIMIT 1} 取最新插入行；
     * 调用方负责校验 bizType/上传人归属。
     *
     * @return 文件元数据；URL 为空或未找到返回 null
     */
    public FileRecord findByUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        List<FileRecord> records = fileRecordMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<FileRecord>()
                        .eq(FileRecord::getUrl, url.trim())
                        .orderByDesc(FileRecord::getId)
                        .last("LIMIT 1"));
        return records.isEmpty() ? null : records.get(0);
    }

    private String normalizeBizType(String bizType) {
        if (bizType == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少 bizType");
        }
        String value = bizType.trim().toUpperCase(Locale.ROOT);
        if (!Set.of(BIZ_AVATAR, BIZ_COURSE_COVER, BIZ_COURSE_DOC, BIZ_COURSE_VIDEO).contains(value)) {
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
     * 读取文件头（最多 512 字节），用于魔数校验；不会把整个视频读入内存。
     */
    private byte[] readHeader(MultipartFile file) {
        try (InputStream inputStream = file.getInputStream()) {
            byte[] buffer = new byte[MAGIC_HEADER_BYTES];
            int read = 0;
            while (read < buffer.length) {
                int count = inputStream.read(buffer, read, buffer.length - read);
                if (count < 0) {
                    break;
                }
                read += count;
            }
            return read == buffer.length ? buffer : Arrays.copyOf(buffer, read);
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "读取上传文件失败");
        }
    }

    /**
     * 魔数校验：仅扩展名白名单不够，需校验真实文件头（S-03），返回可信 Content-Type。
     */
    private String detectContentType(String extension, byte[] header) {
        if (header == null || header.length == 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "上传文件为空");
        }
        return switch (extension) {
            case "png" -> imageType(header, new int[]{0x89, 0x50, 0x4E, 0x47}, "image/png");
            case "jpg", "jpeg" -> imageType(header, new int[]{0xFF, 0xD8, 0xFF}, "image/jpeg");
            case "gif" -> imageType(header, new int[]{0x47, 0x49, 0x46, 0x38}, "image/gif");
            case "webp" -> webpType(header);
            case "pdf" -> documentType(header, "%PDF", "application/pdf");
            case "docx" -> documentType(header, "PK\u0003\u0004", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            case "pptx" -> documentType(header, "PK\u0003\u0004", "application/vnd.openxmlformats-officedocument.presentationml.presentation");
            case "md", "markdown" -> textType(header, "text/markdown");
            case "txt" -> textType(header, "text/plain");
            case "mp4" -> mp4Type(header);
            case "webm" -> webmType(header);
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

    /** MP4：第 4–7 字节为 `ftyp`（box 长度在前 4 字节）。 */
    private String mp4Type(byte[] content) {
        if (content.length <= 8 || !startsWithAscii(content, 4, "ftyp")) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件内容与扩展名不符");
        }
        return "video/mp4";
    }

    /** WebM：EBML 文件头 1A 45 DF A3 按字节比较（BLK-02）。 */
    private String webmType(byte[] content) {
        if (!startsWithBytes(content, 0, EBML_MAGIC)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件内容与扩展名不符");
        }
        return "video/webm";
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

    private boolean startsWithBytes(byte[] content, int offset, byte[] magic) {
        if (content.length < offset + magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (content[offset + i] != magic[i]) {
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
