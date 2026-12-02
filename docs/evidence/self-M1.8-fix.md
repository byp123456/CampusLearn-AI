# M1.8 教师学习管理 — G5 修复轮自测证据（self-M1.8-fix）

> 角色：独立修复 Agent（未参与 G4/G5，按 `docs/reviews/M1.8-review.md` BLK-01～05 / MAJ-01～08 修复）。
> 时间：2026-12-02 22:10 – 23:00（Asia/Shanghai）。
> 工作区：`C:\Users\byp\Desktop\CampusLearn AI`（Windows 11 + PowerShell 7.5.5）；基线 `HEAD=91a4d23`，开工时 `git status` 干净。
> 环境：`. .\scripts\mvn-env.ps1`（JDK 21.0.12.1 + `.env.local`）；本机真实 MySQL 8.0.46 / Redis 3.2.100；无 Docker（D-01）。
> 铁律遵守：**未 git commit**；未改 `pom.xml` parent/版本；未改订单唯一索引/下单幂等（RED-04 不适用）；未删除/跳过测试（RED-05 无 `-DskipTests`/`@Disabled`/skip）；未引入中间件（RED-01）；未修改历史证据 `docs/evidence/M1.8-g4-verification.md` 与 `docs/reviews/M1.8-review.md`；M2 spec/plan 未改动。

---

## 0. 结论摘要

| 项 | 结果 |
| --- | --- |
| BLK-01 支付自动开通事务边界 | ✅ `PaymentEnrollmentService(Impl)` + `REQUIRES_NEW`；失败回滚/幂等/人数/信号/聚合集成测试通过 |
| BLK-02 WebM 魔数 | ✅ EBML 字节 `1A 45 DF A3`；webm 正反例/魔数扩展名不符/超大小单测通过，mp4 不回归 |
| BLK-03 缓存失效 | ✅ 章节 4 写方法 + `incrementStudentCount` 提交后 `evictDetail`；单测 + 预热/写/立即读集成 + jar E2E（真实 Redis）通过 |
| BLK-04 EXPLAIN 证据 | ✅ 6 类 SQL + 修复轮新增 SQL 的 EXPLAIN / EXPLAIN ANALYZE（影子表规模数据）；发现 `/learning/students` filesort → **V9 索引**修复并复测 |
| BLK-05 测试补齐 | ✅ 章节/文档/学习文档/统计/视频测试 + **8 条新接口 MockMvc 契约测试 31 例**；后端 58 类 / 322 tests；前端 52 文件 / 347 tests；计数回填 |
| MAJ-01 排序 | ✅ `@NotEmpty/@Size(max=200)/@NotNull` + 去重/集合校验 + 单条批量 UPDATE（`FIELD()`）；重复/缺/多/超限用例 |
| MAJ-02 非法 status | ✅ 公共 `LearningStatusParser`；单测 + MockMvc 400/1001 |
| MAJ-03 视频流式 | ✅ `ObjectStorage.upload(InputStream, contentLength, contentType)`；FileService 仅读头 512B 校验后续流式上传；单测断言流式 |
| MAJ-05 种子人数 | ✅ `CourseDevDataSeeder.studentCount=0` + 单测；契约/决策同步 |
| MAJ-06 章节数统计口径 | ✅ 读路径（detail/students）、上报路径、章节写后事件重算三方一致；软删不误完成、完成不降级；4 集成测试 + E2E DB 快照校验 |
| MAJ-07 videoUrl 校验 | ✅ 后端 `@Size(1024)+@Pattern(http(s))`（1001）；前端上限 1024 + 测试 |
| MAJ-08 视频直链裁剪 | ✅ 公开详情非管理视角裁剪非试看 videoUrl（缓存存完整快照、读取时裁剪）；学习详情全量；unit + MockMvc 6 例 + jar E2E 缓存命中不泄露 |
| MIN-02/03/04/05/06/10/12 | ✅ 已修（详见 §2） |
| 最终测试 | 后端 **58 类 / 322 tests / 0 fail / 0 error / 0 skip**；前端 **52 文件 / 347 tests / 0 fail / 0 skip**；`clean compile`/`clean test`/`clean package` 均 BUILD SUCCESS |
| 是否建议进入 G4 r2 | **建议**（blocking 全部修复、major 同轮修复、门禁证据补齐；见 §9 残余） |

---

## 1. 修复清单（代码 / 测试 / 文档）

| 编号 | 修复内容 | 关键文件 | 验证测试 |
| --- | --- | --- | --- |
| BLK-01 | 拆 `PaymentEnrollmentService`（接口+Impl）`@Transactional(REQUIRES_NEW)`；监听器仅调用新事务方法 + catch；画像聚合注册在**新事务** afterCommit；`LearningService` 移除 `grantPurchase` | `learning/service/PaymentEnrollmentService(+Impl).java`、`learning/listener/PaymentEnrollmentListener.java`、`LearningService(+Impl).java` | `PaymentAutoEnrollTest`（4 例：正常/重复幂等/失败回滚 + 支付不受影响/失败后补偿；断言 enrollment、DB student_count、ENROLL 信号、画像聚合；`@Primary` 统计注入一次失败，不 mock DB） |
| BLK-02 | WebM 魔数改为 `byte[] {1A,45,DF,A3}` 字节比较；mp4 保持 `ftyp@4` | `common/file/service/FileService.java` | `FileServiceTest`（webm 正例、RIFF+WEBP 反例、随机字节反例、魔数/扩展名不符、mp4 仍通过） |
| BLK-03 | `CourseChapterServiceImpl` 注入 `CourseCache`：create/update/reorder/delete `AfterCommitRunner.run(evictDetail)`；`CourseStatsServiceImpl.incrementStudentCount` 同法（绑定当前事务提交） | `course/service/CourseChapterServiceImpl.java`、`course/service/CourseStatsServiceImpl.java` | `CourseChapterServiceTest`（4 写方法 evict 断言）、`CourseStatsServiceImplTest`、`CourseDetailCacheTest`（预热→写→立即读：新增/删除章节、enroll 人数）、jar E2E 真实 Redis 3 例 |
| BLK-04 | dev MySQL 影子表（`CREATE TABLE LIKE`，索引同构）按目标规模构造数据并 EXPLAIN/EXPLAIN ANALYZE；发现 `/learning/students` filesort；新增 **V9** 组合索引并复测 | `db/migration/V9__learning_students_paging_index.sql`、本文件 §3 | 迁移在 jar 启动时实际应用（§4）；G4 可独立复跑 |
| BLK-05 | 章节 update/listForManage/reorder 成功路径与重复/缺/多/已删 id 用例；文档 wrapper `free_preview` 断言；学习文档 200/3003；统计人数 DB 断言；视频 webm/超大小/不符；**8 接口 MockMvc 契约 31 例**；计数回填 | 见 §5 测试清单 | 全部通过 |
| MAJ-01 | `ChapterReorderRequest` 非空/≤200/元素非空；Service 去重（`LinkedHashSet` 大小相等）+ 未删除章节集合完全一致；`CourseChapterMapper.updateSortOrders` 单条 `UPDATE ... FIELD(id,...)` 批量排序（删循环 `selectById`/`updateById`） | `course/dto/ChapterReorderRequest.java`、`course/mapper/CourseChapterMapper.java`、`CourseChapterServiceImpl` | 单测 4 例（重复/缺/多/超限）+ 成功批量断言；契约 5 例；E2E PATCH 成功/重复/缺 id |
| MAJ-02 | 新增 `LearningStatusParser`（400/1001），`LearningServiceImpl` 与 `LearningOverviewServiceImpl` 共用 | `learning/domain/LearningStatusParser.java`、`LearningOverviewServiceImpl.java` | 单测 + 契约 400/1001 + jar E2E |
| MAJ-03 | `ObjectStorage` 增加流式上传；`AliyunOssStorage` 用 `putObject(bucket,key,InputStream,metadata)`；`FileService` 视频只读头 512 字节 → 重开输入流上传，图片/文档保持小文件 byte[] | `common/storage/ObjectStorage.java`、`AliyunOssStorage.java`、`FileService.java` | `FileServiceTest`：视频走 `upload(InputStream, len, contentType)`、byte[] 重载 never；mp4/webm 均流式 |
| MAJ-05 | 种子 `studentCount=0`（V8 之后不得写静态人数） | `course/service/CourseDevDataSeeder.java` | `CourseDevDataSeederTest` 断言 `isZero()` |
| MAJ-06 | 读路径 detail/students 按当前未删除章节重算；上报路径以当前章节逐章进度推导且「完成迁移」才置 COMPLETED；新增 `CourseChaptersChangedEvent`（course→learning 单向）+ AFTER_COMMIT 监听 + `LearningStatsRecalcService(REQUIRES_NEW)` 批量重算（`recalculateChapterStats`/`clearChapterStats`/`finalizeProgress`）；保留 COMPLETED 不降级 | `course/api/CourseChaptersChangedEvent.java`、`learning/listener/CourseChaptersChangedListener.java`、`learning/service/LearningStatsRecalcService(+Impl).java`、`LearningEnrollmentMapper`、`LearningChapterProgressMapper`、`LearningServiceImpl`、`LearningOverviewServiceImpl`、`LearningProgressMerger` | 单测 `LearningOverviewServiceImplTest`（当前章节重算/已完成/软删不误完成/非法状态）+ `CourseChapterServiceTest` 事件发布 + `ChapterStatsRecalcTest` 4 集成（新增/软删不误完成/完成后加章不降级/改标题不动统计）+ 契约 students total + jar E2E DB 快照校验 |
| MAJ-07 | DTO `videoUrl` `@Size(max=1024)` + `@Pattern(^$\|^https?://.+)`；前端 `CHAPTER_VIDEO_URL_MAX=1024`、`maxlength=1024`、测试更新 | `course/dto/ChapterCreateRequest.java`、`ChapterUpdateRequest.java`、`frontend/src/views/admin/course/chapterAdminRules.ts`、`CourseChaptersPanel.vue`、`chapterAdminRules.spec.ts` | 单测/契约 400/1001；前端 347 tests |
| MAJ-08 | `CourseQueryService.detail/detailFresh` 对非管理视角（游客/学生/非本人教师）将非试看章节 videoUrl 置 null；`freePreview` 保留；教师本人/OPERATOR/ADMIN 全量；缓存保存完整快照、读取时裁剪（避免缓存泄露）；前端 `CourseDetail.vue` 合并 `GET /learning/courses/{id}` 全量 videoUrl | `course/service/CourseQueryService.java`、`frontend/src/views/course/CourseDetail.vue`、`CourseDetailPreview.spec.ts` | `CourseQueryServiceTest`（游客/缓存命中/学生对本人教师/管理员/非本人教师/已开通学生公开详情裁剪）、`CourseVideoMaskingApiTest`（MockMvc 6 例含缓存不泄露、学习详情全量）、前端 2 例（已开通用学习接口 URL、游客锁定）、jar E2E |
| MIN-02 | `listForManage`/`nextSortOrder`/reorder 查询 `LIMIT 500` | `CourseChapterServiceImpl` | 单测断言 `LIMIT 500` |
| MIN-03 | `requireChapter` 过滤 `deleted=false`（已删除仅 includeDeleted 可见） | `CourseChapterServiceImpl` | 单测（update/重复删除 → 3001） |
| MIN-04 | 文档 title `@Size(min=2,max=128)` | `course/dto/AddCourseDocumentRequest.java` | 编译/契约（已覆盖其他文档用例） |
| MIN-05 | 销量口径明确：`paid`=当前 PAID、`refunded`=终态 REFUNDED（去掉 REFUNDING）；契约 §4.8/OpenAPI 同步 | `order/mapper/OrderMapper.java`、`Implements.md` §4.8、`v1.yaml` | 契约 sales stats 200 字段断言 + jar E2E |
| MIN-06 | `CourseContentServiceImpl.documents` 对齐 `LIMIT 100` | `course/service/CourseContentServiceImpl.java` | `CourseContentServiceImplTest` 断言 LIMIT 100 |
| MIN-10 | 测试计数回填：`docs/plan/M1.8-tdd.md`、`docs/01-process.md`、`README.md`、`docs/evidence/M1.8-verification.md`（追加说明不改历史结论） | 见文件 | 最终实测 58/322、52/347 |
| MIN-12 | 销售卡副标题文案修正（销量为订单口径、学习人数指向学习概览） | `frontend/src/views/admin/course/CourseSalesCard.vue` | 前端 347 tests（卡片渲染用例） |

---

## 2. 命令回显（最终、干净、逐条）

统一 `. .\scripts\mvn-env.ps1`（JDK21 + `.env.local`）。原始日志保留于 `%TEMP%\m18-fix-verify\`。

### 2.1 后端

```text
$ .\mvnw.cmd clean compile
[INFO] BUILD SUCCESS
[INFO] Total time:  9.247 s
[exit code: 0]

$ .\mvnw.cmd clean test
[INFO] Tests run: 322, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  39.862 s
[exit code: 0]

$ .\mvnw.cmd clean package
[INFO] Building jar: C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar
[INFO] Tests run: 322, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  44.240 s
[exit code: 0]
```

Surefire 报告独立核对（clean test 后）：

```text
TEST-*.xml classes = 58
tests = 322, failures = 0, errors = 0, skipped = 0
```

jar 产物：

```text
Path   : campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar
Bytes  : 62,925,138
SHA256 : B014D9F3DFFCA98DE493A3BBEE9E1289012D03155FF8342A625DCF177BAED792
```

无跳过测试检查：全仓 `pom.xml`/`scripts`/日志无 `-DskipTests`/`maven.test.skip`/skipped 标记；三次运行 Skipped=0。

### 2.2 前端（`frontend/`）

```text
$ npm run type-check
> vue-tsc --noEmit
（无错误输出）
[exit code: 0]

$ npm run test
 Test Files  52 passed (52)
      Tests  347 passed (347)
   Duration  25.15s
[exit code: 0]

$ npm run build
✓ built in 1.07s
[exit code: 0]
```

产物：`dist` 92 文件 / 1,024,021 B（构建日志报 `index-*.js` gzip 117.64 kB、`css-*.js` gzip 26.17 kB 等，gzip 合计远低于 1.5MB 门禁）。

### 2.3 测试计数变化（相对 G4 r1 的 52 类/249 tests）

| 项 | G4 r1 | 修复轮 | 说明 |
| --- | --- | --- | --- |
| 后端测试类 | 52 | **58** | +6 类：`TeacherLearningApiContractTest`、`ChapterStatsRecalcTest`、`CourseDetailCacheTest`、`CourseVideoMaskingApiTest`、`CourseStatsServiceImplTest`、`CourseContentServiceImplTest` |
| 后端 tests | 249 | **322** | +73（含 +31 契约、+4 章节统计、+3 缓存、+6 裁剪、+13 章节单测扩充、+4 视频、+4 其他；无删除） |
| 前端 spec 文件 | 52 | 52 | 未新增文件，更新 2 个 spec |
| 前端 tests | 346 | **347** | +1（MAJ-08 游客裁剪用例；其余用例断言更新） |

---

## 3. BLK-04 EXPLAIN 证据

### 3.1 方法

在 **dev MySQL 8.0.46**（`campuslearn` 库）内用 `CREATE TABLE ... LIKE <真实表>` 建立与真实表**索引完全一致**的影子表（`explain_*`，验证后已 DROP），按目标规模灌入数据，执行与 Mapper/迁移**逐字一致**的 SQL（表名替换为影子表）：

| 影子表 | 行数 | 说明 |
| --- | --- | --- |
| `explain_courses` | 10,008 | 课程 |
| `explain_orders` | 399,943 | 订单（course 1 为 200 单：PAID 120 / REFUNDED 20 / 其余 60） |
| `explain_enrollments` | 305,121 | 学习档案（course 1 为 1,500 人） |
| `explain_chapters` | 94,760 | 章节（每课 5 章） |
| `explain_chapter_progress` | 1,492,106 | 章节进度（每档案 5 章） |
| `explain_documents` | 96,387 | 课程文档（每课 5 篇） |

> dev 库真实表数据量（同期）：`courses` 11、`orders` 12、`learning_enrollments` 15、`learning_chapter_progress` 19、`learning_signals` 76、`course_chapters` 26、`course_documents` 0 —— 小数据量下优化器常选全表扫描，故用影子表按「数千课程 / 数十万订单 / 百万级章节进度」规模复现真实计划。

### 3.2 6 类必查 SQL 结论

| # | SQL | EXPLAIN 关键列 | 结论 |
| --- | --- | --- | --- |
| 1 | `UPDATE courses SET student_count = student_count + 1 WHERE id = ?` | `type=range`, `key=PRIMARY`, `rows=1`, `Using where` | 主键点查，无全表扫描；每次开通 O(1) |
| 2 | `selectSalesStats`（主查询 PAID + 退款子查询 REFUNDED） | 主查询 `key=idx_orders_course`, `rows=200`, `Using where`；子查询同索引 `rows=200` | 命中 `idx_orders_course`，无全表扫描；单课程聚合 2 次索引范围扫 |
| 3 | V8 回填 `UPDATE courses c SET student_count=(SELECT COUNT(*) ... e.course_id=c.id)` | 外层 `PRIMARY` 索引全扫 10,008 行；`DEPENDENT SUBQUERY e` `key=idx_learning_enrollments_course`, `Using index`, `rows≈1,518` | 一次性迁移可接受：子查询走 course_id 覆盖索引，无 nested 全表 |
| 4 | `/learning/students` 分页（V9 前）`WHERE course_id=? [AND status=?] ORDER BY last_studied_at DESC, id DESC LIMIT 20` | `key=idx_learning_enrollments_course`, `rows=1500`, **`Using filesort`** | **索引不足**：course_id 索引只过滤，排序需 filesort（1,500 行/课程，随人数线性放大） |
| 4' | 同上（**V9 后**） | `key=idx_learning_enrollments_course_studied`, `rows=1500`, **`Backward index scan`**（无 filesort） | 反向索引扫描，LIMIT 提前终止 |
| 5 | `/learning/overview` 聚合 | `key=idx_learning_enrollments_course`, `rows=1500`, 无 filesort | 命中课程索引，聚合在 1,500 行内完成 |
| 6 | 课程文档列表 `WHERE course_id=? ORDER BY sort_order, id LIMIT 100` | `key=idx_course_docs_course`, `rows=5`, 无 filesort | 既有索引 `(course_id, sort_order, id)` 覆盖过滤+排序+上限 |

### 3.3 修复轮新增/修改 SQL（补充 EXPLAIN）

| SQL | EXPLAIN 关键列 | 结论 |
| --- | --- | --- |
| 章节批量排序 `UPDATE course_chapters SET sort_order=FIELD(id,...) WHERE course_id=? AND deleted=0` | `type=range`, `key=idx_chapters_course_sort`, `rows=5`, `Using temporary` | 单条 UPDATE 完成 N 章；仅课程内 ≤500 行（REORDER 上限 200），temporary 代价可忽略 |
| 章节统计重算 `recalculateChapterStats`（相关子查询 ×2） | UPDATE `key=idx_learning_enrollments_course` `rows=1500`；两个 `DEPENDENT SUBQUERY p` 走 `uk_learning_chapter_progress_user_chapter`，`rows=4`/次 | 批量重算 N 人 × 2 次索引点查；未跨模块 JOIN，索引命中 |
| `finalizeProgress`（按课程批量刷新 progress/status） | `key=idx_learning_enrollments_course`, `rows=1500` | 单条范围 UPDATE |
| `/learning/students` 页章节聚合（`user_id IN (...) AND chapter_id IN (...)`） | `type=range`, `key=idx_learning_chapter_progress_user_course`, `rows≈75` | 一页一次聚合查询，避免 N+1 |
| `myCourses`（M1.7 既有，交叉核对） | `key=uk_learning_enrollments_user_course`, 1 行, `Using filesort` | 每用户 ≤课程数条记录，filesort 代价可忽略（未新增索引，避免写放大） |

### 3.4 V9 索引前后 EXPLAIN ANALYZE 实测（同一影子数据）

```text
-- 不含 V9 索引
-> Limit: 20 row(s)  (cost=1632 rows=20) (actual time=1.66..1.66 rows=20 loops=1)
    -> Sort: last_studied_at DESC, id DESC, limit input to 20 row(s) per chunk  (actual time=1.65..1.66)
        -> Index lookup on explain_enrollments using idx_learning_enrollments_course (course_id=1)
             (actual time=0.161..1.43 rows=1500 loops=1)          -- filesort

-- 含 V9 索引 idx_learning_enrollments_course_studied (course_id, last_studied_at, id)
-> Limit: 20 row(s)  (cost=535 rows=20) (actual time=0.172..0.177 rows=20 loops=1)
    -> Index lookup on ... using idx_learning_enrollments_course_studied (course_id=1) (reverse)
         (actual time=0.171..0.175 rows=20 loops=1)                -- 无 filesort，LIMIT 提前终止

-- status 过滤场景
不含索引：actual time=1.42..1.42，Using filesort
含索引：  actual time=0.145..0.159，Backward index scan + residual filter（无 filesort）
```

> 决策：只加**一个**组合索引（不再加含 `status` 的第二个索引），避免 `last_studied_at` 出现在多个二级索引、放大高频进度上报的写放大（D-L-05/D-L-19）；`status` 三值枚举作为索引回表后 residual filter，在 LIMIT 20 下实测可接受。

### 3.5 迁移与生产应用证据

```text
2026-12-02 22:33:48.022 INFO o.f.core.internal.command.DbMigrate - Migrating schema `campuslearn` to version "9 - learning students paging index"
2026-12-02 22:33:48.102 INFO o.f.core.internal.command.DbMigrate - Successfully applied 1 migration to schema `campuslearn`, now at version v9 (execution time 00:00.053s)
```

- `V9__learning_students_paging_index.sql`：仅 `CREATE INDEX`，不改列/数据（可回滚 `DROP INDEX`）；不触碰 RED-04 订单唯一索引。
- G4 r2 可在 `mvn test`（Flyway 自动应用）与 jar 启动日志中独立复核。

---

## 4. 真实 E2E 自测（jar @18080，local profile，真实 MySQL + Redis）

启动/停止：

```text
$ java -jar campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar --server.port=18080
No active profile set, falling back to 1 default profile: "local"
Flyway: Migrating schema `campuslearn` to version "9 - learning students paging index" → now at version v9
Tomcat started on port 18080 (http)
Started CampusLearnApplication in 8.168 seconds
GET /actuator/health/readiness -> HTTP 200（db/redis/readiness UP）
```

脚本 24 项断言（`%TEMP%\m18-fix-verify\smoke.ps1` / `smoke.log`；教师 token/密码脱敏；测试后数据已清理）：

| # | 覆盖 | 结果 |
| --- | --- | --- |
| 1 | readiness | PASS http=200 |
| 2 | 教师登录（teacher_dev） | PASS 200 role=TEACHER |
| 3-4 | 新增免费试看/非试看章节（含 videoUrl） | PASS 200 chapterId 回显 |
| 5 | 教师视角公开详情：两章 videoUrl 全量 | PASS free/paid URL 均返回 |
| 6-7 | 游客视角（**缓存已由教师预热**）：试看 URL 保留、非试看 URL=null（缓存不泄露） | PASS |
| 8 | 预热后新增章节 → 游客立即看到（BLK-03 create 失效） | PASS newChapterVisible=1 |
| 9 | 预热后更新 videoUrl → 游客立即读到新值（BLK-03 update） | PASS |
| 10 | 预热后删除章节 → 游客立即不可见（BLK-03 delete） | PASS visible=0 |
| 11 | `status=FOO` → 400/1001（MAJ-02） | PASS |
| 12-13 | videoUrl >1024 / ftp 协议 → 400/1001（MAJ-07） | PASS |
| 14-15 | 排序重复 id / 缺 id → 400/1001（MAJ-01） | PASS |
| 16 | 全量排序成功（批量 FIELD UPDATE，7 章） | PASS 200 count=7 |
| 17 | 新增章节后学习档案统计重算（DB：`total_chapters <> 当前未删除章节数` 的行数 = 0；样例 total=7）（MAJ-06） | PASS |
| 18 | 教师端 `/learning/students` 每行 totalChapters=当前章节数（MAJ-06） | PASS total=6 |
| 19 | 销量统计（MIN-05） | PASS paidOrderCount=6 refunded=0 |
| 20 | 临时学生注册/登录 | PASS |
| 21 | **预热课程详情 → enroll → 立即 GET**：DB student_count +1 且 API 立即可见（BLK-03 increment 失效） | PASS dbBefore=2 dbAfter=3 apiAfter=3 |
| 22 | 未开通课程文档 → 403/3003 | PASS |
| 23 | 已开通课程文档 → 200 | PASS |
| 24 | 已开通学习详情 200 | PASS |

```text
SMOKE_SUMMARY total=24 fail=0
CLEANUP | smokeChaptersLeft=0 tempUserLeft=0
dev 复核：course1 active_chapters=5、course11 student_count=2 = enrollments 2、flyway_version=9
```

> 说明：视频 OSS 真实上传未纳入 E2E —— 当前 `.env.local` 无 `OSS_*` 注入（G4 r1 亦未复测，R8），webm/流式/大小写反例由 `FileServiceTest` 覆盖；G4 r2 若有 OSS 环境可按 §4 新增 2 个 `POST /files` 用例复测。

---

## 5. 测试清单（新增/更新，BLK-05 验收对照）

| 测试类 | 用例 | 对应问题 |
| --- | --- | --- |
| `learning/PaymentAutoEnrollTest` | 4（正常新事务/重复回调幂等+人数不重复/失败回滚且支付不受影响/失败后补偿成功） | BLK-01 |
| `course/service/CourseChapterServiceTest` | 13（create/update/listForManage 过滤/reorder 成功+批量/重复 id/缺 id/多 id/已删除 id/超限/删除 force/重复删除/缓存失效/事件发布） | BLK-03/05、MAJ-01、MIN-02/03 |
| `course/service/CourseDocumentServiceTest` | 7（新增；guest/student freePreview 过滤 wrapper 断言、owner teacher 不加过滤、LIMIT 100） | BLK-05 |
| `course/service/CourseContentServiceImplTest` | 3（元数据映射/LIMIT 100/缺文件跳过） | BLK-05、MIN-06 |
| `course/service/CourseStatsServiceImplTest` | 1（DB + 缓存失效） | BLK-03/05 |
| `course/service/CourseQueryServiceTest` | 10（既有 + MAJ-08 裁剪/缓存命中/管理员/非本人教师/学生） | MAJ-08 |
| `course/CourseDetailCacheTest` | 3（预热→章节新增/删除、enroll 人数→立即读） | BLK-03 |
| `course/CourseVideoMaskingApiTest` | 6（MockMvc：游客/本人教师/管理员/其他教师+学生/缓存不泄露/学习详情全量） | MAJ-08 |
| `contract/TeacherLearningApiContractTest` | 31（8 条路径：正常/参数错误/权限错误；含非法 status、videoUrl、排序重复/缺 id/超限、软删 force） | BLK-05、MAJ-01/02/07 |
| `learning/ChapterStatsRecalcTest` | 4（新增章节 total 一致、软删不误完成（再次上报也不误完成）、完成后加章保留 COMPLETED、改标题不动统计） | MAJ-06 |
| `learning/service/LearningOverviewServiceImplTest` | 5（当前章节重算/已完成保持/软删不误完成/非法 status/越权） | MAJ-02/06 |
| `learning/LearningFlowTest` | 17（既有 15 + learning 文档已开通 200 / 未开通 3003） | BLK-05 |
| `learning/domain/LearningProgressMergerTest` | 9（+非终态永不推导 COMPLETED） | MAJ-06 |
| `common/file/service/FileServiceTest` | 12（webm/mp4/RIFF/随机字节/魔数不符/超大小/流式断言/既有头像文档视频用例） | BLK-02、MAJ-03 |
| `course/service/CourseDevDataSeederTest` | 3（种子人数=0） | MAJ-05 |
| 前端 `chapterAdminRules.spec.ts`、`CourseDetailPreview.spec.ts`、`CourseSalesCard.spec.ts` 等 | 347 tests | MAJ-07/08、MIN-12 |

**新增 public 方法测试对照（AGENTS §8）**：`PaymentEnrollmentService.grantPurchase`（集成 4）、`LearningStatsRecalcService.recalculateCourseEnrollments`（集成 4）、`CourseQueryService.detailFresh` 裁剪（单测）、`ObjectStorage.upload(stream)`（单测）、`CourseChapterMapper.updateSortOrders`（契约/集成）、`LearningStatusParser.parse`（单测/契约）、`MybatisTestSupport`/`TestCourseCacheConfig`（测试基础设施，无生产行为）。

---

## 6. 契约 / 文档同步

1. `Implements.md` **v1.3.1**：§4.2 视频直链裁剪口径；§4.7.2/4.7.3 videoUrl ≤1024 + http(s)；§4.7.4 排序去重/≤200/批量；§4.7.5 章节统计口径；§4.8 销量口径（MIN-05）；§17.5 webm EBML + 流式上传；§19.2 自动开通 REQUIRES_NEW；§19.4 全量 videoUrl + 统计口径；§19.9 非法 status 1001 + 统计口径 + V9 索引；§18 CHANGELOG v1.3.1。
2. `docs/openapi/v1.yaml` **v1.3.1**：info.version/description、`ChapterCreateRequest/UpdateRequest.videoUrl` `maxLength+pattern`、`ChapterReorderRequest.maxItems/uniqueItems`、`CourseSalesStats` 字段语义、`StudentProgress` 统计口径、课程详情/学生进度/销量 summary；**路径/字段/枚举集合不变**（`OpenApiConsistencyTest` 绿）。
3. `docs/spec/M1.8-teacher-learning.md` **v0.2**：修复轮语义 §6、AC-T-09～14、V9 数据变更。
4. `docs/decisions.md` **§3.2.1**：D-L-18～22（状态「待 G7 追认」）。
5. `docs/plan/M1.8-tdd.md`：修复任务 T1.8.R1～R10 + 最终计数 58/322、52/347。
6. `docs/01-process.md` M1.8 行、`README.md`、`docs/00-environment.md`、`docs/evidence/M1.8-verification.md`（追加计数说明）同步。
7. **未修改**：`docs/evidence/M1.8-g4-verification.md`、`docs/reviews/M1.8-review.md`、M2 文档（`docs/spec/M2-*`、`docs/plan/M2-tdd.md`）。

---

## 7. 红线自查（RED-01～07）

| 红线 | 结论 |
| --- | --- |
| RED-01 新治理组件/中间件 | 未引入（无 pom 依赖变更；无 MQ/注册中心；事件用 Spring ApplicationEvent） |
| RED-02 MySQL/PG 合并 | 未触碰 |
| RED-03 ai-service 连业务库 | 未触碰（本修复不涉及 ai-service） |
| RED-04 订单唯一索引/下单幂等 | 未修改 `OrderTxService` 幂等/唯一索引；仅 sales 统计口径 SQL（只读聚合）；BLK-01 允许的 payment 事件消费侧改造 |
| RED-05 删除/跳过测试 | 无删除；无 `-DskipTests`/`@Disabled`/`@Ignore`；三次测试 Skipped=0 |
| RED-06 硬编码密钥 | 无（E2E 使用 `.env.local`，证据不打印密码/token） |
| RED-07 synchronized 内远程调用 | 未新增 synchronized；流式上传在 DB 事务外（文件上传接口本身无 DB 事务边界问题，OSS 调用未包在业务事务内） |

---

## 8. 未修项 / G7 接受 / 后续登记

| 项 | 处置 |
| --- | --- |
| **MAJ-04** 默认 `spring.profiles.default=local` | **按任务约定保留**（D-FE-04 已批准，G4 r1 亦列 G7 风险）；G7 需确认生产/交付演示必须显式 `--spring.profiles.active=prod` |
| MIN-01 匿名访问教师 GET 返回 403/2002（契约列 2001） | 已知模式（与 M1.7 N-02 同类），转 G7 接受/后续统一 |
| MIN-07 `enroll` 成功后二次加载课程 | 微优化（固定 2 次查询，无 N+1），转后续；不影响正确性 |
| MIN-08 权限校验加载全章节 | 微优化（固定 1 次），转后续 |
| MIN-09 V8 既有文档统一 `free_preview=0`（预览文档收紧） | 安全收紧，转 G7 接受/迁移说明 |
| MIN-13 章节/文档管理不落审计 | 契约 §13 登记 M4 评估 |
| MIN-14 画像 replay 单实例假设 | D-M1-16/21 已登记，多实例前补分布式锁 |
| MIN-15 默认 OSS bucket 名 | 环境标识（非密钥），M4 前移除默认值 |
| MIN-11 视频 OSS 自动化/E2E | 单测已覆盖魔数/流式/大小；真实 OSS 上传待 G4 r2 有 OSS 环境时补（G4 r1 R8 同） |
| 视频防盗链/签名 URL | M4 硬化（D-L-18 已完成公开接口不下发非试看直链的安全默认） |
| 退款回收学习权 | D-L-01 已知缺口（M2/M3 用退款事件补） |

---

## 9. 工作区与建议

- 改动文件统计（`git status --short`）：**62 个文件**（45 修改 + 17 新增，含本证据文件）；`git diff --stat`：+1,465 / −321 行（不含新增文件行数）。
- **未 git commit**（按要求由 Lead 统一提交与门禁）；未 `git add/checkout/reset`。
- 构建产物（`target/`、`frontend/dist/`）在 `.gitignore` 内，不入库。
- **建议进入 G4 r2**：BLK-01～05 全部修复、MAJ-01/02/03/05/06/07/08 同轮修复；后端 322 tests / 前端 347 tests 0 fail 0 skip；EXPLAIN 与 V9 证据可独立复跑；剩余风险集中在任务约定保留的 MAJ-04 与已知 MIN 项（需 G7 书面接受）。
