package com.campuslearn.common.util;

import java.util.regex.Pattern;

/**
 * 日志脱敏工具（纯函数，无副作用）。
 *
 * <p>红线：手机号、邮箱、身份证等敏感信息禁止以明文进入日志与错误响应。
 */
public final class LogMasker {

    private static final Pattern PHONE = Pattern.compile("^(1[3-9]\\d)(\\d{4})(\\d{4})$");
    private static final Pattern ID_CARD = Pattern.compile("^(\\d{6})(\\d{8})(\\d{3}[0-9Xx])$");

    private LogMasker() {
    }

    /**
     * 按内容自动识别并脱敏：邮箱、手机号、身份证；无法识别时原样返回。
     */
    public static String mask(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        if (value.contains("@")) {
            return maskEmail(value);
        }
        if (PHONE.matcher(value).matches()) {
            return maskPhone(value);
        }
        if (ID_CARD.matcher(value).matches()) {
            return maskIdCard(value);
        }
        return value;
    }

    /**
     * 手机号：保留前 3 后 4，如 {@code 138****5678}。
     */
    public static String maskPhone(String phone) {
        if (phone == null) {
            return null;
        }
        var matcher = PHONE.matcher(phone);
        return matcher.matches() ? matcher.group(1) + "****" + matcher.group(3) : "***";
    }

    /**
     * 邮箱：本地部分保留前 2 位，如 {@code al***@example.com}。
     */
    public static String maskEmail(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0 || at == email.length() - 1) {
            return "***";
        }
        String local = email.substring(0, at);
        String keep = local.length() <= 2 ? local.substring(0, Math.min(1, local.length())) : local.substring(0, 2);
        return keep + "***" + email.substring(at);
    }

    /**
     * 身份证：保留前 6 后 4，如 {@code 110101********1234}。
     */
    public static String maskIdCard(String idCard) {
        if (idCard == null) {
            return null;
        }
        var matcher = ID_CARD.matcher(idCard);
        return matcher.matches() ? matcher.group(1) + "********" + matcher.group(3) : "***";
    }
}
