package com.campuslearn.recommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.recommend.entity.RecommendEvent;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 推荐埋点数据访问（表 {@code recommend_events}）。
 *
 * <p>幂等实现（D-M3-05）：用 {@code INSERT IGNORE} 依赖 {@code uk_recommend_events_event_id}
 * 唯一索引收敛重复 eventId（含批内重复与并发重复），<b>单条 SQL 批量写入</b>，
 * 不先查后写（避免并发窗口竞态与 N 次查询）。
 *
 * <p>返回值为实际插入行数：{@code accepted = affected}，
 * {@code duplicated = 本批条数 - accepted}（含批内重复与已存在）。
 */
@Mapper
public interface RecommendEventMapper extends BaseMapper<RecommendEvent> {

    /**
     * 批量幂等写入埋点（单条多值 INSERT IGNORE）。
     *
     * @param events 事件列表（非空，≤100，由 Service 校验）
     * @return 实际插入行数（重复行不计）
     */
    @Insert("""
            <script>
            INSERT IGNORE INTO recommend_events
                (event_id, user_id, course_id, scene, `event`, position, client_ts)
            VALUES
            <foreach collection="events" item="e" separator=",">
                (#{e.eventId}, #{e.userId}, #{e.courseId}, #{e.scene}, #{e.event}, #{e.position}, #{e.clientTs})
            </foreach>
            </script>
            """)
    int insertIgnoreBatch(@Param("events") List<RecommendEvent> events);
}
