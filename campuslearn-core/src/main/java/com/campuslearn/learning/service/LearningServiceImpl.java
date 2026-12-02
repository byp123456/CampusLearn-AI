package com.campuslearn.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.enums.EntitlementSource;
import com.campuslearn.common.enums.LearningRecordType;
import com.campuslearn.common.enums.LearningSignalType;
import com.campuslearn.common.enums.LearningStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.tx.AfterCommitRunner;
import com.campuslearn.course.api.CourseBrief;
import com.campuslearn.course.api.CourseContentApi;
import com.campuslearn.course.api.CourseDocumentInfo;
import com.campuslearn.course.api.CourseStatsApi;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.learning.converter.LearningConverter;
import com.campuslearn.learning.domain.LearningProgressMerger;
import com.campuslearn.learning.dto.LearningProgressRequest;
import com.campuslearn.learning.entity.LearningChapterProgress;
import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.entity.LearningRecord;
import com.campuslearn.learning.mapper.LearningChapterProgressMapper;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import com.campuslearn.learning.mapper.LearningRecordMapper;
import com.campuslearn.learning.vo.ChapterProgressVO;
import com.campuslearn.learning.vo.ContinueLearningVO;
import com.campuslearn.learning.vo.EnrollmentVO;
import com.campuslearn.learning.vo.LearningCourseDetailVO;
import com.campuslearn.learning.vo.LearningRecordVO;
import com.campuslearn.learning.vo.MyLearningItemVO;
import com.campuslearn.learning.vo.ProgressReportVO;
import com.campuslearn.order.api.OrderAccessApi;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 学习模块主服务实现（「模块名 + Impl」命名，D-L-06）。
 *
 * <p>核心：章节进度 = 唯一索引 + 服务端单调合并（D-L-02）；完成状态服务端推导且不可逆（D-L-03）；
 * 画像 outbox 同事务写入、事务提交后异步聚合（D-L-04）；写放大窗口 + 限流（D-L-05）。
 */
@Slf4j
@Service
public class LearningServiceImpl implements LearningService {

    private static final int MAX_DURATION_SEC = 3600;

    private final LearningEnrollmentMapper enrollmentMapper;
    private final LearningChapterProgressMapper chapterProgressMapper;
    private final LearningRecordMapper recordMapper;
    private final CourseQueryApi courseQueryApi;
    private final OrderAccessApi orderAccessApi;
    private final LearningConverter learningConverter;
    private final LearningSignalPublisher signalPublisher;
    private final LearningProfileAggregator profileAggregator;
    private final CourseStatsApi courseStatsApi;
    private final CourseContentApi courseContentApi;
    private final TransactionTemplate requiresNewTemplate;
    private final int minFlushSeconds;

    public LearningServiceImpl(LearningEnrollmentMapper enrollmentMapper,
                               LearningChapterProgressMapper chapterProgressMapper,
                               LearningRecordMapper recordMapper,
                               CourseQueryApi courseQueryApi,
                               OrderAccessApi orderAccessApi,
                               LearningConverter learningConverter,
                               LearningSignalPublisher signalPublisher,
                               LearningProfileAggregator profileAggregator,
                               CourseStatsApi courseStatsApi,
                               CourseContentApi courseContentApi,
                               PlatformTransactionManager transactionManager,
                               @Value("${app.learning.progress.min-flush-seconds:30}") int minFlushSeconds) {
        this.enrollmentMapper = enrollmentMapper;
        this.chapterProgressMapper = chapterProgressMapper;
        this.recordMapper = recordMapper;
        this.courseQueryApi = courseQueryApi;
        this.orderAccessApi = orderAccessApi;
        this.learningConverter = learningConverter;
        this.signalPublisher = signalPublisher;
        this.profileAggregator = profileAggregator;
        this.courseStatsApi = courseStatsApi;
        this.courseContentApi = courseContentApi;
        this.requiresNewTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.minFlushSeconds = minFlushSeconds;
    }

    @Override
    @Transactional
    public EnrollmentVO enroll(long courseId) {
        long userId = CurrentUser.id();
        LearningEnrollment existing = findEnrollment(userId, courseId);
        if (existing != null) {
            return toEnrollmentVO(existing, courseId);
        }
        CourseLearningInfo course = courseQueryApi.learningCourse(courseId);
        EntitlementSource source = resolveEntitlement(userId, course);

        LearningEnrollment enrollment = new LearningEnrollment();
        enrollment.setUserId(userId);
        enrollment.setCourseId(courseId);
        enrollment.setEntitlementSource(source);
        enrollment.setTotalChapters(course.chapters() == null ? 0 : course.chapters().size());
        enrollment.setCompletedChapters(0);
        enrollment.setProgressSum(0);
        enrollment.setProgressPercent(0);
        enrollment.setStatus(LearningStatus.NOT_STARTED);
        try {
            enrollmentMapper.insert(enrollment);
        } catch (DuplicateKeyException e) {
            // 并发开通（L-03）：唯一索引兜底；用 REQUIRES_NEW 读取已提交快照（RR 旧快照看不到并发提交）
            LearningEnrollment concurrent = requiresNewTemplate.execute(status -> findEnrollment(userId, courseId));
            if (concurrent == null) {
                throw e;
            }
            return toEnrollmentVO(concurrent, courseId);
        }
        courseStatsApi.incrementStudentCount(courseId);
        signalPublisher.publish(userId, courseId, null, LearningSignalType.ENROLL,
                Map.of("totalChapters", enrollment.getTotalChapters()));
        afterCommitAggregate(userId);
        return toEnrollmentVO(enrollment, courseId);
    }

    @Override
    public PageResult<MyLearningItemVO> myCourses(String status, int page, int pageSize) {
        PageGuard.validate(page, pageSize);
        long userId = CurrentUser.id();
        LambdaQueryWrapper<LearningEnrollment> wrapper = new LambdaQueryWrapper<LearningEnrollment>()
                .eq(LearningEnrollment::getUserId, userId);
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            wrapper.eq(LearningEnrollment::getStatus, parseStatus(status));
        }
        // MySQL 中 NULL 最小：DESC 时自然排在最后（契约要求空值排最后）
        wrapper.orderByDesc(LearningEnrollment::getLastStudiedAt)
                .orderByDesc(LearningEnrollment::getId);
        Page<LearningEnrollment> result = enrollmentMapper.selectPage(new Page<>(page, pageSize), wrapper);
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getCurrent(), result.getSize(), result.getTotal(), result.getPages());
        }
        List<Long> courseIds = result.getRecords().stream().map(LearningEnrollment::getCourseId).toList();
        Map<Long, CourseBrief> briefs = courseQueryApi.courseBriefs(courseIds);
        Map<Long, CourseLearningInfo.ChapterInfo> chapters = courseQueryApi.chaptersByIds(
                result.getRecords().stream().map(LearningEnrollment::getLastChapterId)
                        .filter(java.util.Objects::nonNull).toList());
        List<MyLearningItemVO> records = result.getRecords().stream().map(enrollment -> {
            CourseBrief brief = briefs.getOrDefault(enrollment.getCourseId(),
                    new CourseBrief(enrollment.getCourseId(), null, null));
            String chapterTitle = enrollment.getLastChapterId() == null ? null
                    : Optional.ofNullable(chapters.get(enrollment.getLastChapterId()))
                    .map(CourseLearningInfo.ChapterInfo::title).orElse(null);
            return learningConverter.toMyItem(enrollment, brief, chapterTitle);
        }).toList();
        return new PageResult<>(records, result.getCurrent(), result.getSize(), result.getTotal(), result.getPages());
    }

    @Override
    public LearningCourseDetailVO detail(long courseId) {
        long userId = CurrentUser.id();
        LearningEnrollment enrollment = requireEnrollment(userId, courseId, false);
        CourseLearningInfo course = courseQueryApi.learningCourse(courseId);
        List<CourseLearningInfo.ChapterInfo> currentChapters = course.chapters() == null
                ? List.of() : course.chapters();
        int totalChapters = currentChapters.size();
        List<LearningChapterProgress> progressList = chapterProgressMapper.selectList(
                new LambdaQueryWrapper<LearningChapterProgress>()
                        .eq(LearningChapterProgress::getUserId, userId)
                        .eq(LearningChapterProgress::getCourseId, courseId));
        Map<Long, LearningChapterProgress> progressByChapter = progressList.stream()
                .collect(Collectors.toMap(LearningChapterProgress::getChapterId, Function.identity()));
        List<ChapterProgressVO> chapters = new ArrayList<>();
        int progressSum = 0;
        int completedChapters = 0;
        for (CourseLearningInfo.ChapterInfo chapter : currentChapters) {
            LearningChapterProgress progress = progressByChapter.get(chapter.chapterId());
            if (progress == null) {
                chapters.add(new ChapterProgressVO(chapter.chapterId(), chapter.title(), chapter.sortOrder(),
                        0, LearningStatus.NOT_STARTED.name(), 0, null, null,
                        chapter.videoUrl(), chapter.freePreview()));
            } else {
                chapters.add(learningConverter.toChapter(progress, chapter));
                progressSum += value(progress.getProgressPercent());
                if (progress.getStatus() == LearningStatus.COMPLETED) {
                    completedChapters++;
                }
            }
        }
        // MAJ-06/D-L-19：读路径统一按「当前未删除章节」重算 total/completed/progress（读接口不写库，L-08）。
        // COMPLETED 是历史事实+只由上报推导，这里不回退也不新增完成状态。
        boolean completed = enrollment.getStatus() == LearningStatus.COMPLETED;
        int progressPercent = completed ? 100
                : LearningProgressMerger.coursePercent(progressSum, totalChapters);
        enrollment.setTotalChapters(totalChapters);
        enrollment.setCompletedChapters(completedChapters);
        enrollment.setProgressSum(progressSum);
        enrollment.setProgressPercent(progressPercent);
        if (!completed) {
            enrollment.setStatus(LearningProgressMerger.deriveNonTerminalStatus(progressPercent, completedChapters));
        }
        CourseBrief brief = new CourseBrief(courseId, course.title(), course.coverUrl());
        return learningConverter.toDetail(enrollment, brief, chapters);
    }

    @Override
    @Transactional
    public ProgressReportVO reportProgress(long courseId, long chapterId, LearningProgressRequest request) {
        long userId = CurrentUser.id();
        LearningEnrollment enrollment = requireEnrollment(userId, courseId, true);
        CourseLearningInfo course = courseQueryApi.learningCourse(courseId);
        CourseLearningInfo.ChapterInfo chapter = requireChapter(course, courseId, chapterId);

        LocalDateTime now = LocalDateTime.now();
        int reportedPercent = LearningProgressMerger.clampPercent(request.progressPercent());
        LearningChapterProgress progress = chapterProgressMapper.selectForUpdate(userId, chapterId);
        if (progress == null) {
            LearningChapterProgress created = initialProgress(userId, courseId, chapterId, now);
            try {
                chapterProgressMapper.insert(created);
                progress = created;
            } catch (DuplicateKeyException e) {
                progress = chapterProgressMapper.selectForUpdate(userId, chapterId);
            }
        }
        if (progress == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "章节进度初始化失败");
        }

        int oldPercent = value(progress.getProgressPercent());
        LearningStatus oldStatus = progress.getStatus() == null ? LearningStatus.NOT_STARTED : progress.getStatus();
        int mergedPercent = LearningProgressMerger.mergedPercent(oldPercent, reportedPercent);
        LearningStatus derivedStatus = LearningProgressMerger.deriveChapterStatus(mergedPercent);
        LearningStatus mergedStatus = LearningProgressMerger.mergeStatus(oldStatus, derivedStatus);
        boolean progressChanged = mergedPercent != oldPercent || mergedStatus != oldStatus;
        boolean withinFlushWindow = progress.getLastStudiedAt() != null
                && Duration.between(progress.getLastStudiedAt(), now).getSeconds() < minFlushSeconds;
        if (!progressChanged && withinFlushWindow) {
            // 写放大治理：合并没有变化且处于窗口内 → 不写库，直接返回当前状态（D-L-05）
            return new ProgressReportVO(learningConverter.toChapter(progress, chapter),
                    learningConverter.toCourseProgress(enrollment));
        }

        int duration = Math.min(MAX_DURATION_SEC, request.durationSec() == null ? 0 : request.durationSec());
        boolean chapterCompleted = LearningProgressMerger.isCompletionTransition(oldStatus, mergedStatus);
        progress.setProgressPercent(mergedPercent);
        progress.setStatus(mergedStatus);
        if (request.positionSec() != null) {
            // 播放位置后写覆盖（LWW，D-L-02）
            progress.setLastPositionSec(request.positionSec());
        }
        progress.setStudiedSeconds((progress.getStudiedSeconds() == null ? 0L : progress.getStudiedSeconds()) + duration);
        progress.setLastStudiedAt(now);
        if (oldStatus == LearningStatus.NOT_STARTED && mergedStatus != LearningStatus.NOT_STARTED) {
            progress.setStartedAt(now);
        }
        if (chapterCompleted) {
            progress.setCompletedAt(now);
        }
        chapterProgressMapper.updateById(progress);

        // MAJ-06/D-L-19：课程统计按「当前未删除章节」的逐章进度重算（含本次刚更新的一章）。
        List<CourseLearningInfo.ChapterInfo> currentChapters = course.chapters() == null
                ? List.of() : course.chapters();
        int totalChapters = currentChapters.size();
        Map<Long, LearningChapterProgress> progressByChapter = chapterProgressMapper.selectList(
                        new LambdaQueryWrapper<LearningChapterProgress>()
                                .eq(LearningChapterProgress::getUserId, userId)
                                .eq(LearningChapterProgress::getCourseId, courseId))
                .stream()
                .collect(Collectors.toMap(LearningChapterProgress::getChapterId, Function.identity()));
        int progressSum = 0;
        int completedChapters = 0;
        for (CourseLearningInfo.ChapterInfo currentChapter : currentChapters) {
            LearningChapterProgress currentProgress = progressByChapter.get(currentChapter.chapterId());
            if (currentProgress == null) {
                continue;
            }
            progressSum += value(currentProgress.getProgressPercent());
            if (currentProgress.getStatus() == LearningStatus.COMPLETED) {
                completedChapters++;
            }
        }
        boolean courseCompletedBefore = enrollment.getStatus() == LearningStatus.COMPLETED;
        int coursePercent = courseCompletedBefore ? 100
                : LearningProgressMerger.coursePercent(progressSum, totalChapters);
        LearningStatus courseStatus;
        if (courseCompletedBefore) {
            courseStatus = LearningStatus.COMPLETED;
        } else if (totalChapters > 0 && completedChapters >= totalChapters && chapterCompleted) {
            // 完成推导：全部「当前未删除章节」已完成，且本次上报确实完成了一章（软删除不误完成）
            courseStatus = LearningStatus.COMPLETED;
        } else {
            courseStatus = LearningProgressMerger.deriveNonTerminalStatus(progressSum, completedChapters);
        }
        enrollment.setTotalChapters(totalChapters);
        enrollment.setCompletedChapters(completedChapters);
        enrollment.setProgressSum(progressSum);
        enrollment.setProgressPercent(courseStatus == LearningStatus.COMPLETED ? 100 : coursePercent);
        enrollment.setStatus(courseStatus);
        enrollment.setLastChapterId(chapterId);
        enrollment.setLastStudiedAt(now);
        boolean courseCompletedNow = !courseCompletedBefore && courseStatus == LearningStatus.COMPLETED;
        if (courseCompletedNow) {
            enrollment.setCompletedAt(now);
        }
        enrollmentMapper.updateById(enrollment);

        LearningRecordType recordTypeOnWrite = chapterCompleted ? LearningRecordType.COMPLETE
                : (oldStatus == LearningStatus.NOT_STARTED && mergedStatus == LearningStatus.IN_PROGRESS
                ? LearningRecordType.START : LearningRecordType.PROGRESS);
        insertRecord(userId, courseId, chapterId, recordTypeOnWrite, mergedPercent, duration, request);
        // 有学习必有信号（L-11）：eventId 仅去重学习记录，不阻断画像信号
        publishProgressSignals(userId, courseId, chapterId, recordTypeOnWrite, mergedPercent, duration);
        if (courseCompletedNow) {
            signalPublisher.publish(userId, courseId, null, LearningSignalType.COURSE_COMPLETE,
                    Map.of("progressPercent", 100));
        }
        afterCommitAggregate(userId);
        return new ProgressReportVO(learningConverter.toChapter(progress, chapter),
                learningConverter.toCourseProgress(enrollment));
    }

    @Override
    public PageResult<LearningRecordVO> records(long courseId, String recordType, int page, int pageSize) {
        PageGuard.validate(page, pageSize);
        long userId = CurrentUser.id();
        requireEnrollment(userId, courseId, false);
        LambdaQueryWrapper<LearningRecord> wrapper = new LambdaQueryWrapper<LearningRecord>()
                .eq(LearningRecord::getUserId, userId)
                .eq(LearningRecord::getCourseId, courseId);
        if (recordType != null && !recordType.isBlank()) {
            wrapper.eq(LearningRecord::getRecordType, parseRecordType(recordType));
        }
        wrapper.orderByDesc(LearningRecord::getId);
        Page<LearningRecord> result = recordMapper.selectPage(new Page<>(page, pageSize), wrapper);
        Map<Long, CourseLearningInfo.ChapterInfo> chapters = courseQueryApi.chaptersByIds(
                result.getRecords().stream().map(LearningRecord::getChapterId).distinct().toList());
        List<LearningRecordVO> records = result.getRecords().stream()
                .map(record -> learningConverter.toRecord(record,
                        Optional.ofNullable(chapters.get(record.getChapterId()))
                                .map(CourseLearningInfo.ChapterInfo::title).orElse(null)))
                .toList();
        return new PageResult<>(records, result.getCurrent(), result.getSize(), result.getTotal(), result.getPages());
    }

    @Override
    public ContinueLearningVO continueLearning() {
        long userId = CurrentUser.id();
        LearningEnrollment enrollment = enrollmentMapper.selectOne(new LambdaQueryWrapper<LearningEnrollment>()
                .eq(LearningEnrollment::getUserId, userId)
                .isNotNull(LearningEnrollment::getLastChapterId)
                .orderByDesc(LearningEnrollment::getLastStudiedAt)
                .orderByDesc(LearningEnrollment::getId)
                .last("LIMIT 1"));
        if (enrollment == null || enrollment.getLastChapterId() == null) {
            return null;
        }
        CourseBrief brief = courseQueryApi.courseBriefs(List.of(enrollment.getCourseId()))
                .getOrDefault(enrollment.getCourseId(), new CourseBrief(enrollment.getCourseId(), null, null));
        CourseLearningInfo.ChapterInfo chapter = courseQueryApi
                .chaptersByIds(List.of(enrollment.getLastChapterId())).get(enrollment.getLastChapterId());
        if (chapter == null) {
            return null;
        }
        LearningChapterProgress progress = chapterProgressMapper.selectOne(
                new LambdaQueryWrapper<LearningChapterProgress>()
                        .eq(LearningChapterProgress::getUserId, userId)
                        .eq(LearningChapterProgress::getChapterId, enrollment.getLastChapterId())
                        .last("LIMIT 1"));
        int chapterPercent = progress == null ? 0 : value(progress.getProgressPercent());
        return learningConverter.toContinue(enrollment, brief, chapter.title(), chapterPercent);
    }

    @Override
    public List<CourseDocumentInfo> documents(long courseId) {
        long userId = CurrentUser.id();
        requireEnrollment(userId, courseId, false);
        return courseContentApi.documents(courseId);
    }

    private EntitlementSource resolveEntitlement(long userId, CourseLearningInfo course) {
        boolean onShelf = "ON_SHELF".equals(course.status());
        Optional<Long> paidOrder = orderAccessApi.paidOrderId(userId, course.courseId());
        if (paidOrder.isPresent()) {
            return EntitlementSource.PURCHASE;
        }
        if (!onShelf) {
            throw new BizException(ErrorCode.COURSE_NOT_ON_SHELF);
        }
        if (course.priceCent() == 0) {
            return EntitlementSource.FREE;
        }
        throw new BizException(ErrorCode.LEARNING_NOT_ENTITLED);
    }

    private LearningEnrollment findEnrollment(long userId, long courseId) {
        return enrollmentMapper.selectOne(new LambdaQueryWrapper<LearningEnrollment>()
                .eq(LearningEnrollment::getUserId, userId)
                .eq(LearningEnrollment::getCourseId, courseId)
                .last("LIMIT 1"));
    }

    private LearningEnrollment requireEnrollment(long userId, long courseId, boolean lock) {
        LearningEnrollment enrollment = lock ? enrollmentMapper.selectForUpdate(userId, courseId)
                : findEnrollment(userId, courseId);
        if (enrollment == null) {
            throw new BizException(ErrorCode.LEARNING_NOT_ENTITLED);
        }
        return enrollment;
    }

    private CourseLearningInfo.ChapterInfo requireChapter(CourseLearningInfo course, long courseId, long chapterId) {
        return (course.chapters() == null ? List.<CourseLearningInfo.ChapterInfo>of() : course.chapters())
                .stream()
                .filter(chapter -> chapter.chapterId() == chapterId)
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.PARAM_INVALID, "章节不属于该课程：" + chapterId));
    }

    private LearningChapterProgress initialProgress(long userId, long courseId, long chapterId, LocalDateTime now) {
        LearningChapterProgress progress = new LearningChapterProgress();
        progress.setUserId(userId);
        progress.setCourseId(courseId);
        progress.setChapterId(chapterId);
        progress.setProgressPercent(0);
        progress.setStatus(LearningStatus.NOT_STARTED);
        progress.setLastPositionSec(0);
        progress.setStudiedSeconds(0L);
        progress.setLastStudiedAt(now);
        return progress;
    }

    private boolean insertRecord(long userId, long courseId, long chapterId, LearningRecordType recordType,
                                 int progressPercent, int durationSec, LearningProgressRequest request) {
        LearningRecord record = new LearningRecord();
        record.setUserId(userId);
        record.setCourseId(courseId);
        record.setChapterId(chapterId);
        record.setRecordType(recordType);
        record.setProgressPercent(progressPercent);
        record.setDurationSec(durationSec);
        record.setEventId(request.eventId());
        record.setClientTs(parseClientTs(request.clientTs()));
        try {
            recordMapper.insert(record);
            return true;
        } catch (DuplicateKeyException e) {
            // eventId 去重：同 eventId 只落一条记录（重复 ack）
            log.debug("重复学习记录 eventId={}", request.eventId());
            return false;
        }
    }

    private void publishProgressSignals(long userId, long courseId, long chapterId,
                                        LearningRecordType recordType, int progressPercent, int durationSec) {
        LearningSignalType signalType = switch (recordType) {
            case START -> LearningSignalType.CHAPTER_START;
            case COMPLETE -> LearningSignalType.CHAPTER_COMPLETE;
            default -> LearningSignalType.CHAPTER_PROGRESS;
        };
        signalPublisher.publish(userId, courseId, chapterId, signalType,
                Map.of("progressPercent", progressPercent, "durationSec", durationSec));
    }

    private void afterCommitAggregate(long userId) {
        AfterCommitRunner.run(() -> profileAggregator.aggregateAsync(userId));
    }

    private EnrollmentVO toEnrollmentVO(LearningEnrollment enrollment, long courseId) {
        CourseLearningInfo course = courseQueryApi.learningCourse(courseId);
        return learningConverter.toEnrollment(enrollment, course);
    }

    private static int value(Integer number) {
        return number == null ? 0 : number;
    }

    private static LearningStatus parseStatus(String status) {
        return com.campuslearn.learning.domain.LearningStatusParser.parse(status);
    }

    private static LearningRecordType parseRecordType(String recordType) {
        try {
            return LearningRecordType.valueOf(recordType.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "非法的记录类型：" + recordType);
        }
    }

    private static LocalDateTime parseClientTs(String clientTs) {
        if (clientTs == null || clientTs.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(clientTs)
                    .atZoneSameInstant(java.time.ZoneId.of("Asia/Shanghai")).toLocalDateTime();
        } catch (Exception e) {
            return null;
        }
    }
}






