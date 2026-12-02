package com.campuslearn.config;

import com.campuslearn.course.cache.CourseCache;
import com.campuslearn.course.vo.CourseDetailVO;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 集成测试用 {@link CourseCache}：内存实现 + 可观测命中/写入/失效次数。
 *
 * <p>让「缓存失效/视频直链裁剪」测试可断言且不依赖本机 Redis（application-test 约定
 * 测试环境 Redis 不保证常驻）。行为与 {@code RedisCourseCache} 一致：读/写/失效。
 */
@TestConfiguration
public class TestCourseCacheConfig {

    @Bean
    @Primary
    public TestCourseCache testCourseCache() {
        return new TestCourseCache();
    }

    public static class TestCourseCache implements CourseCache {

        private final ConcurrentHashMap<Long, CourseDetailVO> store = new ConcurrentHashMap<>();
        private final AtomicInteger puts = new AtomicInteger();
        private final AtomicInteger evictions = new AtomicInteger();

        @Override
        public Optional<CourseDetailVO> getDetail(long courseId) {
            return Optional.ofNullable(store.get(courseId));
        }

        @Override
        public void putDetail(CourseDetailVO detail) {
            puts.incrementAndGet();
            store.put(detail.courseId(), detail);
        }

        @Override
        public void evictDetail(long courseId) {
            evictions.incrementAndGet();
            store.remove(courseId);
        }

        public boolean contains(long courseId) {
            return store.containsKey(courseId);
        }

        public int putCount() {
            return puts.get();
        }

        public int evictCount() {
            return evictions.get();
        }

        public void clear() {
            store.clear();
        }
    }
}
