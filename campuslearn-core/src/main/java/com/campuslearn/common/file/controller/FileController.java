package com.campuslearn.common.file.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.file.service.FileService;
import com.campuslearn.common.file.vo.FileVO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 文件上传接口（M1.6）：登录用户均可上传头像；课程封面/文档需教师及以上。
 */
@RestController
@RequestMapping("/api/v1/files")
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {
        this.fileService = fileService;
    }

    @PostMapping
    public ApiResponse<FileVO> upload(@RequestParam("file") MultipartFile file,
                                      @RequestParam("bizType") String bizType) {
        return ApiResponse.ok(fileService.upload(file, bizType));
    }
}
