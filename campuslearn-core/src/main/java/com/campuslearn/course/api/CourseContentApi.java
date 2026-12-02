package com.campuslearn.course.api;

/**
 * 课程内容只读视图（学习模块/试看使用）：文档与课时媒体。
 */
public interface CourseContentApi {

    /**
     * 课程全部预览文档（学习模块在完成权益校验后调用）。
     */
    java.util.List<CourseDocumentInfo> documents(long courseId);
}
