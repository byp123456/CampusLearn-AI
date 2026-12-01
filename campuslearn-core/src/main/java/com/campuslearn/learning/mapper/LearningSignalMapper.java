package com.campuslearn.learning.mapper;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.learning.entity.LearningSignal;
import org.apache.ibatis.annotations.Mapper;

/**
 * 画像 outbox 数据访问；消费幂等依赖 {@code consumed=0 → 1} 条件更新。
 */
@Mapper
public interface LearningSignalMapper extends BaseMapper<LearningSignal> {

    default int markConsumed(long id) {
        return update(null, new LambdaUpdateWrapper<LearningSignal>()
                .eq(LearningSignal::getId, id)
                .eq(LearningSignal::getConsumed, 0)
                .set(LearningSignal::getConsumed, 1));
    }
}
