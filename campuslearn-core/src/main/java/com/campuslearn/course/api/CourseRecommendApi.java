package com.campuslearn.course.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 课程模块对推荐模块的只读查询接口（M3 T3.1，{@code docs/spec/M3-recommend.md} §4 / D-M3-01）。
 *
 * <p>边界（AGENTS §3.1）：推荐模块只经本接口读取课程召回字段（标题/封面/价格/分类/专业/标签/学习人数），
 * <b>禁止</b>直接注入 course 模块的 Mapper/Entity，也禁止跨模块 JOIN。
 */
public interface CourseRecommendApi {

    /**
     * 单次批量查询推荐候选：仅 {@code ON_SHELF} 课程，排除指定课程，按学习人数降序、课程 ID 降序。
     *
     * <p>一次查询拿全打分所需字段（禁止循环 selectById / N+1，AGENTS §5.2）；
     * 服务端另有硬上限（{@value #MAX_CANDIDATES}），调用方传入的 {@code limit} 会被收敛。
     * 最终推荐顺序由打分层稳定排序（score desc → studentCount desc → courseId asc）保证。
     *
     * @param excludeCourseIds 需排除的课程 ID（已开通/当前课程；可空）
     * @param limit            期望候选数（&gt;0；超出硬上限按硬上限收敛）
     * @return 只读候选列表（可能为空，不返回 null）
     */
    List<RecommendCourse> onShelfCandidates(Collection<Long> excludeCourseIds, int limit);

    /**
     * 批量查询课程快照（含任意状态）：行为相似推荐读取画像最近学习课程的 tags/category 用。
     *
     * <p>按 {@code selectBatchIds} 一次批量查询，避免 N+1；不存在的课程不返回。
     *
     * @param courseIds 课程 ID 集合（可空/可含不存在 ID）
     * @return courseId -> 快照；无数据返回空 Map（不返回 null）
     */
    Map<Long, RecommendCourse> courseSnapshots(Collection<Long> courseIds);

    /** 候选查询硬上限：防止一次拉全表（推荐 P0 只取 limit*3 量级）。 */
    int MAX_CANDIDATES = 100;

    /**
     * 推荐候选/快照视图（跨模块只读）。
     *
     * @param courseId     课程 ID
     * @param title        标题
     * @param coverUrl     封面（可空）
     * @param priceCent    价格（分，非负）
     * @param category     分类（可空）
     * @param major        专业（可空）
     * @param tags         归一化标签（小写；永不为 null）
     * @param studentCount 学习人数（热门度，非负）
     */
    record RecommendCourse(
            long courseId,
            String title,
            String coverUrl,
            int priceCent,
            String category,
            String major,
            List<String> tags,
            int studentCount) {

        public RecommendCourse {
            tags = tags == null ? List.of() : List.copyOf(tags);
        }
    }
}
