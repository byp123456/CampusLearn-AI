package com.campuslearn.common.file.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.file.entity.FileRecord;
import com.campuslearn.common.file.mapper.FileRecordMapper;
import com.campuslearn.common.file.vo.FileVO;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.storage.ObjectStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileServiceTest {

    /** WebM 的 EBML 头（1A 45 DF A3）+ 任意 EBML 内容。 */
    private static final byte[] WEBM_CONTENT = {
            (byte) 0x1A, (byte) 0x45, (byte) 0xDF, (byte) 0xA3,
            0x42, (byte) 0x82, (byte) 0x81, 0x01
    };
    private static final byte[] MP4_CONTENT = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};

    @Mock
    private FileRecordMapper fileRecordMapper;
    @Mock
    private ObjectStorage objectStorage;

    private FileService fileService;

    @BeforeEach
    void setUp() {
        fileService = new FileService(fileRecordMapper, objectStorage, 10, 20, 30);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldUploadImageWithUuidKeyAndDatePath() {
        authenticate(10001L, Role.STUDENT);
        when(objectStorage.upload(anyString(), any(byte[].class), anyString()))
                .thenReturn("https://cdn/26/12/01/a.png");
        when(fileRecordMapper.insert(any(FileRecord.class))).thenAnswer(invocation -> {
            invocation.<FileRecord>getArgument(0).setId(9L);
            return 1;
        });

        FileVO vo = fileService.upload(new MockMultipartFile("file", "avatar.PNG", "image/png",
                        new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A}),
                "AVATAR");

        assertThat(vo.url()).isEqualTo("https://cdn/26/12/01/a.png");
        assertThat(vo.bizType()).isEqualTo("AVATAR");
        ArgumentCaptor<FileRecord> captor = ArgumentCaptor.forClass(FileRecord.class);
        verify(fileRecordMapper).insert(captor.capture());
        assertThat(captor.getValue().getFileKey()).matches("^\\d{2}/\\d{2}/\\d{2}/[0-9a-f]{32}\\.png$");
        assertThat(captor.getValue().getUploaderId()).isEqualTo(10001L);
    }

    @Test
    void teacherShouldUploadVideoWithMp4Magic() {
        authenticate(20001L, Role.TEACHER);
        when(objectStorage.upload(anyString(), any(InputStream.class), anyLong(), anyString()))
                .thenReturn("https://cdn/26/12/01/v.mp4");
        when(fileRecordMapper.insert(any(FileRecord.class))).thenAnswer(invocation -> {
            invocation.<FileRecord>getArgument(0).setId(10L);
            return 1;
        });

        FileVO vo = fileService.upload(new MockMultipartFile("file", "lesson.mp4", "video/mp4", MP4_CONTENT),
                "COURSE_VIDEO");

        assertThat(vo.bizType()).isEqualTo("COURSE_VIDEO");
        assertThat(vo.url()).isEqualTo("https://cdn/26/12/01/v.mp4");
        assertThat(vo.contentType()).isEqualTo("video/mp4");
        // MAJ-03：视频必须流式上传（带 contentLength），不得走 byte[] 全量缓冲
        verify(objectStorage).upload(anyString(), any(InputStream.class), eq((long) MP4_CONTENT.length),
                eq("video/mp4"));
        verify(objectStorage, never()).upload(anyString(), any(byte[].class), anyString());
    }

    @Test
    void teacherShouldUploadWebmWithEbmlMagic() {
        authenticate(20001L, Role.TEACHER);
        when(objectStorage.upload(anyString(), any(InputStream.class), anyLong(), anyString()))
                .thenReturn("https://cdn/26/12/01/v.webm");
        when(fileRecordMapper.insert(any(FileRecord.class))).thenAnswer(invocation -> {
            invocation.<FileRecord>getArgument(0).setId(11L);
            return 1;
        });

        FileVO vo = fileService.upload(new MockMultipartFile("file", "lesson.webm", "video/webm", WEBM_CONTENT),
                "COURSE_VIDEO");

        assertThat(vo.url()).isEqualTo("https://cdn/26/12/01/v.webm");
        assertThat(vo.contentType()).isEqualTo("video/webm");
        verify(objectStorage).upload(anyString(), any(InputStream.class), eq((long) WEBM_CONTENT.length),
                eq("video/webm"));
    }

    @Test
    void webmWithRiffWebpContentShouldBeRejected() {
        authenticate(20001L, Role.TEACHER);
        byte[] riffWebp = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'};

        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "fake.webm", "video/webm", riffWebp), "COURSE_VIDEO"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
        verify(objectStorage, never()).upload(anyString(), any(InputStream.class), anyLong(), anyString());
    }

    @Test
    void webmWithRandomBytesShouldBeRejected() {
        authenticate(20001L, Role.TEACHER);

        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "fake.webm", "video/webm", "not-a-webm-at-all".getBytes()),
                "COURSE_VIDEO"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
        verify(objectStorage, never()).upload(anyString(), any(InputStream.class), anyLong(), anyString());
    }

    @Test
    void videoMagicNotMatchingExtensionShouldBeRejected() {
        authenticate(20001L, Role.TEACHER);

        // 扩展名 webm 但内容为 mp4 → 拒绝
        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "mismatch.webm", "video/webm", MP4_CONTENT), "COURSE_VIDEO"))
                .isInstanceOf(BizException.class);
        // 扩展名 mp4 但内容为 webm → 拒绝
        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "mismatch.mp4", "video/mp4", WEBM_CONTENT), "COURSE_VIDEO"))
                .isInstanceOf(BizException.class);
        verify(objectStorage, never()).upload(anyString(), any(InputStream.class), anyLong(), anyString());
    }

    @Test
    void shouldRejectOversizedVideoBeforeStreaming() {
        authenticate(20001L, Role.TEACHER);
        byte[] oversized = new byte[31];
        System.arraycopy(WEBM_CONTENT, 0, oversized, 0, WEBM_CONTENT.length);

        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "big.webm", "video/webm", oversized), "COURSE_VIDEO"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
        verify(objectStorage, never()).upload(anyString(), any(InputStream.class), anyLong(), anyString());
    }

    @Test
    void documentShouldStillUploadThroughByteArray() {
        authenticate(20001L, Role.TEACHER);
        when(objectStorage.upload(anyString(), any(byte[].class), anyString()))
                .thenReturn("https://cdn/26/12/01/doc.pdf");
        when(fileRecordMapper.insert(any(FileRecord.class))).thenAnswer(invocation -> {
            invocation.<FileRecord>getArgument(0).setId(12L);
            return 1;
        });

        FileVO vo = fileService.upload(new MockMultipartFile("file", "handout.pdf", "application/pdf",
                "%PDF-1.7 content".getBytes()), "COURSE_DOC");

        assertThat(vo.contentType()).isEqualTo("application/pdf");
        assertThat(vo.url()).isEqualTo("https://cdn/26/12/01/doc.pdf");
    }

    @Test
    void studentShouldNotUploadCourseCover() {
        authenticate(10001L, Role.STUDENT);

        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "cover.png", "image/png", new byte[3]), "COURSE_COVER"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verify(objectStorage, never()).upload(anyString(), any(byte[].class), anyString());
    }

    @Test
    void shouldRejectUnsupportedExtension() {
        authenticate(10001L, Role.STUDENT);

        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "evil.exe", "application/octet-stream", new byte[3]), "AVATAR"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.PARAM_INVALID));
    }

    @Test
    void shouldRejectContentNotMatchingExtension() {
        authenticate(10001L, Role.STUDENT);

        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "fake.png", "image/png", "hello".getBytes()), "AVATAR"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.PARAM_INVALID));
        verify(objectStorage, never()).upload(anyString(), any(byte[].class), anyString());
    }

    @Test
    void shouldRejectOversizedFile() {
        authenticate(10001L, Role.STUDENT);

        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "big.png", "image/png", new byte[11]), "AVATAR"))
                .isInstanceOf(BizException.class);
        verify(objectStorage, never()).upload(anyString(), any(byte[].class), any());
    }

    private void authenticate(long userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, role), "token", List.of()));
    }
}
