package com.campuslearn.smoke;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 仅测试用的 {@code @ModelAttribute} 绑定对象，用于验证 BindException → 1001/400。
 */
public class ProbeBindRequest {

    @NotBlank
    private String name;

    @Size(min = 8)
    private String password;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
