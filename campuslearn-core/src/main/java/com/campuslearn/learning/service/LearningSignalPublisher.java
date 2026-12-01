package com.campuslearn.learning.service;

import com.campuslearn.common.enums.LearningSignalType;
import com.campuslearn.learning.entity.LearningSignal;
import com.campuslearn.learning.mapper.LearningSignalMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 画像 outbox 发布器：与学习写操作同事务落库（D-L-04），事务后由聚合器异步消费。
 */
@Service
public class LearningSignalPublisher {

    private final LearningSignalMapper learningSignalMapper;
    private final ObjectMapper objectMapper;

    public LearningSignalPublisher(LearningSignalMapper learningSignalMapper, ObjectMapper objectMapper) {
        this.learningSignalMapper = learningSignalMapper;
        this.objectMapper = objectMapper;
    }

    public void publish(long userId, long courseId, Long chapterId,
                        LearningSignalType signalType, Map<String, Object> payload) {
        LearningSignal signal = new LearningSignal();
        signal.setUserId(userId);
        signal.setCourseId(courseId);
        signal.setChapterId(chapterId);
        signal.setSignalType(signalType);
        signal.setWeight(signalType.defaultWeight());
        signal.setConsumed(0);
        signal.setCreatedAt(LocalDateTime.now());
        if (payload != null && !payload.isEmpty()) {
            try {
                signal.setPayload(objectMapper.writeValueAsString(payload));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("学习信号序列化失败", e);
            }
        }
        learningSignalMapper.insert(signal);
    }
}
