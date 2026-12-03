package com.campuslearn.ai.common.time;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 契约 §1.9 时间格式：接口时间一律 ISO-8601 带偏移（服务端统一 {@code Asia/Shanghai}）。
 *
 * <p>库表为 {@code timestamp(3)}（无时区），连接初始化时已 {@code SET TIME ZONE 'Asia/Shanghai'}，
 * 故按上海时区解释为带偏移时间，避免返回裸 LocalDateTime 造成时区歧义。
 */
public final class IsoTimes {

    public static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");

    private IsoTimes() {
    }

    public static String toIso(LocalDateTime dateTime) {
        if (dateTime == null) {
            return null;
        }
        OffsetDateTime offsetDateTime = dateTime.atZone(ZONE_SHANGHAI).toOffsetDateTime();
        return offsetDateTime.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
