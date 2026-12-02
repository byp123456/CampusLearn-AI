-- V9：M1.8 修复轮 BLK-04（EXPLAIN 发现索引不足）—— 学生学习进度分页索引
--
-- 背景：`GET /api/v1/courses/{courseId}/learning/students` 以 course_id 过滤，
-- 按 (last_studied_at DESC, id DESC) 分页；V7 的 idx_learning_enrollments_course(course_id)
-- 只能完成过滤，排序需要 filesort（合成规模 1500 行/课程时 EXPLAIN ANALYZE 实测 ~1.7ms，
-- 随课程学生数增长线性放大；见 docs/evidence/self-M1.8-fix.md §EXPLAIN）。
-- 增加 (course_id, last_studied_at, id) 组合索引后命中反向索引扫描，无 filesort（同规模 ~0.18ms）。
--
-- 说明：
-- 1) 仅加索引，不改列/数据，可安全回滚（DROP INDEX）；
-- 2) 不改变 M1.7 既有唯一索引 uk_learning_enrollments_user_course（进度幂等依赖）；
-- 3) status 过滤仍为索引回表后的 residual filter（status 三值枚举，LIMIT 下代价可控），
--    避免为低频教师查询再增第二个含 last_studied_at 的索引放大 progress 写放大。
CREATE INDEX idx_learning_enrollments_course_studied
    ON learning_enrollments (course_id, last_studied_at, id);
