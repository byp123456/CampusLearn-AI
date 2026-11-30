package com.campuslearn.common.web;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.error.ErrorCode;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 统一错误出口：容器/过滤器层错误（不经过 {@code @RestControllerAdvice} 的路径）同样返回统一响应体。
 *
 * <p>契约 §9 要求所有错误响应结构一致；traceId 由 {@code TraceIdFilter} 在 ERROR dispatch 阶段恢复。
 */
@RestController
public class UnifiedErrorController implements ErrorController {

    @RequestMapping("/error")
    public ResponseEntity<ApiResponse<Void>> handleError(HttpServletRequest request) {
        int status = resolveStatus(request);
        ErrorCode errorCode = mapStatus(status);
        return ResponseEntity.status(status).body(ApiResponse.fail(errorCode, errorCode.getDefaultMessage()));
    }

    private int resolveStatus(HttpServletRequest request) {
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        return status instanceof Integer code ? code : 500;
    }

    private ErrorCode mapStatus(int status) {
        return switch (status) {
            case 401 -> ErrorCode.UNAUTHORIZED;
            case 403 -> ErrorCode.FORBIDDEN;
            case 404 -> ErrorCode.RESOURCE_NOT_FOUND;
            case 429 -> ErrorCode.RATE_LIMITED;
            default -> status >= 500 ? ErrorCode.INTERNAL_ERROR : ErrorCode.PARAM_INVALID;
        };
    }
}
