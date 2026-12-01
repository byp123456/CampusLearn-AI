package com.campuslearn.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.learning.entity.LearningRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * 学习记录数据访问（只增）。
 */
@Mapper
public interface LearningRecordMapper extends BaseMapper<LearningRecord> {
}
