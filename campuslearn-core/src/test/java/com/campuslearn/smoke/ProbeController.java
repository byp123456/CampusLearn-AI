package com.campuslearn.smoke;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import org.springframework.web.bind.annotation.RestController;

/**
 * 仅存在于测试源码中的探针 Controller：用于验证统一响应、异常映射与 traceId，
 * 不进入生产包（{@code src/test/java}）。
 *
 * <p>注意：刻意**不加**类级 {@code @Validated}，让 Spring 6.1 内置方法校验生效
 * （参数约束触发 {@code HandlerMethodValidationException}，而非 AOP 的 ConstraintViolationException）。
 */
@RestController
@RequestMapping("/test/probe")
public class ProbeController {

    @GetMapping("/ok")
    public ApiResponse<Map<String, Object>> ok() {
        return ApiResponse.ok(Map.of("pong", true));
    }

    @PostMapping("/validate")
    public ApiResponse<Void> validate(@Valid @RequestBody ProbeRequest request) {
        return ApiResponse.ok();
    }

    @GetMapping("/header")
    public ApiResponse<Void> requiredHeader(@RequestHeader("X-Probe") String probe) {
        return ApiResponse.ok();
    }

    @GetMapping("/query")
    public ApiResponse<Void> requiredQuery(@RequestParam("q") String query) {
        return ApiResponse.ok();
    }

    @GetMapping("/path/{id}")
    public ApiResponse<Void> pathConstraint(@PathVariable @Min(1) int id) {
        return ApiResponse.ok();
    }

    @GetMapping("/bind")
    public ApiResponse<Void> bind(@Valid @ModelAttribute ProbeBindRequest request) {
        return ApiResponse.ok();
    }

    @GetMapping("/status")
    public ApiResponse<Void> statusException() {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "intentional not found");
    }

    @GetMapping("/limit")
    public ApiResponse<Void> limit() {
        throw new com.campuslearn.common.ratelimit.RateLimitExceededException(30, 5, 0,
                System.currentTimeMillis() / 1000 + 30);
    }

    @GetMapping("/denied")
    public ApiResponse<Void> denied() {
        throw new org.springframework.security.access.AccessDeniedException("denied");
    }

    @GetMapping("/duplicate")
    public ApiResponse<Void> duplicate() {
        throw new org.springframework.dao.DuplicateKeyException("dup");
    }

    @GetMapping("/too-large")
    public ApiResponse<Void> tooLarge() {
        throw new org.springframework.web.multipart.MaxUploadSizeExceededException(20971520L);
    }

    @GetMapping("/biz")
    public ApiResponse<Void> biz() {
        throw new BizException(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @GetMapping("/boom")
    public ApiResponse<Void> boom() {
        throw new IllegalStateException("db password leaked");
    }
}


