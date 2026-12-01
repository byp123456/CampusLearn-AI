package com.campuslearn.user.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.user.dto.AdminUserRoleRequest;
import com.campuslearn.user.dto.AdminUserStatusRequest;
import com.campuslearn.user.service.UserAdminService;
import com.campuslearn.user.vo.UserVO;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台用户管理接口（Implements.md §3.6/§10.1）：仅 ADMIN。
 */
@RestController
@RequestMapping("/api/v1/admin/users")
public class UserAdminController {

    private final UserAdminService userAdminService;

    public UserAdminController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PatchMapping("/{userId}/status")
    public ApiResponse<UserVO> changeStatus(@PathVariable long userId,
                                            @Valid @RequestBody AdminUserStatusRequest request) {
        return ApiResponse.ok(userAdminService.changeStatus(userId, request));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PatchMapping("/{userId}/role")
    public ApiResponse<UserVO> changeRole(@PathVariable long userId,
                                          @Valid @RequestBody AdminUserRoleRequest request) {
        return ApiResponse.ok(userAdminService.changeRole(userId, request));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public ApiResponse<PageResult<UserVO>> list(@RequestParam(required = false) String keyword,
                                                @RequestParam(required = false) String role,
                                                @RequestParam(required = false) String status,
                                                @RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(userAdminService.listUsers(keyword, role, status, page, pageSize));
    }
}

