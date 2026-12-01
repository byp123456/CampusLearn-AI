# M1 / M1.6 查询 EXPLAIN 证据（G5 D-02 重生成）

> 环境：MySQL 8.0.46 / 开发库 campuslearn；生成时间：2026-12-01 18:51:07。
> 口径修正：SQL 与 MyBatis-Plus 实际生成语句一致（含排序列与 LIMIT）；审计按 id 降序、用户管理为前后通配模糊。

## Q1 课程列表-热门排序（实际 SQL）
```sql
EXPLAIN ANALYZE SELECT id,title,cover_url,category,major,tags,difficulty,price_cent,student_count,status,teacher_id,created_at FROM courses WHERE status='ON_SHELF' ORDER BY student_count DESC, id DESC LIMIT 10;
```
```text
-> Limit: 10 row(s)  (cost=1.1 rows=6) (actual time=0.023..0.0352 rows=6 loops=1)\n    -> Index lookup on courses using idx_courses_status_hot (status='ON_SHELF') (reverse)  (cost=1.1 rows=6) (actual time=0.0223..0.0341 rows=6 loops=1)\n
```

## Q2 课程列表-分类+难度+价格升序
```sql
EXPLAIN ANALYZE SELECT id,title,price_cent FROM courses WHERE status='ON_SHELF' AND category='backend' AND difficulty='INTERMEDIATE' ORDER BY price_cent ASC, id DESC LIMIT 10;
```
```text
-> Limit: 10 row(s)  (cost=0.529 rows=2) (actual time=0.0375..0.0378 rows=2 loops=1)\n    -> Sort: courses.price_cent, courses.id DESC, limit input to 10 row(s) per chunk  (cost=0.529 rows=2) (actual time=0.0372..0.0373 rows=2 loops=1)\n        -> Filter: (courses.difficulty = 'INTERMEDIATE')  (cost=0.529 rows=2) (actual time=0.0246..0.0266 rows=2 loops=1)\n            -> Index lookup on courses using idx_courses_status_category_major (status='ON_SHELF', category='backend')  (cost=0.529 rows=2) (actual time=0.0234..0.0252 rows=2 loops=1)\n
```

## Q3 课程管理列表-教师本人
```sql
EXPLAIN ANALYZE SELECT id,title,status,updated_at FROM courses WHERE teacher_id=4 ORDER BY updated_at DESC, id DESC LIMIT 10;
```
```text
-> Limit: 10 row(s)  (cost=0.9 rows=4) (actual time=0.0482..0.0485 rows=4 loops=1)\n    -> Sort: courses.updated_at DESC, courses.id DESC, limit input to 10 row(s) per chunk  (cost=0.9 rows=4) (actual time=0.0478..0.048 rows=4 loops=1)\n        -> Index lookup on courses using idx_courses_teacher (teacher_id=4)  (cost=0.9 rows=4) (actual time=0.0256..0.0293 rows=4 loops=1)\n
```

## Q4 课程详情主键
```sql
EXPLAIN ANALYZE SELECT * FROM courses WHERE id=1;
```
```text
-> Rows fetched before execution  (cost=0..0 rows=1) (actual time=100e-6..100e-6 rows=1 loops=1)\n
```

## Q5 章节按课程排序
```sql
EXPLAIN ANALYZE SELECT * FROM course_chapters WHERE course_id=1 ORDER BY sort_order ASC, id ASC;
```
```text
-> Index lookup on course_chapters using idx_chapters_course_sort (course_id=1)  (cost=1.15 rows=5) (actual time=0.0231..0.0249 rows=5 loops=1)\n
```

## Q6 我的订单（user+id 降序）
```sql
EXPLAIN ANALYZE SELECT id,order_no,amount_cent,status FROM orders WHERE user_id=6 ORDER BY id DESC LIMIT 10;
```
```text
-> Limit: 10 row(s)  (cost=0.35 rows=1) (actual time=0.0331..0.0332 rows=1 loops=1)\n    -> Sort: orders.id DESC, limit input to 10 row(s) per chunk  (cost=0.35 rows=1) (actual time=0.0327..0.0327 rows=1 loops=1)\n        -> Index lookup on orders using uk_orders_user_course_active (user_id=6)  (cost=0.35 rows=1) (actual time=0.0186..0.0199 rows=1 loops=1)\n
```

## Q7 过期关单扫描
```sql
EXPLAIN ANALYZE SELECT * FROM orders WHERE status='PENDING_PAYMENT' AND expire_at < NOW() ORDER BY expire_at LIMIT 200;
```
```text
-> Limit: 200 row(s)  (cost=0.71 rows=1) (actual time=0.0498..0.0498 rows=0 loops=1)\n    -> Index range scan on orders using idx_orders_status_expire over (status = 'PENDING_PAYMENT' AND expire_at < '2026-12-01 18:51:07.000'), with index condition: ((orders.`status` = 'PENDING_PAYMENT') and (orders.expire_at < <cache>(now())))  (cost=0.71 rows=1) (actual time=0.0493..0.0493 rows=0 loops=1)\n
```

## Q8 订单号回调行锁
```sql
EXPLAIN ANALYZE SELECT * FROM orders WHERE order_no='ORD20261130230152517' FOR UPDATE;
```
```text
-> Rows fetched before execution  (cost=0..0 rows=1) (actual time=100e-6..200e-6 rows=1 loops=1)\n
```

## Q9 支付幂等查询
```sql
EXPLAIN ANALYZE SELECT * FROM payments WHERE payment_no='MOCK1796050912996' LIMIT 1;
```
```text
-> Limit: 1 row(s)  (cost=0..0 rows=1) (actual time=600e-6..700e-6 rows=1 loops=1)\n    -> Rows fetched before execution  (cost=0..0 rows=1) (actual time=0..0 rows=1 loops=1)\n
```

## Q10 幂等键主键查询
```sql
EXPLAIN ANALYZE SELECT * FROM idempotency_records WHERE idempotency_key='K1-230152';
```
```text
-> Rows fetched before execution  (cost=0..0 rows=1) (actual time=0..0 rows=1 loops=1)\n
```

## Q11 审计查询（action + id 降序）
```sql
EXPLAIN ANALYZE SELECT * FROM audit_logs WHERE action='ORDER_REFUND' ORDER BY id DESC LIMIT 10;
```
```text
-> Limit: 10 row(s)  (cost=0.7 rows=2) (actual time=0.0395..0.0398 rows=2 loops=1)\n    -> Sort: audit_logs.id DESC, limit input to 10 row(s) per chunk  (cost=0.7 rows=2) (actual time=0.0387..0.0389 rows=2 loops=1)\n        -> Index lookup on audit_logs using idx_audit_action_time (action='ORDER_REFUND')  (cost=0.7 rows=2) (actual time=0.0259..0.028 rows=2 loops=1)\n
```

## Q12 用户管理列表（模糊+角色+分页）
```sql
EXPLAIN ANALYZE SELECT id,username,nickname,status,role FROM users WHERE (username LIKE '%alice%' OR nickname LIKE '%alice%' OR email LIKE '%alice%') AND role='STUDENT' ORDER BY id DESC LIMIT 10;
```
```text
-> Limit: 10 row(s)  (cost=0.679 rows=6) (actual time=0.0389..0.0389 rows=0 loops=1)\n    -> Sort: users.id DESC, limit input to 10 row(s) per chunk  (cost=0.679 rows=6) (actual time=0.0386..0.0386 rows=0 loops=1)\n        -> Filter: ((users.username like '%alice%') or (users.nickname like '%alice%') or (users.email like '%alice%'))  (cost=0.679 rows=6) (actual time=0.0343..0.0343 rows=0 loops=1)\n            -> Index lookup on users using idx_users_role_status (role='STUDENT')  (cost=0.679 rows=6) (actual time=0.0233..0.0289 rows=6 loops=1)\n
```

## Q13 课程文档列表（course+sort，LIMIT 100）
```sql
EXPLAIN ANALYZE SELECT * FROM course_documents WHERE course_id=1 ORDER BY sort_order ASC, id ASC LIMIT 100;
```
```text
-> Limit: 100 row(s)  (cost=0.7 rows=2) (actual time=0.0213..0.0236 rows=2 loops=1)\n    -> Index lookup on course_documents using idx_course_docs_course (course_id=1)  (cost=0.7 rows=2) (actual time=0.0208..0.0229 rows=2 loops=1)\n
```

## Q14 文件主键查询
```sql
EXPLAIN ANALYZE SELECT * FROM files WHERE id=1;
```
```text
-> Rows fetched before execution  (cost=0..0 rows=1) (actual time=200e-6..200e-6 rows=1 loops=1)\n
```

## 结论（与迁移索引一致）

- Q1 课程热门排序：`idx_courses_status_hot(status, student_count)` 逆序扫描，无 filesort。
- Q2 分类+难度+价格排序：`idx_courses_status_category_major` 过滤，排序在结果集上完成（数据量小可接受）。
- Q3 教师管理列表：`idx_courses_teacher(teacher_id)`。
- Q4/Q5/Q10/Q14 主键或外键等值查询，无全表扫描。
- Q6 我的订单：实际执行计划用 `uk_orders_user_course_active(user_id)` 等值回表 + Sort(id DESC)（数据量小可接受）；数据量增长后可评估 `(user_id, id)` 索引消除排序（演进项）。
- Q7 过期扫描：`idx_orders_status_expire(status, expire_at)` + LIMIT 200。
- Q8 订单号：`uk_orders_order_no` 唯一索引 + 行锁。
- Q9 支付幂等：`uk_payments_payment_no` 唯一索引。
- Q11 审计：`idx_audit_action_time(action, created_at)` 支撑 action 等值；排序按 id 近似时间序（演进项：数据量大时改 created_at 排序）。
- Q12 用户管理：前后通配 LIKE 无法走索引（百级数据可接受，增长后改前缀搜索/搜索引擎，登记演进项）。
- Q13 课程文档：`idx_course_docs_course(course_id, sort_order, id)` + LIMIT 100（G5 D-01 修复）。

