package com.campuslearn.learning;

import com.campuslearn.common.enums.LearningRecordType;
import com.campuslearn.common.enums.LearningStatus;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.learning.api.LearningProfileApi;
import com.campuslearn.learning.dto.LearningProgressRequest;
import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.entity.UserLearningProfile;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import com.campuslearn.learning.mapper.LearningRecordMapper;
import com.campuslearn.learning.mapper.LearningSignalMapper;
import com.campuslearn.learning.mapper.UserLearningProfileMapper;
import com.campuslearn.learning.service.LearningProfileAggregator;
import com.campuslearn.learning.service.LearningService;
import com.campuslearn.learning.vo.EnrollmentVO;
import com.campuslearn.learning.vo.LearningCourseDetailVO;
import com.campuslearn.learning.vo.ProgressReportVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 学习模块集成测试（真实 MySQL，D-01）：幂等/乱序/并发完成/3003/outbox 重放（AC-L-01～AC-L-10）。
 *
 * <p>Redis 限流以 mock 隔离（外部中间件不作为单测依赖）；续跑补偿任务关闭初始延迟。
 */
@SpringBootTest
@ActiveProfiles("test")
class LearningFlowTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private LearningService learningService;
    @Autowired
    private LearningProfileAggregator profileAggregator;
    @Autowired
    private LearningEnrollmentMapper enrollmentMapper;
    @Autowired
    private LearningRecordMapper recordMapper;
    @Autowired
    private LearningSignalMapper signalMapper;
    @Autowired
    private UserLearningProfileMapper profileMapper;
    @Autowired
    private LearningProfileApi learningProfileApi;

    @MockBean
    private RateLimitService rateLimitService;

    private long userId;
    private long paidCourseId;
    private long freeCourseId;
    private long paidChapter1;
    private long paidChapter2;
    private long freeChapter1;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM learning_records");
        jdbcTemplate.update("DELETE FROM learning_signals");
        jdbcTemplate.update("DELETE FROM learning_chapter_progress");
        jdbcTemplate.update("DELETE FROM learning_enrollments");
        jdbcTemplate.update("DELETE FROM user_learning_profiles");
        // G4-01（M4 T4.9）：UUID 唯一后缀，避免 System.nanoTime() 末位撞 users.uk_users_username
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        userId = insertUser("learner_" + suffix);
        paidCourseId = insertCourse("付费课程_" + suffix, 9900, "ON_SHELF", userId);
        freeCourseId = insertCourse("免费课程_" + suffix, 0, "ON_SHELF", userId);
        paidChapter1 = insertChapter(paidCourseId, "第一章", 1);
        paidChapter2 = insertChapter(paidCourseId, "第二章", 2);
        freeChapter1 = insertChapter(freeCourseId, "免费章", 1);
        insertPaidOrder(userId, paidCourseId, "ORD-" + suffix);
        authenticate(userId);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void enrollPaidCourseShouldBeIdempotent() {
        EnrollmentVO first = learningService.enroll(paidCourseId);
        EnrollmentVO second = learningService.enroll(paidCourseId);

        assertThat(first.enrollmentId()).isEqualTo(second.enrollmentId());
        assertThat(first.entitlementSource()).isEqualTo("PURCHASE");
        assertThat(first.totalChapters()).isEqualTo(2);
        assertThat(first.status()).isEqualTo("NOT_STARTED");
    }

    @Test
    void enrollFreeCourseShouldWork() {
        EnrollmentVO enrollment = learningService.enroll(freeCourseId);

        assertThat(enrollment.entitlementSource()).isEqualTo("FREE");
        assertThat(enrollment.courseId()).isEqualTo(freeCourseId);
    }

    @Test
    void enrollWithoutPaymentShouldReturn3003() {
        long otherCourse = insertCourse("未购买_" + System.nanoTime(), 19900, "ON_SHELF", userId);

        assertThatThrownBy(() -> learningService.enroll(otherCourse))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.LEARNING_NOT_ENTITLED));
    }

    @Test
    void progressShouldBeMonotonicAndIdempotent() {
        learningService.enroll(paidCourseId);

        ProgressReportVO r50 = learningService.reportProgress(paidCourseId, paidChapter1,
                request(50, 120, 10, null));
        ProgressReportVO r30 = learningService.reportProgress(paidCourseId, paidChapter1,
                request(30, 60, 5, null));
        ProgressReportVO r80 = learningService.reportProgress(paidCourseId, paidChapter1,
                request(80, 300, 5, null));
        ProgressReportVO r80Again = learningService.reportProgress(paidCourseId, paidChapter1,
                request(80, 100, 5, null));
        ProgressReportVO r100 = learningService.reportProgress(paidCourseId, paidChapter1,
                request(100, 400, 5, null));

        assertThat(r50.chapter().progressPercent()).isEqualTo(50);
        assertThat(r30.chapter().progressPercent()).isEqualTo(50); // 旧进度晚到不回退
        assertThat(r80.chapter().progressPercent()).isEqualTo(80);
        assertThat(r80Again.chapter().lastPositionSec()).isEqualTo(100); // LWW
        assertThat(r100.chapter().status()).isEqualTo("COMPLETED");
        assertThat(r100.course().completedChapters()).isEqualTo(1);
        assertThat(r100.course().status()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void courseShouldCompleteWhenAllChaptersCompleted() {
        learningService.enroll(paidCourseId);

        learningService.reportProgress(paidCourseId, paidChapter1, request(100, 0, 0, null));
        ProgressReportVO allDone = learningService.reportProgress(paidCourseId, paidChapter2,
                request(100, 0, 0, null));

        assertThat(allDone.course().status()).isEqualTo("COMPLETED");
        assertThat(allDone.course().progressPercent()).isEqualTo(100);
        assertThat(allDone.course().completedAt()).isNotNull();

        // 完成后重复上报：完成数不重复增加、状态不回退
        ProgressReportVO repeated = learningService.reportProgress(paidCourseId, paidChapter2,
                request(100, 0, 0, null));
        assertThat(repeated.course().completedChapters()).isEqualTo(2);
        assertThat(repeated.course().status()).isEqualTo("COMPLETED");
    }

    @Test
    void concurrentCompletionShouldCountOnce() throws Exception {
        learningService.enroll(paidCourseId);
        learningService.reportProgress(paidCourseId, paidChapter1, request(100, 0, 0, null));

        int threads = 6;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger errors = new AtomicInteger();
        List<Runnable> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tasks.add(() -> {
                authenticate(userId);
                ready.countDown();
                try {
                    start.await();
                    learningService.reportProgress(paidCourseId, paidChapter2, request(100, 0, 1, null));
                } catch (Exception e) {
                    errors.incrementAndGet();
                }
            });
        }
        tasks.forEach(executor::submit);
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(15, TimeUnit.SECONDS)).isTrue();

        LearningEnrollment enrollment = enrollmentMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<LearningEnrollment>()
                        .eq(LearningEnrollment::getUserId, userId)
                        .eq(LearningEnrollment::getCourseId, paidCourseId));
        assertThat(errors.get()).isZero();
        assertThat(enrollment.getCompletedChapters()).isEqualTo(2);
        assertThat(enrollment.getStatus()).isEqualTo(LearningStatus.COMPLETED);
    }

    @Test
    void duplicateEventIdShouldInsertSingleRecord() {
        learningService.enroll(paidCourseId);
        learningService.reportProgress(paidCourseId, paidChapter1, request(10, 0, 5, "evt-1"));
        learningService.reportProgress(paidCourseId, paidChapter1, request(20, 0, 5, "evt-1"));

        Long count = recordMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.campuslearn.learning.entity.LearningRecord>()
                        .eq(com.campuslearn.learning.entity.LearningRecord::getUserId, userId)
                        .eq(com.campuslearn.learning.entity.LearningRecord::getEventId, "evt-1"));
        assertThat(count).isEqualTo(1);
    }

    @Test
    void outboxAggregationShouldBeIdempotentOnReplay() {
        learningService.enroll(paidCourseId);
        learningService.reportProgress(paidCourseId, paidChapter1, request(100, 0, 30, null));

        long pendingBefore = signalMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.campuslearn.learning.entity.LearningSignal>()
                        .eq(com.campuslearn.learning.entity.LearningSignal::getConsumed, 0));
        assertThat(pendingBefore).isPositive();

        profileAggregator.processPending(500);
        UserLearningProfile profile = profileMapper.selectById(userId);
        assertThat(profile).isNotNull();
        assertThat(profile.getRecentCourseIds()).contains(paidCourseId);
        long totalAfterFirst = profile.getTotalStudySeconds();

        // 重放：无未消费信号时不应重复计数
        profileAggregator.processPending(500);
        UserLearningProfile replayProfile = profileMapper.selectById(userId);
        assertThat(replayProfile.getTotalStudySeconds()).isEqualTo(totalAfterFirst);
        assertThat(replayProfile.getTagWeights()).isNotNull();
    }

    @Test
    void detailShouldContainChapterProgressAndRecordsShouldPage() {
        learningService.enroll(paidCourseId);
        learningService.reportProgress(paidCourseId, paidChapter1, request(50, 30, 10, null));

        LearningCourseDetailVO detail = learningService.detail(paidCourseId);
        assertThat(detail.chapters()).hasSize(2);
        assertThat(detail.chapters().get(0).progressPercent()).isEqualTo(50);
        assertThat(detail.chapters().get(1).progressPercent()).isZero();
        assertThat(detail.progressPercent()).isEqualTo(25);

        var records = learningService.records(paidCourseId, null, 1, 10);
        assertThat(records.records()).isNotEmpty();
        assertThat(records.records().get(0).recordType())
                .isIn(LearningRecordType.START.name(), LearningRecordType.PROGRESS.name());
    }

    @Test
    void concurrentEnrollShouldReturnSameEnrollment() throws Exception {
        int threads = 6;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Long> enrollmentIds = java.util.Collections.synchronizedList(new ArrayList<>());
        AtomicInteger errors = new AtomicInteger();
        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                authenticate(userId);
                ready.countDown();
                try {
                    start.await();
                    enrollmentIds.add(learningService.enroll(freeCourseId).enrollmentId());
                } catch (Exception e) {
                    errors.incrementAndGet();
                }
            });
        }
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(20, TimeUnit.SECONDS)).isTrue();

        assertThat(errors.get()).as("并发选课不允许失败（AC-L-01：均 200）").isZero();
        assertThat(enrollmentIds).hasSize(threads).containsOnly(enrollmentIds.get(0));
        Long rows = enrollmentMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<LearningEnrollment>()
                        .eq(LearningEnrollment::getUserId, userId)
                        .eq(LearningEnrollment::getCourseId, freeCourseId));
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void duplicateEventIdShouldStillEmitProfileSignals() {
        learningService.enroll(paidCourseId);
        learningService.reportProgress(paidCourseId, paidChapter1, request(10, 0, 5, "sig-evt"));
        long afterFirst = signalMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.campuslearn.learning.entity.LearningSignal>()
                        .eq(com.campuslearn.learning.entity.LearningSignal::getUserId, userId));
        learningService.reportProgress(paidCourseId, paidChapter1, request(30, 0, 5, "sig-evt"));
        long afterSecond = signalMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.campuslearn.learning.entity.LearningSignal>()
                        .eq(com.campuslearn.learning.entity.LearningSignal::getUserId, userId));

        assertThat(afterSecond).isGreaterThan(afterFirst);
    }

    @Test
    void myCoursesShouldFilterByStatusAndRecordsByType() {
        learningService.enroll(paidCourseId);
        learningService.reportProgress(paidCourseId, paidChapter1, request(50, 0, 5, null));

        assertThat(learningService.myCourses("IN_PROGRESS", 1, 10).records()).hasSize(1);
        assertThat(learningService.myCourses("COMPLETED", 1, 10).records()).isEmpty();

        learningService.reportProgress(paidCourseId, paidChapter1, request(100, 0, 5, null));
        learningService.reportProgress(paidCourseId, paidChapter2, request(100, 0, 5, null));
        var completed = learningService.records(paidCourseId, "COMPLETE", 1, 10);
        assertThat(completed.records()).isNotEmpty();
        assertThat(completed.records()).allSatisfy(record -> assertThat(record.recordType()).isEqualTo("COMPLETE"));
    }

    @Test
    void continueLearningShouldReturnLatestCourse() {
        learningService.enroll(paidCourseId);
        learningService.reportProgress(paidCourseId, paidChapter2, request(30, 0, 5, null));

        var continueLearning = learningService.continueLearning();
        assertThat(continueLearning).isNotNull();
        assertThat(continueLearning.courseId()).isEqualTo(paidCourseId);
        assertThat(continueLearning.chapterId()).isEqualTo(paidChapter2);
    }

    @Test
    void profileApiShouldExposeAggregatedSnapshot() {
        learningService.enroll(paidCourseId);
        learningService.reportProgress(paidCourseId, paidChapter1, request(100, 0, 40, null));
        profileAggregator.processPending(500);

        LearningProfileApi.LearningProfileSnapshot snapshot = learningProfileApi.profileOf(userId);
        assertThat(snapshot.recentCourseIds()).contains(paidCourseId);
        assertThat(snapshot.totalStudySeconds()).isPositive();
        assertThat(snapshot.tagWeights()).isNotNull();
    }

    @Test
    void nonEnrolledDetailShouldReturn3003() {
        assertThatThrownBy(() -> learningService.detail(paidCourseId))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.LEARNING_NOT_ENTITLED));
    }

    @Test
    void documentsShouldReturn3003WhenNotEnrolled() {
        assertThatThrownBy(() -> learningService.documents(paidCourseId))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.LEARNING_NOT_ENTITLED));
    }

    @Test
    void documentsShouldReturnAllDocumentsAfterEnrollment() {
        long paidFileId = insertFile("handout-" + System.nanoTime() + ".pdf");
        insertCourseDocument(paidCourseId, paidFileId, "付费讲义", 1, false);
        long previewFileId = insertFile("preview-" + System.nanoTime() + ".pdf");
        insertCourseDocument(paidCourseId, previewFileId, "试看讲义", 2, true);
        learningService.enroll(paidCourseId);

        var documents = learningService.documents(paidCourseId);

        assertThat(documents).hasSize(2);
        assertThat(documents).extracting(doc -> doc.title()).containsExactly("付费讲义", "试看讲义");
        assertThat(documents.get(0).freePreview()).isFalse();
        assertThat(documents.get(1).freePreview()).isTrue();
    }

    private long insertFile(String originalName) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO files (file_key,url,original_name,content_type,size_bytes,biz_type,uploader_id) "
                            + "VALUES (?,?,?,?,?,?,?)", new String[]{"id"});
            statement.setString(1, "test/" + originalName);
            statement.setString(2, "https://cdn/" + originalName);
            statement.setString(3, originalName);
            statement.setString(4, "application/pdf");
            statement.setLong(5, 100L);
            statement.setString(6, "COURSE_DOC");
            statement.setLong(7, userId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private void insertCourseDocument(long courseId, long fileId, String title, int sortOrder, boolean freePreview) {
        jdbcTemplate.update("INSERT INTO course_documents (course_id,file_id,title,sort_order,free_preview,uploader_id) "
                        + "VALUES (?,?,?,?,?,?)",
                courseId, fileId, title, sortOrder, freePreview ? 1 : 0, userId);
    }

    private LearningProgressRequest request(int percent, Integer position, Integer duration, String eventId) {
        return new LearningProgressRequest(percent, position, duration, eventId, null);
    }

    private void authenticate(long id) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(id, Role.STUDENT), "token", List.of()));
    }

    private long insertUser(String username) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO users (username,email,password_hash,nickname,role,status,version) "
                            + "VALUES (?,?,?,?, 'STUDENT','ACTIVE',0)", new String[]{"id"});
            statement.setString(1, username);
            statement.setString(2, username + "@test.local");
            statement.setString(3, "$2a$10$abcdefghijklmnopqrstuv");
            statement.setString(4, username);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private long insertCourse(String title, int priceCent, String status, long teacherId) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO courses (title,description,category,major,difficulty,price_cent,student_count,status,teacher_id,version) "
                            + "VALUES (?,?,?,?,?,?,0,?,?,0)", new String[]{"id"});
            statement.setString(1, title);
            statement.setString(2, "测试课程");
            statement.setString(3, "backend");
            statement.setString(4, "软件工程");
            statement.setString(5, "BEGINNER");
            statement.setInt(6, priceCent);
            statement.setString(7, status);
            statement.setLong(8, teacherId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private long insertChapter(long courseId, String title, int sortOrder) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO course_chapters (course_id,title,sort_order) VALUES (?,?,?)",
                    new String[]{"id"});
            statement.setLong(1, courseId);
            statement.setString(2, title);
            statement.setInt(3, sortOrder);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private void insertPaidOrder(long userId, long courseId, String orderNo) {
        jdbcTemplate.update("INSERT INTO orders (order_no,user_id,course_id,course_snapshot,amount_cent,status,expire_at,paid_at,version) "
                        + "VALUES (?,?,?,?,?, 'PAID', NOW(), NOW(), 0)",
                orderNo, userId, courseId, "{\"title\":\"test\",\"priceCent\":9900}", 9900);
    }
}




