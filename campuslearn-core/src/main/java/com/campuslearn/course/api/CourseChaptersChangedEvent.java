package com.campuslearn.course.api;

/**
 * 课程章节集合变化事件（course → learning 单向，事务提交后消费）。
 *
 * <p>MAJ-06/D-L-19：章节新增/软删除会改变「当前未删除章节数」，learning 模块需要在
 * 事务提交后按课程重算受影响学习档案的 {@code total_chapters/completed_chapters/progress_percent}
 * （保留已完成状态、软删除不误置完成）。事件在课程写事务内发布，学习侧 AFTER_COMMIT 消费。
 * 排序/标题更新不改变章节集合，不发布本事件。
 */
public record CourseChaptersChangedEvent(long courseId) {
}
