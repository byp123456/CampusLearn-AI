package com.campuslearn.learning;

import com.campuslearn.course.api.CourseStatsApi;
import com.campuslearn.course.service.CourseStatsServiceImpl;
import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.entity.LearningSignal;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import com.campuslearn.learning.mapper.LearningSignalMapper;
import com.campuslearn.learning.mapper.UserLearningProfileMapper;
import com.campuslearn.learning.service.LearningProfileAggregator;
import com.campuslearn.order.service.OrderTxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;

import java.sql.PreparedStatement;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 支付成功 → 自动开通学习（order 事件 → learning AFTER_COMMIT 监听），BLK-01 修复轮验证。
 *
 * <p>覆盖：<br>
 * ① 正常路径：新事务内 insert enrollment + {@code student_count +1} + ENROLL outbox 信号，
 *    且新事务提交后画像聚合可执行；<br>
 * ② 幂等：重复支付回调不重复建档案、不重复累加人数；<br>
 * ③ 失败回滚：{@code CourseStatsApi} 注入失败后，整个 REQUIRES_NEW 事务回滚（无半成品档案/人数/信号），
 *    且异常被监听器捕获、支付本身已成功（不阻塞支付）；<br>
 * ④ 失败后下一次正常事件可补偿成功。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PaymentAutoEnrollTest.FailingStatsConfig.class)
class PaymentAutoEnrollTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private OrderTxService orderTxService;
    @Autowired
    private LearningEnrollmentMapper enrollmentMapper;
    @Autowired
    private LearningSignalMapper signalMapper;
    @Autowired
    private UserLearningProfileMapper profileMapper;
    @Autowired
    private LearningProfileAggregator profileAggregator;
    @Autowired
    private FailingCourseStatsApi failingCourseStatsApi;

    private long userId;
    private long courseId;
    private long orderId;
    private String orderNo;
    private String paymentNo;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM learning_records");
        jdbcTemplate.update("DELETE FROM learning_signals");
        jdbcTemplate.update("DELETE FROM learning_chapter_progress");
        jdbcTemplate.update("DELETE FROM learning_enrollments");
        jdbcTemplate.update("DELETE FROM user_learning_profiles");
        failingCourseStatsApi.failNext.set(false);
        // G4-01（M4 T4.9）：UUID 唯一后缀，避免 System.nanoTime() 末位撞 users.uk_users_username
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        userId = insertUser("pay_learn_" + suffix);
        courseId = insertCourse("支付开通课程_" + suffix, userId);
        insertChapter(courseId, "第一章", 1);
        insertChapter(courseId, "第二章", 2);
        orderNo = "PA" + suffix;
        paymentNo = "PM" + suffix;
        orderId = insertPendingOrder(userId, courseId, orderNo, 9900);
    }

    @Test
    void paidOrderShouldAutoCreateEnrollmentInNewTransaction() {
        orderTxService.markPaid(orderNo, paymentNo, 9900, LocalDateTime.now());

        LearningEnrollment enrollment = findEnrollment();
        assertThat(enrollment).isNotNull();
        assertThat(enrollment.getEntitlementSource().name()).isEqualTo("PURCHASE");
        assertThat(enrollment.getSourceOrderId()).isEqualTo(orderId);
        assertThat(enrollment.getTotalChapters()).isEqualTo(2);
        assertThat(enrollment.getStatus().name()).isEqualTo("NOT_STARTED");

        // REQUIRES_NEW 事务内：student_count +1
        assertThat(studentCount()).isEqualTo(1);
        // REQUIRES_NEW 事务内：ENROLL outbox 信号（source=ORDER_PAID）
        LearningSignal enrollSignal = signalMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<LearningSignal>()
                        .eq(LearningSignal::getUserId, userId)
                        .eq(LearningSignal::getCourseId, courseId));
        assertThat(enrollSignal).isNotNull();
        assertThat(enrollSignal.getSignalType().name()).isEqualTo("ENROLL");
        assertThat(enrollSignal.getPayload()).contains("ORDER_PAID");

        // 新事务提交后的画像聚合可执行（同步调用重放器，幂等）
        profileAggregator.processPending(500);
        assertThat(profileMapper.selectById(userId)).isNotNull();
        assertThat(profileMapper.selectById(userId).getRecentCourseIds()).contains(courseId);
    }

    @Test
    void repeatedPaidCallbackShouldNotDuplicateEnrollmentOrStudentCount() {
        orderTxService.markPaid(orderNo, paymentNo, 9900, LocalDateTime.now());
        orderTxService.markPaid(orderNo, paymentNo, 9900, LocalDateTime.now());

        Long count = enrollmentMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<LearningEnrollment>()
                        .eq(LearningEnrollment::getUserId, userId)
                        .eq(LearningEnrollment::getCourseId, courseId));
        assertThat(count).isEqualTo(1);
        assertThat(studentCount()).isEqualTo(1);
        long enrollSignals = signalMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<LearningSignal>()
                        .eq(LearningSignal::getUserId, userId)
                        .eq(LearningSignal::getCourseId, courseId)
                        .eq(LearningSignal::getSignalType, com.campuslearn.common.enums.LearningSignalType.ENROLL));
        assertThat(enrollSignals).isEqualTo(1);
    }

    @Test
    void failedStatsIncrementShouldRollbackEnrollmentAndNotBreakPayment() {
        failingCourseStatsApi.failNext.set(true);

        // 支付回调本身不能被学习侧异常破坏（监听器 catch + 新事务回滚）
        orderTxService.markPaid(orderNo, paymentNo, 9900, LocalDateTime.now());

        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE id = ?", String.class, orderId)).isEqualTo("PAID");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payments WHERE order_id = ?", Long.class, orderId)).isEqualTo(1L);
        // 整个 REQUIRES_NEW 事务回滚：无半成品档案、人数未 +1、无 outbox 信号
        assertThat(findEnrollment()).isNull();
        assertThat(studentCount()).isZero();
        assertThat(signalMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<LearningSignal>()
                        .eq(LearningSignal::getUserId, userId))).isZero();

        // 失败后再次收到支付事件（如重复回调/兜底重试）可正常补偿开通
        orderTxService.markPaid(orderNo, paymentNo, 9900, LocalDateTime.now());
        assertThat(findEnrollment()).isNotNull();
        assertThat(studentCount()).isEqualTo(1);
    }

    private int studentCount() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT student_count FROM courses WHERE id = ?", Integer.class, courseId);
        return count == null ? 0 : count;
    }

    private LearningEnrollment findEnrollment() {
        return enrollmentMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<LearningEnrollment>()
                        .eq(LearningEnrollment::getUserId, userId)
                        .eq(LearningEnrollment::getCourseId, courseId));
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

    private long insertCourse(String title, long teacherId) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO courses (title,description,category,major,difficulty,price_cent,student_count,status,teacher_id,version) "
                            + "VALUES (?,?,?,?,?,9900,0,'ON_SHELF',?,0)", new String[]{"id"});
            statement.setString(1, title);
            statement.setString(2, "测试课程");
            statement.setString(3, "backend");
            statement.setString(4, "软件工程");
            statement.setString(5, "BEGINNER");
            statement.setLong(6, teacherId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private void insertChapter(long courseId, String title, int sortOrder) {
        jdbcTemplate.update("INSERT INTO course_chapters (course_id,title,sort_order) VALUES (?,?,?)",
                courseId, title, sortOrder);
    }

    private long insertPendingOrder(long userId, long courseId, String orderNo, int amountCcent) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO orders (order_no,user_id,course_id,course_snapshot,amount_cent,status,expire_at,version) "
                            + "VALUES (?,?,?,?,?, 'PENDING_PAYMENT', ?, 0)", new String[]{"id"});
            statement.setString(1, orderNo);
            statement.setLong(2, userId);
            statement.setLong(3, courseId);
            statement.setString(4, "{\"title\":\"test\",\"priceCent\":" + amountCcent + "}");
            statement.setInt(5, amountCcent);
            statement.setObject(6, LocalDateTime.now().plusMinutes(30));
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    /**
     * 测试配置：以 {@code @Primary} 包装真实统计实现，可按用例注入一次失败，
     * 用于验证支付开通 REQUIRES_NEW 事务的回滚语义（不 mock 掉 DB 行为）。
     */
    @TestConfiguration
    static class FailingStatsConfig {

        @Bean
        @Primary
        FailingCourseStatsApi failingCourseStatsApi(CourseStatsServiceImpl delegate) {
            return new FailingCourseStatsApi(delegate);
        }
    }

    static class FailingCourseStatsApi implements CourseStatsApi {

        private final CourseStatsApi delegate;
        private final AtomicBoolean failNext = new AtomicBoolean(false);

        FailingCourseStatsApi(CourseStatsApi delegate) {
            this.delegate = delegate;
        }

        @Override
        public void incrementStudentCount(long courseId) {
            if (failNext.getAndSet(false)) {
                throw new IllegalStateException("模拟学习人数累加失败（BLK-01 回滚验证）");
            }
            delegate.incrementStudentCount(courseId);
        }
    }
}
