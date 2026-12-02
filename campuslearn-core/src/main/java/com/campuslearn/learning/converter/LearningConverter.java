package com.campuslearn.learning.converter;

import com.campuslearn.course.api.CourseBrief;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.learning.entity.LearningChapterProgress;
import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.entity.LearningRecord;
import com.campuslearn.learning.vo.ChapterProgressVO;
import com.campuslearn.learning.vo.ContinueLearningVO;
import com.campuslearn.learning.vo.CourseProgressVO;
import com.campuslearn.learning.vo.EnrollmentVO;
import com.campuslearn.learning.vo.LearningCourseDetailVO;
import com.campuslearn.learning.vo.LearningRecordVO;
import com.campuslearn.learning.vo.MyLearningItemVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 学习模块 Entity → VO 转换（MapStruct）。
 */
@Mapper(componentModel = "spring")
public interface LearningConverter {

    @Mapping(target = "enrollmentId", source = "enrollment.id")
    @Mapping(target = "courseId", source = "enrollment.courseId")
    @Mapping(target = "courseTitle", source = "course.title")
    @Mapping(target = "entitlementSource", expression = "java(enrollment.getEntitlementSource().name())")
    @Mapping(target = "totalChapters", expression = "java(enrollment.getTotalChapters() == null ? 0 : enrollment.getTotalChapters())")
    @Mapping(target = "status", expression = "java(enrollment.getStatus().name())")
    @Mapping(target = "progressPercent", expression = "java(enrollment.getProgressPercent() == null ? 0 : enrollment.getProgressPercent())")
    @Mapping(target = "enrolledAt", expression = "java(toOffsetDateTime(enrollment.getCreatedAt()))")
    EnrollmentVO toEnrollment(LearningEnrollment enrollment, CourseLearningInfo course);

    @Mapping(target = "courseId", source = "enrollment.courseId")
    @Mapping(target = "title", source = "brief.title")
    @Mapping(target = "coverUrl", source = "brief.coverUrl")
    @Mapping(target = "totalChapters", expression = "java(enrollment.getTotalChapters() == null ? 0 : enrollment.getTotalChapters())")
    @Mapping(target = "completedChapters", expression = "java(enrollment.getCompletedChapters() == null ? 0 : enrollment.getCompletedChapters())")
    @Mapping(target = "progressPercent", expression = "java(enrollment.getProgressPercent() == null ? 0 : enrollment.getProgressPercent())")
    @Mapping(target = "status", expression = "java(enrollment.getStatus().name())")
    @Mapping(target = "lastChapterId", source = "enrollment.lastChapterId")
    @Mapping(target = "lastChapterTitle", source = "lastChapterTitle")
    @Mapping(target = "lastStudiedAt", expression = "java(toOffsetDateTime(enrollment.getLastStudiedAt()))")
    @Mapping(target = "enrolledAt", expression = "java(toOffsetDateTime(enrollment.getCreatedAt()))")
    @Mapping(target = "completedAt", expression = "java(toOffsetDateTime(enrollment.getCompletedAt()))")
    MyLearningItemVO toMyItem(LearningEnrollment enrollment, CourseBrief brief, String lastChapterTitle);

    @Mapping(target = "courseId", source = "enrollment.courseId")
    @Mapping(target = "title", source = "brief.title")
    @Mapping(target = "coverUrl", source = "brief.coverUrl")
    @Mapping(target = "totalChapters", expression = "java(enrollment.getTotalChapters() == null ? 0 : enrollment.getTotalChapters())")
    @Mapping(target = "completedChapters", expression = "java(enrollment.getCompletedChapters() == null ? 0 : enrollment.getCompletedChapters())")
    @Mapping(target = "progressPercent", expression = "java(enrollment.getProgressPercent() == null ? 0 : enrollment.getProgressPercent())")
    @Mapping(target = "status", expression = "java(enrollment.getStatus().name())")
    @Mapping(target = "lastChapterId", source = "enrollment.lastChapterId")
    @Mapping(target = "lastStudiedAt", expression = "java(toOffsetDateTime(enrollment.getLastStudiedAt()))")
    @Mapping(target = "completedAt", expression = "java(toOffsetDateTime(enrollment.getCompletedAt()))")
    @Mapping(target = "chapters", source = "chapters")
    LearningCourseDetailVO toDetail(LearningEnrollment enrollment, CourseBrief brief, List<ChapterProgressVO> chapters);

    @Mapping(target = "chapterId", source = "progress.chapterId")
    @Mapping(target = "title", source = "chapter.title")
    @Mapping(target = "sortOrder", source = "chapter.sortOrder")
    @Mapping(target = "progressPercent", expression = "java(progress.getProgressPercent() == null ? 0 : progress.getProgressPercent())")
    @Mapping(target = "status", expression = "java(progress.getStatus() == null ? \"NOT_STARTED\" : progress.getStatus().name())")
    @Mapping(target = "lastPositionSec", expression = "java(progress.getLastPositionSec() == null ? 0 : progress.getLastPositionSec())")
    @Mapping(target = "lastStudiedAt", expression = "java(toOffsetDateTime(progress.getLastStudiedAt()))")
    @Mapping(target = "completedAt", expression = "java(toOffsetDateTime(progress.getCompletedAt()))")
    @Mapping(target = "videoUrl", source = "chapter.videoUrl")
    @Mapping(target = "freePreview", source = "chapter.freePreview")
    ChapterProgressVO toChapter(LearningChapterProgress progress, CourseLearningInfo.ChapterInfo chapter);

    @Mapping(target = "courseId", source = "enrollment.courseId")
    @Mapping(target = "completedChapters", expression = "java(enrollment.getCompletedChapters() == null ? 0 : enrollment.getCompletedChapters())")
    @Mapping(target = "totalChapters", expression = "java(enrollment.getTotalChapters() == null ? 0 : enrollment.getTotalChapters())")
    @Mapping(target = "progressPercent", expression = "java(enrollment.getProgressPercent() == null ? 0 : enrollment.getProgressPercent())")
    @Mapping(target = "status", expression = "java(enrollment.getStatus().name())")
    @Mapping(target = "completedAt", expression = "java(toOffsetDateTime(enrollment.getCompletedAt()))")
    CourseProgressVO toCourseProgress(LearningEnrollment enrollment);

    @Mapping(target = "recordId", source = "record.id")
    @Mapping(target = "chapterId", source = "record.chapterId")
    @Mapping(target = "chapterTitle", source = "chapterTitle")
    @Mapping(target = "recordType", expression = "java(record.getRecordType().name())")
    @Mapping(target = "progressPercent", expression = "java(record.getProgressPercent() == null ? 0 : record.getProgressPercent())")
    @Mapping(target = "durationSec", expression = "java(record.getDurationSec() == null ? 0 : record.getDurationSec())")
    @Mapping(target = "clientTs", expression = "java(toOffsetDateTime(record.getClientTs()))")
    @Mapping(target = "createdAt", expression = "java(toOffsetDateTime(record.getCreatedAt()))")
    LearningRecordVO toRecord(LearningRecord record, String chapterTitle);

    @Mapping(target = "courseId", source = "enrollment.courseId")
    @Mapping(target = "title", source = "brief.title")
    @Mapping(target = "coverUrl", source = "brief.coverUrl")
    @Mapping(target = "chapterId", source = "enrollment.lastChapterId")
    @Mapping(target = "chapterTitle", source = "chapterTitle")
    @Mapping(target = "chapterProgressPercent", source = "chapterProgressPercent")
    @Mapping(target = "courseProgressPercent", expression = "java(enrollment.getProgressPercent() == null ? 0 : enrollment.getProgressPercent())")
    @Mapping(target = "lastStudiedAt", expression = "java(toOffsetDateTime(enrollment.getLastStudiedAt()))")
    ContinueLearningVO toContinue(LearningEnrollment enrollment, CourseBrief brief, String chapterTitle,
                                  int chapterProgressPercent);

    default OffsetDateTime toOffsetDateTime(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
    }
}

