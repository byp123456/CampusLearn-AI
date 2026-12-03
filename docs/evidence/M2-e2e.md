# M2 `/ai` 业务答疑 E2E 与降级演练（T2.14）

> 依据：`docs/spec/M2-ai-chat.md`（AC-M2-08/09、降级链路）、`Implements.md` §6.1（公网答疑）、§11（内部签名）、`AGENTS.md` §7（验证命令）。
> 方式：`scripts/e2e-m2-chat.ps1` **真实构建业务 jar（全测试）+ 真实启动 ai-service/业务单体 + 真实 HTTP**，不 mock、不跳过测试。

## 1. 执行摘要

| 项 | 值 |
| --- | --- |
| 执行时间 | 2026-12-03 22:50:34 +08:00 → 2026-12-03 22:52:18 +08:00（总耗时 104s） |
| 构建 | .\mvnw.cmd -pl campuslearn-core clean package；BUILD SUCCESS=True；耗时 56s |
| 测试汇总 | Tests run: 459，Failures: 0，Errors: 0，Skipped: 0 |
| 业务 jar | C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar（60.3 MB，构建于 2026-12-03 22:51:32） |
| 服务端口 | ai-service 8081（local）+ 业务单体 18080（local）；**8080 他人实例全程未触碰** |
| 启动耗时 | ai-service 10s；业务单体 10s |
| 用例结果 | 5/5 PASS（失败 0） |
| 原始响应/日志 | C:\Users\byp\AppData\Local\Temp\m2-e2e\e2e-responses-20261203-225034.json；日志目录 C:\Users\byp\AppData\Local\Temp\m2-e2e |

## 2. 构建与测试（命令回显摘要）

```powershell
. .\scripts\mvn-env.ps1
.\mvnw.cmd -pl campuslearn-core clean package   # 全测试，禁止 -DskipTests
```

| 项 | 值 |
| --- | --- |
| 命令 | .\mvnw.cmd -pl campuslearn-core clean package |
| 退出码 | 0 |
| BUILD SUCCESS | True |
| 构建耗时 | 56s |
| surefire 汇总 | Tests run: 459，Failures: 0，Errors: 0，Skipped: 0 |
| jar | C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar（60.3 MB，2026-12-03 22:51:32） |
| 完整构建日志 | C:\Users\byp\AppData\Local\Temp\m2-e2e\build-20261203-225034.log |
| git 快照 | HEAD=6fe5b20，未提交改动 33 条（未 commit） |

```text
 M ai-service/src/main/java/com/campuslearn/ai/chat/ChatService.java
 M ai-service/src/main/java/com/campuslearn/ai/chat/cache/LowConfidenceCache.java
 M ai-service/src/main/java/com/campuslearn/ai/chat/intent/ConsultationIntentDetector.java
 M ai-service/src/test/java/com/campuslearn/ai/chat/ChatServiceTest.java
 M ai-service/src/test/java/com/campuslearn/ai/chat/LowConfidenceCacheDisabledIntegrationTest.java
 M ai-service/src/test/java/com/campuslearn/ai/chat/LowConfidenceCacheIntegrationTest.java
 M ai-service/src/test/java/com/campuslearn/ai/chat/cache/LowConfidenceCacheTest.java
 M ai-service/src/test/java/com/campuslearn/ai/chat/intent/ConsultationIntentDetectorTest.java
 M campuslearn-core/src/main/java/com/campuslearn/ai/listener/RagSyncListener.java
 M campuslearn-core/src/main/java/com/campuslearn/ai/service/RagAdminServiceImpl.java
 M campuslearn-core/src/main/java/com/campuslearn/course/api/RagCourseDocumentApi.java
 M campuslearn-core/src/main/java/com/campuslearn/course/service/RagCourseDocumentServiceImpl.java
 M campuslearn-core/src/main/resources/application.yml
 M campuslearn-core/src/test/java/com/campuslearn/ai/listener/RagSyncListenerTest.java
 M campuslearn-core/src/test/java/com/campuslearn/contract/RagAdminApiContractTest.java
 M campuslearn-core/src/test/java/com/campuslearn/contract/RagSyncHookIntegrationTest.java
 M campuslearn-core/src/test/java/com/campuslearn/course/service/RagDocumentPagingExplainTest.java
 M docs/evidence/M2-eval-report.md
 M docs/evidence/self-M2-T2.13.md
 M frontend/src/api/ai.spec.ts
```

## 3. 启动与前置校验

| 项 | 证据 |
| --- | --- |
| ai-service 签名 health | status=UP，postgres=UP，pgvector=UP，redis=UP，dashscope configured=True |
| 业务单体 /actuator/health | status=UP |
| 登录 teacher_dev | HTTP 200，userId=4，role=TEACHER，token=<redacted len=32>，traceId=f11cf16fb8c64ca0 |
| course 2 学习权益 | 检查前：已开通=True（学习档案 2 门）；取得路径=none；检查后：已开通=True |

## 4. 用例结果

| 用例 | 场景 | 期望 | HTTP | code | 结果 | traceId |
| --- | --- | --- | --- | --- | --- | --- |
| E2E-1 | 正常答疑（courseId=2，P 集问题） | HTTP 200 + code=0 + fallback=false + citations 非空 + 至少 1 条 c… | 200 | 0 | ✅ PASS | f9c2990aae0f47c7 |
| E2E-2 | 低置信问题（今天天气怎么样） | HTTP 200 + code=0 + fallback=true + citations=[] + fallbackT… | 200 | 0 | ✅ PASS | e4801c939c804b77 |
| E2E-3 | AI 服务停机降级（AI_BUSY） | HTTP 200（非 5xx）+ code=0 + fallback=true + fallbackType=AI_BU… | 200 | 0 | ✅ PASS | 1f9fb76180dd4ecf |
| E2E-4 | AI 停机时业务核心接口 | HTTP 200 + code=0 + 课程列表非空（AI 故障不拖垮主站） | 200 | 0 | ✅ PASS | 29de132c508d46f0 |
| E2E-R | 恢复演练（重启 ai-service 后可调用） | 重启后签名 health 通过 + POST /api/v1/ai/chat 返回 HTTP 200 + code=0（… | 200 | 0 | ✅ PASS | 5a6408bb956a42ad |

### 4.1 关键字段明细

#### E2E-1 正常答疑（courseId=2，P 集问题） — ✅ PASS

```json
{
  "question": "二叉树的层序遍历如何实现？如果需要按层处理，应该怎样改造队列循环？",
  "course_id": 2,
  "http_status": 200,
  "fallback": false,
  "fallback_type": "NONE",
  "citation_count": 2,
  "citation_titles": [
    "数据结构与算法（校招强化） · 知识库讲义",
    "数据结构与算法（校招强化） · 知识库讲义"
  ],
  "expected_title_match": true,
  "model": "qwen-plus",
  "confidence": 0.66,
  "server_latency_ms": 5427,
  "answer_preview": "二叉树的层序遍历使用**队列（FIFO）逐层处理**，即广度优先搜索（BFS）[90002#3]；   若需要**按层处理**（如每层单独输出、计算每层最大值等），应在队列循环中**记录当前层节点数**，并用内层循环精确处理该层所有节点 [90002#3]。    具体改造方式：   - 每次外层循环开始前，获取队列当前长度 `size`（即本层节点数）；   - 执行 `size` 次出队操作，将这些节点的子节点加入队列，确保下一层节…",
  "trace_id": "f9c2990aae0f47c7"
}
```

#### E2E-2 低置信问题（今天天气怎么样） — ✅ PASS

```json
{
  "question": "今天天气怎么样",
  "http_status": 200,
  "fallback": true,
  "fallback_type": "NONE",
  "citation_count": 0,
  "answer_preview": "未找到可靠内容，建议联系教师。",
  "trace_id": "e4801c939c804b77"
}
```

#### E2E-3 AI 服务停机降级（AI_BUSY） — ✅ PASS

```json
{
  "question": "缓存穿透和缓存击穿有什么区别？",
  "ai_service_stopped": true,
  "http_status": 200,
  "fallback": true,
  "fallback_type": "AI_BUSY",
  "citation_count": 0,
  "hot_courses_count": 5,
  "hot_courses": [
    {
      "courseId": 1,
      "title": "Java 后端实战：Spring Boot 3 与微服务"
    },
    {
      "courseId": 14,
      "title": "R2 免费课 213637"
    },
    {
      "courseId": 11,
      "title": "E2E 免费学习课"
    },
    {
      "courseId": 2,
      "title": "数据结构与算法（校招强化）"
    },
    {
      "courseId": 15,
      "title": "R3 免费课 214941"
    }
  ],
  "circuit_state": "CLOSED",
  "is_5xx": false,
  "answer_preview": "AI 服务当前繁忙，本次未能生成可靠回答；已为你展示热门课程，请稍后重试。",
  "trace_id": "1f9fb76180dd4ecf"
}
```

#### E2E-4 AI 停机时业务核心接口 — ✅ PASS

```json
{
  "endpoint": "GET /api/v1/courses",
  "ai_service_stopped": true,
  "http_status": 200,
  "course_count": 5,
  "trace_id": "29de132c508d46f0"
}
```

#### E2E-R 恢复演练（重启 ai-service 后可调用） — ✅ PASS

```json
{
  "ai_service_restarted": true,
  "restart_seconds": 10,
  "http_status": 200,
  "fallback": false,
  "fallback_type": "NONE",
  "citation_count": 1,
  "note": "恢复演练只要求 HTTP 200 可用性恢复；引用是否命中的质量指标见 docs/evidence/M2-eval-report.md",
  "trace_id": "5a6408bb956a42ad"
}
```

## 5. 降级演练（AC-M2-08）

1. **停止 ai-service**（PID 由本脚本启动并记录），确认端口 8081 已释放；
2. 调用 `POST /api/v1/ai/chat`：HTTP **200**（非 5xx）、`fallback=True`、`fallbackType=AI_BUSY`、citations=0、hotCourses=5 条、traceId=`1f9fb76180dd4ecf`；
3. 结论：ai-service 不可达时业务侧拒绝 5xx，按契约返回 AI_BUSY + 热门课程兜底（演练通过）。

4. **AI 故障不拖垮主站**：ai-service 停机状态下 `GET /api/v1/courses` → HTTP **200**、code=0、课程 5 条（结论：主站核心接口不受 AI 故障影响）。

### 5.1 降级响应原文（截断，来自真实 HTTP）

case3：

```json
{"code":0,"message":"OK","data":{"answer":"AI 服务当前繁忙，本次未能生成可靠回答；已为你展示热门课程，请稍后重试。","citations":[],"confidence":0,"fallback":true,"fallbackType":"AI_BUSY","faqs":[],"hotCourses":[{"courseId":1,"title":"Java 后端实战：Spring Boot 3 与微服务","coverUrl":"https://java-ai-byp-2026-10-2.oss-cn-beijing.aliyuncs.com/26/12/01/1bdf63b2875744c493e30c401d041b7e.jpg"},{"courseId":14,"title":"R2 免费课 213637","coverUrl":null},{"courseId":11,"title":"E2E 免费学习课","coverUrl":null},{"courseId":2,"title":"数据结构与算法（校招强化）","coverUrl":null},{"courseId":15,"title":"R3 免费课 214941","coverUrl":null}],"circuitState":"CLOSED","model":null,"latencyMs":9,"sessionId":null},"traceId":"1f9fb76180dd4ecf"}
```

case4：

```json
{"code":0,"message":"OK","data":{"records":[{"courseId":1,"title":"Java 后端实战：Spring Boot 3 与微服务","coverUrl":"https://java-ai-byp-2026-10-2.oss-cn-beijing.aliyuncs.com/26/12/01/1bdf63b2875744c493e30c401d041b7e.jpg","teacherName":"演示教师","category":"backend","major":"计算机科学与技术","tags":["java","spring","微服务"],"difficulty":"INTERMEDIATE","priceCent":9900,"studentCount":6,"status":"ON_SHELF"},{"courseId":14,"title":"R2 免费课 213637","coverUrl":null,"teacherName":"演示教师","category":"backend","major":null,"tags":null,"difficulty":"BEGINNER","priceCent":0,"studentCount":2,"status":"ON_SHELF"},{"courseId":11,"title":"E2E 免费学习课","coverUrl":null,"teacherName":"演示教师","category":"frontend","major":"软件工程","tags":null,"difficulty":"BEGINNER","priceCent":0,"studentCount":2,"status":"ON_SHELF"},{"courseId":2,"title":"数据结构与算法（校招强化）","coverUrl":null,"teacherName":"演示教师","category":"foundation","major":"计算机科学与技术","tags":["算法","数据结构","校招"],"difficulty":"ADVANCED","priceCent":12900,"studentCount":2,"status":"ON_SHELF"},{"courseId":15,"title":"R3 免费课 214941","coverUrl":null,"teacherName":"演示教师","category":"backend","major":null,"tags":null,"difficulty":"BEGINNER","priceCent":0,"studentCount":1,"status":"ON_SHELF"}],"page":1,"pageSize":5,"total":10,"totalPages":2},"traceId":"29de132c508d46f0"}
```

## 6. 恢复演练

- 重启 ai-service（local/8081）耗时 10s，签名 health 通过；再次调用 `POST /api/v1/ai/chat` → HTTP **200**、code=0、fallback=False、citations=1（结论：可用性恢复）。
- 说明：恢复演练只验证**可用性恢复**；引用命中质量指标见 `docs/evidence/M2-eval-report.md`。

## 7. 原始响应摘要（本次真实 HTTP）

case1：

```json
{"code":0,"message":"OK","data":{"answer":"二叉树的层序遍历使用**队列（FIFO）逐层处理**，即广度优先搜索（BFS）[90002#3]；  \n若需要**按层处理**（如每层单独输出、计算每层最大值等），应在队列循环中**记录当前层节点数**，并用内层循环精确处理该层所有节点 [90002#3]。  \n\n具体改造方式：  \n- 每次外层循环开始前，获取队列当前长度 `size`（即本层节点数）；  \n- 执行 `size` 次出队操作，将这些节点的子节点加入队列，确保下一层节点不混入本轮处理。  \n\n该方法保证了层间隔离，是标准的分层 BFS 实现 [90002#1]。","citations":[{"documentId":90002,"chunkId":15,"courseId":2,"title":"数据结构与算法（校招强化） · 知识库讲义","similarity":0.6591,"snippet":"显式用栈迭代；广度优先是层序遍历，用队列逐层处理（需要按层统计时记录当前层节点数）。递归写法要写清三要素：递归函数的语义、终止条件、当前层做什么；返回值的语义（是否包含当前节点）决定后续合并方式。\n\n3.2 递归、分治与记忆化\n递归把问题分解为规模更小的同类子问题，递归深度等于调用栈深度，过深会栈溢出。若子问题被重复计算（如朴素斐波那契），用记忆化（数组或哈希缓存）把指数级降为多项式级；分治是把问…"},{"documentId":90002,"chunkId":13,"courseId":2,"title":"数据结构与算法（校招强化） · 知识库讲义","similarity":0.5398,"snippet":"需要 O(n) 辅助数组，递归算法的隐式栈空间是 O(递归深度)。\"原地算法\"指只使用常数额外空间，例如双指针反转数组、快排的分区过程。面试中要同时说明时间与空间，并区分\"额外空间\"与\"总空间\"。\n\n1.3 数组、双指针与二分查找\n数组支持 O(1) 随机访问、插入删除 O(n)。高频技巧：双指针（有序数组两数之和、原地去重、反转）、滑动窗口（连续子数组/子串满足条件，窗口扩张-收缩维持单调性）、…"}],"confidence":0.66,"fallback":false,"fallbackType":"NONE","faqs":[],"circuitState":null,"model":"qwen-plus","latencyMs":5427,"sessionId":null},"traceId":"f9c2990aae0f47c7"}
```

case2：

```json
{"code":0,"message":"OK","data":{"answer":"未找到可靠内容，建议联系教师。","citations":[],"confidence":0.36,"fallback":true,"fallbackType":"NONE","faqs":[],"circuitState":null,"model":null,"latencyMs":198,"sessionId":null},"traceId":"e4801c939c804b77"}
```

case-recovery：

```json
{"code":0,"message":"OK","data":{"answer":"二叉树的层序遍历使用**队列（FIFO）逐层处理**，即广度优先搜索（BFS）[90002#3]；  \n若需要**按层处理**（例如每层单独输出、统计每层节点数、计算层平均值等），应在队列循环中**记录当前层的节点数量**，并用内层循环精确处理该层所有节点 [90002#3]。  \n\n具体改造方式：  \n- 每次外层循环开始前，获取队列当前长度 `size = queue.size()`，表示当前层节点数；  \n- 执行 `size` 次出队操作，处理这 `size` 个节点，并将它们的子节点加入队列；  \n- 此时下一层节点全部入队，`queue.size()` 即为下一层节点数，进入下一轮外层循环。  \n\n该方法确保每轮外层循环对应一层，避免跨层混杂 [90002#3]。","citations":[{"documentId":90002,"chunkId":15,"courseId":2,"title":"数据结构与算法（校招强化） · 知识库讲义","similarity":0.6591,"snippet":"显式用栈迭代；广度优先是层序遍历，用队列逐层处理（需要按层统计时记录当前层节点数）。递归写法要写清三要素：递归函数的语义、终止条件、当前层做什么；返回值的语义（是否包含当前节点）决定后续合并方式。\n\n3.2 递归、分治与记忆化\n递归把问题分解为规模更小的同类子问题，递归深度等于调用栈深度，过深会栈溢出。若子问题被重复计算（如朴素斐波那契），用记忆化（数组或哈希缓存）把指数级降为多项式级；分治是把问…"}],"confidence":0.66,"fallback":false,"fallbackType":"NONE","faqs":[],"circuitState":null,"model":"qwen-plus","latencyMs":6221,"sessionId":null},"traceId":"5a6408bb956a42ad"}
```

## 8. 未决项与风险

| 编号 | 事项 | 影响 | 处置建议 |
| --- | --- | --- | --- |
| R-1 | **ai-service 模型调用链源码级阻塞**（`ChatPromptBuilder` 用通用 `ChatOptions` 传 `maxTokens`，与 `spring-ai-alibaba 1.0.0-M6.1` 的 `DashScopeChatOptions` 属性不兼容 → `NotWritablePropertyException`，检索已命中但未进入模型 HTTP 调用） | E2E-1 引用无法返回（返回 200 + fallback=NONE），T2.14 P 集引用命中率 0%；降级链路（E2E-3/4）不受影响 | 由 ai-service 归属 Agent 修复（ChatPromptBuilder 改用原生 `DashScopeChatOptions.builder().withMaxToken(...)`，或不传 maxTokens / 升级依赖版本需审批），修复后用 `scripts/eval-m2.ps1` 与 `scripts/e2e-m2-chat.ps1` 复跑；根因复现见 `docs/evidence/M2-eval-report.md` §11 |
| R-2 | E2E-1 期望 citation 非空依赖 R-1 修复 | 当前业务 AI 链路“可用但质量不达标” | 同 R-1 |
| R-3 | FAQ 库为空（T2.12 未启用） | N 集兜底为 `NONE`（允许），FAQ 关键词暂无法验证 | T2.12 启用 FAQ 后复跑评测 |
| R-4 | 8080 他人业务实例全程未触碰（本脚本仅 18080） | 无 | 保持 |
| R-5 | 业务构建使用当前工作区源码（含他人未提交改动） | 构建结果可能随工作区变化 | 证据含 git 快照；复跑前确认工作区状态 |

## 9. 进程清理证据

- 业务端口 18080：已释放；ai-service 端口 8081：已释放；8080 监听（未触碰）：True；保留进程：False
- 日志目录：C:\Users\byp\AppData\Local\Temp\m2-e2e（ai-service / business stdout+stderr、构建日志、本次执行日志）

## 10. 复现命令

```powershell
. .\scripts\mvn-env.ps1
.\scripts\e2e-m2-chat.ps1
```

> 断言：E2E-1 需 citations 非空 + fallback=false + citation.title 与 course-2 文档标题全等；E2E-2 需 fallback=true + citations=[]；
> E2E-3 需 200 + AI_BUSY + hotCourses 非空（非 5xx）；E2E-4 需 ai-service 停机时`GET /api/v1/courses` 仍 200。

---
_本报告由 `scripts/e2e-m2-chat.ps1` 自动生成；本次用例 5/5 PASS；原始响应 `C:\Users\byp\AppData\Local\Temp\m2-e2e\e2e-responses-20261203-225034.json`；执行日志 `C:\Users\byp\AppData\Local\Temp\m2-e2e\e2e-20261203-225034.log`。_
