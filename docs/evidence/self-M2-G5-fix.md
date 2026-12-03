# M2 G5 修复自证（ai-service 侧：MAJ-01 / MAJ-06 + 评测报告加强）

> 执行者：M2 G5 修复 Agent（ai-service 侧，独立于 G5 审查上下文）。
> 时间：2026-12-03 22:28–23:00（Asia/Shanghai）。
> 依据：`docs/reviews/M2-review.md`（MAJ-01/MAJ-06/MAJ-04 部分、G7-02/G7-06）、`docs/spec/M2-eval-set.md`、`docs/spec/M2-ai-chat.md`、`AGENTS.md` §6/§7/§8。
> 写作用域（严格）：`ai-service/**`、`scripts/eval-m2.ps1`、`docs/evidence/M2-eval-report.md`、本文件。**未改**业务/前端/契约/规范文档，**未 git commit**；工作区中 `campuslearn-core/**`、`frontend/**` 的其他改动由并行修复任务完成，本任务未触碰。
> 结论：G5 审查的 ai-service 侧两项 major **已修复并有回归测试锁定**；评测报告新增 primary/strict 双口径；`mvnw clean verify` **256 tests 全绿（无回归）**；真实 Round 5 复跑三项门禁 PASS（P 引用 100%、无引用 0、N 兜底 100%）。

---

## 1. MAJ-01：咨询意图检测重写为可解释评分规则

### 1.1 原问题（G5 审查 §1.2 MAJ-01 / §4 G7-02）

- 原实现为 22 条按 N 集 26 条语义逐条拟定的关键词/正则，命中即短路检索+模型；未见咨询表述仅命中 **2/25（8%）**、未见技术问题误判 **7/21（33%）**（如 `Windows 上如何配置 JDK 环境变量`、`Linux 下如何查看 MySQL 的慢查询日志`、`Spring 事务源码中...`、`Spring Boot 入门项目如何配置数据源`、`在 Mac 上启动 MySQL 报错怎么办`、`操作系统中的死锁条件`）。
- 命中后在缓存/检索/模型前直接返回“未找到可靠内容”，误判会让合法技术问答不可答。

### 1.2 新模型（`ConsultationIntentDetector`）

| 项 | 值 |
| --- | --- |
| 强服务意图信号 | 26 组 × **5 分**（购买/价格/退款/发票、零基础/先修、转行/在职/人群、学习周期/学时、理论实操占比、持续更新/过时、大纲/目录、讲义/课件/资料/试看、数据集/源码获取、补学/跟不上、重点难点/核心必学、阶段自测、系统支持、入门进阶难度、作品集/求职/就业/岗位/简历、证书/答疑/老师/讲师/授课、推荐进阶、匹配度/企业实际、只教调用/底层原理、学完能达到什么程度、一节课/碎片化、跳过/按顺序） |
| 课程语境信号 | 2 组 × **3 分**（这门课/本课程/课程内容/课程里面/课程会…；学完/学习这门…） |
| 弱服务词 | 1 组 × **1 分**（课程/学习/资料/推荐/更新/目录/章节/大纲/案例/项目/系统/支持/入门/进阶/高阶/难度/适合/周期/人群） |
| 技术词抑制 | 3 组（编程/工程词、英文技术词、操作系统词），每组命中 **−2 分**，总扣分**封顶 3** |
| 判定 | `score = serviceScore − min(techScore, 3)`，**`score ≥ 5` 才判定咨询意图** |
| 可解释性 | `evaluate(question)` 返回 `IntentDecision{consultation, score, serviceScore, techPenalty, serviceSignals[], techSignals[]}`；ChatService 只在 consultation=true 时短路 |
| 反硬编码 | 产品代码不包含任何整句评测问题；规则全部为通用服务语义词/短语（26+2+1+3 组），新增表述只需补通用词 |

设计要点：
- 技术词抑制解决“合法技术问题被误杀”：如 `老师，Spring 事务隔离级别怎么配置？` 中「老师」×5 分被 Spring/事务/隔离级别/配置等技术词扣满 3 分 → 2 < 5，**不短路，继续走 RAG**。
- 抑制分封顶解决“含技术词的合法咨询被误杀”：如 N-19 `课程里面的代码案例，支持哪些系统（Windows/Mac/Linux）？` 服务分 9、技术扣分封顶 3 → 6 ≥ 5，**仍判定咨询**。
- 弱服务词单独不够阈值：`Redis 常用数据类型分别适合什么业务场景？`（P 集）服务分 2 → 不判定。

### 1.3 未见测试集与结果

未见集写入 `ai-service/src/test/java/com/campuslearn/ai/chat/intent/ConsultationIntentDetectorTest.java`（规则拟定前构造，另含 G5 要求的新服务表述）：

| 集合 | 条数 | 判定目标 | 实测 |
| --- | --- | --- | --- |
| 未见正例（N 语义改写/新表述：退款/发票/证书/就业/岗位/简历/答疑/试看/回放/直播录播/有效期/开发票…） | **28** | 召回 ≥ 90% | **28/28 = 100%**（G5 基线 2/25=8%） |
| 未见过技术负例（G5 审查 7 条误判例 + 用户指定 5 条 + 常见技术问题） | **26** | 误判率 ≤ 5% | **0/26 = 0%**（G5 基线 7/21=33%） |
| 评测集 N 集自检 | 26 | 26/26 命中 | **26/26** |
| 评测集 P 集自检 | 74 | 74/74 不命中 | **0/74 误判** |

测试类新增/更新 6 个用例：`allNQuestionsDetected`、`noPQuestionFalselyDetected`、`unseenConsultationRecallMeetsTarget`、`unseenTechnicalFalsePositiveRateMeetsTarget`、`decisionsAreExplainable`、`ruleBoundaries`。其中 `decisionsAreExplainable` 断言：更新类问题命中 `UPDATE/TRADE` 标签且 0 技术词；技术问题 serviceScore=0；「老师+技术词」被抑制；N-19 技术词封顶不误杀；null/空白返回 0 分。

真实评测验证（Round 5）：N 集 26/26 仍走兜底（P50=7ms/P95=12ms，未白耗检索/模型），P 集 74/74 正常回答、0 误判。

---

## 2. MAJ-06：低置信缓存 key 跨课程/跨可访问范围泄露修复

### 2.1 原问题（G5 审查 §1.2 MAJ-06 / §4 G7-06）

`ai:lowconf:{courseId|global}:{sha256(question)}`：无 `courseId` 时所有用户共享 `global` key，但缓存兜底 FAQ 是按**该用户 accessibleCourseIds** 选出的课程级 FAQ。FAQ 库有内容后，可访问范围不同的 B 用户可能拿到 A 用户范围课程的 FAQ 兜底；同时 10min TTL 内 FAQ 变更不可见（设计行为，未变）。

### 2.2 新 key 规则（`LowConfidenceCache`）

| 场景 | key | 说明 |
| --- | --- | --- |
| 有 courseId | `ai:lowconf:{courseId}:{sha256(normalized question)}` | **保持 T2.7 口径不变**（课程作用域已限定） |
| 无 courseId | `ai:lowconf:global:{scopeHash}:{sha256(normalized question)}` | `scopeHash = sha256(sorted(distinct(accessibleCourseIds)) 逗号连接)` 的前 **16 位小写 hex** |

示例（离线复算）：`accessibleCourseIds=[1..6]` → scopeHash `93c69ba5671e3779`；`[1,2,3,4,5]` → `b726eed184cea30d`；`[1]` → `6b86b273ff34fce1`。同一问题 + 同一范围才命中；不同范围 key 不同、不共享；范围顺序/重复归一化（`[A,B]` 与 `[B,A,A]` 同 key）。

### 2.3 代码改动

- `LowConfidenceCache.get/put/buildKey` 增加 `List<Long> accessibleCourseIds` 参数；新增 `scope(...)`、`scopeHash(...)`（`QuerySanitizer.hash` 复用，16 hex 截断）。
- `ChatService.doChat` 把已计算的 `accessible`（distinct 后）传入缓存读写；低置信首问 `put` 同样传范围；日志 scope 不打印用户问题。
- 旧版本 `global:{64hex}` key 不再命中，TTL 600s 内自然过期，无迁移；`ChatTestBase` 清理 `ai:lowconf:*` 仍覆盖新 key。
- 契约文档 `docs/spec/M2-ai-chat.md:251` 仍描述旧 key 口径——超出本次写作用域，已登记残余风险交 G8 回填。

### 2.4 测试（真实 PG test 库 + 真实 Redis db1）

单测 `LowConfidenceCacheTest`（11 用例，原 8）：courseId key 格式/归一化、无 courseId 的 `global:{16hex}:{64hex}` 格式、scopeHash 排序去重与不同范围不同、get/put 按范围 key、JSON 往返/TTL/损坏/Redis 异常/开关关闭/无敏感字段。
集成测试 `LowConfidenceCacheIntegrationTest`（7 用例，原 5）：

| 用例 | 断言 |
| --- | --- |
| `firstLowConfidenceCachesAndHitSkipsRetrievalAndModel` | 首问写缓存+质量数据；命中不调检索/模型、不重复落库 |
| `normalAnswerIsNotCached` | 正常回答不缓存 |
| `normalizedQuestionVariantsShareCache` | 归一化后同问题共享缓存 |
| `courseScopeSeparatesCacheEntries` | 不同 courseId 不互相命中 |
| `globalScopeIsolatedByAccessibleScope`（新增） | 无 courseId：同问题不同可访问范围 → 2 次检索/2 条质量数据/不同 key（**G5 MAJ-06 核心回归**）；同范围 → 命中不重复检索 |
| `globalScopeNormalizesAccessibleCourseOrder`（新增） | `[A,B]` 与 `[B,A,A]` 归一化同 scope → 命中 |
| `courseScopedCacheIgnoresAccessibleScopeVariation`（新增） | courseId 场景不受可访问范围变化影响（保持 T2.7 语义） |

`ChatServiceTest` 新增 `lowConfidenceCacheUsesAccessibleScopeWhenCourseIdAbsent`（无 courseId 时缓存读写携带 accessible 范围），并同步更新既有 mock 签名；`LowConfidenceCacheDisabledIntegrationTest` 同步 key 断言。

---

## 3. MAJ-04（部分）：评测报告加强（strict 引用命中 + per-course 覆盖）

`scripts/eval-m2.ps1` 改动（**不改门禁口径/阈值/评测集**）：

1. 逐条 P 判定新增 **strict citation hit**（辅助）：`citation.title` 全等 + 期望 `chunk_keywords`/`answer_keywords` 至少一个在 `citation.snippet` 或 `answer` 中**字面命中**；结果 JSON 的 `judge` 记录 `strict_citation_hit`、命中关键词列表、`citations[].snippet`。
2. 指标新增 `p.strict_citation_hit / strict_citation_hit_rate` 与 `p.per_course[]`（每课程条数、primary/strict 命中数与命中率）。
3. 报告：§2 质量门禁表保留原三项（100% / 0 / 100% 口径不变）并追加 strict 说明；§3 总览表新增 strict 列；§3.1 按课程表新增 primary/strict 引用覆盖列；§9 已知限制更新 strict 定义与“仍非语义判定”的边界；§8 JSON 摘要自动含 strict/per-course。
4. 日志与报告均同时输出 primary/strict，不伪造、不选择性披露（strict 与 primary 本轮同为 100%，原因见报告 §12.3 与下节）。

Round 5 实测：

| 指标 | 结果 |
| --- | --- |
| P 引用命中率（primary，门禁） | **100.00%（74/74）** |
| P strict 引用命中率（辅助） | **100.00%（74/74）** |
| P 无引用率（门禁） | **0.00%（0/74）** |
| N 兜底正确率（门禁） | **100.00%（26/26，NONE=26）** |
| 逐课程引用覆盖（course1–6） | primary/strict 均 13/13、12/12、12/12、12/12、13/13、12/12 |
| answer 关键词（≥2）通过率（辅助） | 66.22%（49/74；any-hit 95.95%） |
| 延迟 | P P50=6990ms/P95=11304ms；N P50=7ms/P95=12ms；全部 P95=10651ms；单条最长 14406ms |
| 迭代次数 | **1 轮达标**（Round 5 首跑即 PASS，无额外调优轮） |

strict 指标诚实解读（写入报告 §12.3）：本轮 74/74 中 73 条为 chunk/answer 关键词同时在文本命中、1 条仅 chunk 关键词命中；因 `answer` 常含期望术语且语料为“每课程 1 篇 KB 文档”，strict 与 primary 区分度有限，**不能单独证明 chunk 级精确定位**。另从 Round 5 原始 JSON 离线复算更细的片段覆盖作为辅助观察（不写入脚本、不参与门禁）：`citation.snippet` 至少命中 1 个期望 chunk_keyword 的题目 56/74（75.68%），整体 chunk_keyword 覆盖率 104/241（43.15%），逐课程 10/13、9/12、9/12、10/12、8/13、10/12。

---

## 4. 验证证据（真实运行）

### 4.1 ai-service 构建 + 全量测试

```
cd ai-service; .\mvnw.cmd clean verify
...
[INFO] Tests run: 256, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  52.943 s
```

- 基线（G5 审查引用 G4 fresh 报告）：**247 tests**；本轮 **256 tests（+9）**，0 fail/0 error/0 skip，**无回归**。
- 增量构成：`ConsultationIntentDetectorTest` 3→6（+3）、`LowConfidenceCacheTest` 8→11（+3）、`LowConfidenceCacheIntegrationTest` 5→7（+2）、`ChatServiceTest` +1（范围传递）。
- jar：`ai-service/target/ai-service-0.1.0-SNAPSHOT.jar` 构建于 2026-12-03 22:36:56。

### 4.2 真实评测 Round 5（`.\scripts\eval-m2.ps1 -Round 5`）

- 评测集 100 条（P=74/N=26）；2026-12-03 22:37:38 → 22:46:34（启动 11s + 评测 523s）；真实 DashScope qwen-plus + text-embedding-v3；语料 ACTIVE 文档 6 / chunk 63（pgvector 实测）。
- 结果：P 引用命中 74/74、无引用 0、N 兜底 26/26；strict 74/74；HTTP 失败 0；traceId 一致 100/100；`MODEL_FAILED=0`、`RETRIEVAL_FAILED=0`、低置信缓存命中 0（评测串行无重复低置信 query）。
- 报告：`docs/evidence/M2-eval-report.md` §1–§10 为脚本自动生成（Round 5），§11 保留 T2.14 修复轮历史记录，§12 为本轮 G5 修复说明与 primary/strict 指标。
- 原始 JSON/日志：`%TEMP%\m2-eval\results-round5-20261203-223738.json`、`eval-20261203-223738.log`。

### 4.3 复现命令

```powershell
. .\scripts\mvn-env.ps1
# 1) ai-service 构建 + 全量测试（256 tests）
Push-Location ai-service; .\mvnw.cmd clean verify; Pop-Location
# 2) 真实评测 Round 5（重新生成报告 §1–§10；§11/§12 需按本轮方式追加）
.\scripts\eval-m2.ps1 -Round 5
```

---

## 5. 改动文件清单（本任务写作用域内）

| 文件 | 变更 |
| --- | --- |
| `ai-service/src/main/java/com/campuslearn/ai/chat/intent/ConsultationIntentDetector.java` | 重写为评分规则 + `IntentDecision` 可解释结果 + 规则/阈值注释（`+191/−50`） |
| `ai-service/src/test/java/com/campuslearn/ai/chat/intent/ConsultationIntentDetectorTest.java` | N/P 自检保留 + 未见正例 28/负例 26 + 可解释性/边界用例 |
| `ai-service/src/main/java/com/campuslearn/ai/chat/cache/LowConfidenceCache.java` | key 增加 scopeHash 维度（MAJ-06），get/put/buildKey 签名与注释 |
| `ai-service/src/main/java/com/campuslearn/ai/chat/ChatService.java` | 缓存读写传 accessible 范围；注释同步 |
| `ai-service/src/test/java/com/campuslearn/ai/chat/ChatServiceTest.java` | 缓存 mock/verify 适配 + 范围传递用例 |
| `ai-service/src/test/java/com/campuslearn/ai/chat/cache/LowConfidenceCacheTest.java` | key/scopeHash/读写范围单测（11 用例） |
| `ai-service/src/test/java/com/campuslearn/ai/chat/LowConfidenceCacheIntegrationTest.java` | 跨 scope 隔离/同 scope 归一化/courseId 不受影响（7 用例） |
| `ai-service/src/test/java/com/campuslearn/ai/chat/LowConfidenceCacheDisabledIntegrationTest.java` | key 断言适配 |
| `scripts/eval-m2.ps1` | strict citation hit + per-course 引用覆盖（门禁口径不变） |
| `docs/evidence/M2-eval-report.md` | Round 5 自动报告 + §11 历史记录 + §12 G5 修复说明 |
| `docs/evidence/self-M2-G5-fix.md` | 本文件 |

`git diff --stat`（上述代码/脚本）：9 files changed, +687/−183（另含本文件与报告）。未 `git commit`。

---

## 6. 残余风险与边界（交 G6/G7）

1. **未见集为自拟**：28 正/26 负由修复 Agent 在规则拟定前构造，非独立第三方 holdout；虽然规则为通用服务语义词、未硬编码评测问题，仍需 G7 以真实用户表述继续抽样（建议纳入后续人工抽检/FAQ 运营语料）。
2. **仍为规则分类而非模型分类**：新表述、歧义句（如“课程里的 Redis 缓存怎么实现”类技术+课程混合问）可能漏判/误判；N/P 自检 + 未见集回归已入 CI，后续规则调整必须保持 26/26、0/74 与未见集门槛。
3. **strict 区分度有限**：如报告 §12.3 所述，本轮 strict 与 primary 同为 100%，不能替代 chunk 级精确定位与人工抽检（G7-01 仍未完成）；片段覆盖辅助统计仅作观察。
4. **契约文档未同步**：`docs/spec/M2-ai-chat.md:251`（Spec §8.4）仍写旧 key `ai:lowconf:{courseId|global}:{...}`；按任务边界未改规范文档，已登记交 G8 回填为 scopeHash 口径。
5. **缓存兼容/时效**：旧 `global:{qHash}` key 不再命中（TTL 自然过期，无迁移）；FAQ 变更 10min TTL 内不可见为设计行为（MAJ-06 修复只解决跨范围隔离，未承诺 FAQ 实时失效）。
6. **评测门禁未变**：strict/per-course 为辅助指标，不改变已批准的 M2-eval-set §1.1 三项门禁；未调整阈值、未修改评测集、未跳过任何测试（RED-05 未触碰）。
7. **并行改动**：工作区中 `campuslearn-core/**`、`frontend/**` 的修改由其他修复任务产生，本任务未触碰、未验证、未 commit；本文件结论仅覆盖 ai-service 侧与评测脚本。

---

_自证人：M2 G5 修复 Agent（ai-service 侧）。构建/评测命令与回显见 §4；本文件与 `docs/evidence/M2-eval-report.md` §12 为交付证据。_
