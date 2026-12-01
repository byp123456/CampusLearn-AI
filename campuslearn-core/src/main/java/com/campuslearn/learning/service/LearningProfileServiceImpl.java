package com.campuslearn.learning.service;

import com.campuslearn.learning.api.LearningProfileApi;
import com.campuslearn.learning.entity.UserLearningProfile;
import com.campuslearn.learning.mapper.UserLearningProfileMapper;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * 学习画像只读实现（M3 推荐通过 {@link LearningProfileApi} 读取）。
 */
@Service
public class LearningProfileServiceImpl implements LearningProfileApi {

    private final UserLearningProfileMapper userLearningProfileMapper;

    public LearningProfileServiceImpl(UserLearningProfileMapper userLearningProfileMapper) {
        this.userLearningProfileMapper = userLearningProfileMapper;
    }

    @Override
    public LearningProfileSnapshot profileOf(long userId) {
        UserLearningProfile profile = userLearningProfileMapper.selectById(userId);
        if (profile == null) {
            return new LearningProfileSnapshot(userId, List.of(), Map.of(), 0L, 0, null);
        }
        return new LearningProfileSnapshot(userId,
                profile.getRecentCourseIds() == null ? List.of() : profile.getRecentCourseIds(),
                profile.getTagWeights() == null ? Map.of() : profile.getTagWeights(),
                profile.getTotalStudySeconds() == null ? 0L : profile.getTotalStudySeconds(),
                profile.getCompletedCourseCount() == null ? 0 : profile.getCompletedCourseCount(),
                profile.getLastStudiedAt() == null ? null
                        : profile.getLastStudiedAt().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime());
    }
}
