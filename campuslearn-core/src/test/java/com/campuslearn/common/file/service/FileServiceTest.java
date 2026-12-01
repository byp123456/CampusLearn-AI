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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileServiceTest {

    @Mock
    private FileRecordMapper fileRecordMapper;
    @Mock
    private ObjectStorage objectStorage;

    private FileService fileService;

    @BeforeEach
    void setUp() {
        fileService = new FileService(fileRecordMapper, objectStorage, 10, 20);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldUploadImageWithUuidKeyAndDatePath() {
        authenticate(10001L, Role.STUDENT);
        when(objectStorage.upload(anyString(), any(), anyString())).thenReturn("https://cdn/26/12/01/a.png");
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
    void studentShouldNotUploadCourseCover() {
        authenticate(10001L, Role.STUDENT);

        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "cover.png", "image/png", new byte[3]), "COURSE_COVER"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verify(objectStorage, never()).upload(anyString(), any(), anyString());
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
        verify(objectStorage, never()).upload(anyString(), any(), anyString());
    }

    @Test
    void shouldRejectOversizedFile() {
        authenticate(10001L, Role.STUDENT);

        assertThatThrownBy(() -> fileService.upload(
                new MockMultipartFile("file", "big.png", "image/png", new byte[11]), "AVATAR"))
                .isInstanceOf(BizException.class);
        verify(objectStorage, never()).upload(anyString(), any(), any());
    }

    private void authenticate(long userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, role), "token", List.of()));
    }
}

