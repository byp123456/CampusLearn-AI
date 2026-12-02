package com.campuslearn.learning.domain;

import com.campuslearn.common.enums.LearningStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;

import java.util.Locale;

/**
 * 学习状态参数解析（MAJ-02）：非法 status 必须返回 400/1001，而不是 500/7001。
 *
 * <p>{@code LearningServiceImpl}（我的学习列表）与 {@code LearningOverviewServiceImpl}
 * （教师端学生学习进度）共用本解析器，避免两处口径漂移。
 */
public final class LearningStatusParser {

    private LearningStatusParser() {
    }

    public static LearningStatus parse(String status) {
        try {
            return LearningStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "非法的学习状态：" + status);
        }
    }
}
