package com.campuslearn.course.converter;

import com.campuslearn.common.util.TagNormalizer;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseChapter;
import com.campuslearn.course.vo.ChapterVO;
import com.campuslearn.course.vo.CourseDetailVO;
import com.campuslearn.course.vo.CourseSummaryVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 课程 Entity → VO 转换（MapStruct）。teacherName/chapters 由服务层批量补齐，避免 N+1。
 */
@Mapper(componentModel = "spring")
public interface CourseConverter {

    @Mapping(target = "courseId", source = "course.id")
    @Mapping(target = "title", source = "course.title")
    @Mapping(target = "coverUrl", source = "course.coverUrl")
    @Mapping(target = "category", source = "course.category")
    @Mapping(target = "major", source = "course.major")
    @Mapping(target = "tags", expression = "java(normalizeTags(course.getTags()))")
    @Mapping(target = "difficulty", expression = "java(course.getDifficulty() == null ? null : course.getDifficulty().name())")
    @Mapping(target = "priceCent", expression = "java(course.getPriceCent() == null ? 0 : course.getPriceCent())")
    @Mapping(target = "studentCount", expression = "java(course.getStudentCount() == null ? 0 : course.getStudentCount())")
    @Mapping(target = "status", expression = "java(course.getStatus() == null ? null : course.getStatus().name())")
    @Mapping(target = "teacherName", source = "teacherName")
    CourseSummaryVO toSummary(Course course, String teacherName);

    @Mapping(target = "courseId", source = "course.id")
    @Mapping(target = "title", source = "course.title")
    @Mapping(target = "description", source = "course.description")
    @Mapping(target = "coverUrl", source = "course.coverUrl")
    @Mapping(target = "teacherId", expression = "java(course.getTeacherId() == null ? 0L : course.getTeacherId())")
    @Mapping(target = "teacherName", source = "teacherName")
    @Mapping(target = "category", source = "course.category")
    @Mapping(target = "major", source = "course.major")
    @Mapping(target = "tags", expression = "java(normalizeTags(course.getTags()))")
    @Mapping(target = "difficulty", expression = "java(course.getDifficulty() == null ? null : course.getDifficulty().name())")
    @Mapping(target = "priceCent", expression = "java(course.getPriceCent() == null ? 0 : course.getPriceCent())")
    @Mapping(target = "studentCount", expression = "java(course.getStudentCount() == null ? 0 : course.getStudentCount())")
    @Mapping(target = "status", expression = "java(course.getStatus() == null ? null : course.getStatus().name())")
    @Mapping(target = "version", expression = "java(course.getVersion() == null ? 0 : course.getVersion())")
    @Mapping(target = "chapters", source = "chapters")
    @Mapping(target = "createdAt", expression = "java(toOffsetDateTime(course.getCreatedAt()))")
    CourseDetailVO toDetail(Course course, String teacherName, List<ChapterVO> chapters);

    @Mapping(target = "chapterId", source = "id")
    @Mapping(target = "title", source = "title")
    @Mapping(target = "sortOrder", expression = "java(chapter.getSortOrder() == null ? 0 : chapter.getSortOrder())")
    @Mapping(target = "videoUrl", source = "videoUrl")
    @Mapping(target = "freePreview", expression = "java(chapter.getFreePreview() != null && chapter.getFreePreview())")
    ChapterVO toChapter(CourseChapter chapter);

    default List<String> normalizeTags(List<String> tags) {
        return TagNormalizer.normalize(tags);
    }

    default OffsetDateTime toOffsetDateTime(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
    }
}


