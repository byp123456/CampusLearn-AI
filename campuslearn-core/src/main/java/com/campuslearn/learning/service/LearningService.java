package com.campuslearn.learning.service;

import com.campuslearn.common.api.PageResult;
import com.campuslearn.learning.dto.LearningProgressRequest;
import com.campuslearn.learning.vo.ContinueLearningVO;
import com.campuslearn.learning.vo.EnrollmentVO;
import com.campuslearn.learning.vo.LearningCourseDetailVO;
import com.campuslearn.learning.vo.LearningRecordVO;
import com.campuslearn.learning.vo.MyLearningItemVO;
import com.campuslearn.learning.vo.ProgressReportVO;
import com.campuslearn.course.api.CourseDocumentInfo;

import java.util.List;

/**
 * 学习模块主服务（Implements.md §19）：选课/列表/详情/进度/记录/继续学习。
 */
public interface LearningService {

    EnrollmentVO enroll(long courseId);


    PageResult<MyLearningItemVO> myCourses(String status, int page, int pageSize);

    LearningCourseDetailVO detail(long courseId);

    ProgressReportVO reportProgress(long courseId, long chapterId, LearningProgressRequest request);

    PageResult<LearningRecordVO> records(long courseId, String recordType, int page, int pageSize);

    ContinueLearningVO continueLearning();

    /**
     * 已开通课程的完整文档列表（免费试看之外的付费内容，仅已开通学生可见）。
     */
    List<CourseDocumentInfo> documents(long courseId);
}


