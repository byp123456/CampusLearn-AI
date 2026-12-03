package com.campuslearn.course.service;

import com.campuslearn.common.audit.service.AuditCommand;
import com.campuslearn.common.audit.service.AuditService;
import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.enums.Difficulty;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.tx.AfterCommitRunner;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.util.TagNormalizer;
import com.campuslearn.course.api.CourseStatusChangedEvent;
import com.campuslearn.course.cache.CourseCache;
import com.campuslearn.course.domain.CourseStateMachine;
import com.campuslearn.course.dto.CourseCreateRequest;
import com.campuslearn.course.dto.CourseStatusRequest;
import com.campuslearn.course.dto.CourseUpdateRequest;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.mapper.CourseMapper;
import com.campuslearn.course.vo.CourseDetailVO;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 课程写服务（COURSE-04）：教师只能管理本人课程，OPERATOR/ADMIN 全量；
 * 所有写操作同事务落审计，事务提交前不调用远程服务。
 */
@Service
public class CourseCommandService {

    private final CourseMapper courseMapper;
    private final CourseQueryService courseQueryService;
    private final CourseCache courseCache;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;

    public CourseCommandService(CourseMapper courseMapper, CourseQueryService courseQueryService,
                                CourseCache courseCache, AuditService auditService,
                                ApplicationEventPublisher eventPublisher) {
        this.courseMapper = courseMapper;
        this.courseQueryService = courseQueryService;
        this.courseCache = courseCache;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public CourseDetailVO create(CourseCreateRequest request) {
        UserPrincipal user = requireCreator();
        Course course = new Course();
        course.setTitle(request.title());
        course.setDescription(request.description());
        course.setCoverUrl(request.coverUrl());
        course.setCategory(request.category());
        course.setMajor(request.major());
        course.setTags(TagNormalizer.normalize(request.tags()));
        course.setDifficulty(CourseQueryService.parseDifficulty(request.difficulty()));
        course.setPriceCent(request.priceCent());
        course.setStudentCount(0);
        course.setStatus(parseCreateStatus(request.status()));
        course.setTeacherId(user.userId());
        course.setVersion(0);
        courseMapper.insert(course);
        auditService.record(new AuditCommand(user.userId(), user.role().name(), "COURSE_CREATE", "COURSE",
                String.valueOf(course.getId()), null, snapshot(course), true));
        return courseQueryService.detailFresh(course.getId());
    }

    @Transactional
    public CourseDetailVO update(long courseId, CourseUpdateRequest request) {
        UserPrincipal user = CurrentUser.get();
        Course course = courseQueryService.requireCourse(courseId);
        assertManageable(course, user);
        Map<String, Object> before = snapshot(course);

        course.setTitle(request.title());
        course.setDescription(request.description());
        course.setCoverUrl(request.coverUrl());
        course.setCategory(request.category());
        course.setMajor(request.major());
        course.setTags(TagNormalizer.normalize(request.tags()));
        course.setDifficulty(CourseQueryService.parseDifficulty(request.difficulty()));
        course.setPriceCent(request.priceCent());
        course.setVersion(request.version());
        int updated = courseMapper.updateById(course);
        if (updated == 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "课程已被修改，请刷新后重试");
        }
        auditService.record(new AuditCommand(user.userId(), user.role().name(), "COURSE_UPDATE", "COURSE",
                String.valueOf(courseId), before, snapshot(course), true));
        AfterCommitRunner.run(() -> courseCache.evictDetail(courseId));
        return courseQueryService.detailFresh(courseId);
    }

    /**
     * 上下架/强制下架（COURSE-04/§10.4）：状态机校验；强制下架必须 confirm=true。
     */
    @Transactional
    public CourseDetailVO changeStatus(long courseId, CourseStatusRequest request) {
        UserPrincipal user = CurrentUser.get();
        Course course = courseQueryService.requireCourse(courseId);
        assertManageable(course, user);
        CourseStatus target = CourseQueryService.parseStatus(request.status());
        if (target == CourseStatus.OFF_SHELF && !Boolean.TRUE.equals(request.confirm())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "强制下架需二次确认（confirm=true）");
        }
        CourseStateMachine.assertTransit(course.getStatus(), target);
        Map<String, Object> before = snapshot(course);
        course.setStatus(target);
        int updated = courseMapper.updateById(course);
        if (updated == 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "课程状态已被修改，请刷新后重试");
        }
        auditService.record(new AuditCommand(user.userId(), user.role().name(), "COURSE_STATUS", "COURSE",
                String.valueOf(courseId), before, snapshot(course), true));
        AfterCommitRunner.run(() -> courseCache.evictDetail(courseId));
        // M2 T2.11：上下架状态同步 ai-service（§11.7.2）。事件在事务内发布，ai 侧 AFTER_COMMIT 消费，
        // 保证远程调用不在事务内（AGENTS §5.1），失败只 warn 不阻塞主业务。
        eventPublisher.publishEvent(new CourseStatusChangedEvent(courseId, target == CourseStatus.ON_SHELF));
        return courseQueryService.detailFresh(courseId);
    }

    private UserPrincipal requireCreator() {
        UserPrincipal user = CurrentUser.get();
        if (user.role() != Role.TEACHER && user.role() != Role.OPERATOR && user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return user;
    }

    private void assertManageable(Course course, UserPrincipal user) {
        if (user.role() == Role.ADMIN || user.role() == Role.OPERATOR) {
            return;
        }
        if (user.role() == Role.TEACHER && Objects.equals(course.getTeacherId(), user.userId())) {
            return;
        }
        throw new BizException(ErrorCode.FORBIDDEN, "只能管理本人课程");
    }

    private CourseStatus parseCreateStatus(String status) {
        if (status == null || status.isBlank()) {
            return CourseStatus.DRAFT;
        }
        CourseStatus value = CourseQueryService.parseStatus(status);
        if (value != CourseStatus.DRAFT && value != CourseStatus.ON_SHELF) {
            throw new BizException(ErrorCode.PARAM_INVALID, "创建时仅支持 DRAFT/ON_SHELF");
        }
        return value;
    }

    private Map<String, Object> snapshot(Course course) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("courseId", course.getId());
        map.put("title", course.getTitle());
        map.put("status", course.getStatus() == null ? null : course.getStatus().name());
        map.put("priceCent", course.getPriceCent());
        map.put("difficulty", course.getDifficulty() == null ? null : course.getDifficulty().name());
        map.put("version", course.getVersion());
        return map;
    }
}


