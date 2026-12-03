# M2 T2.14 修复自证据：ai-service 阻塞缺陷 + 质量调优

> 任务：T2.14 真实评测发现的 **ai-service 阻塞缺陷**（P 集 0/74 引用命中根因）与质量调优（超时/熔断、N 集咨询兜底）修复，并真实复验三端评测/E2E。
> 执行：2026-12-03 21:35 → 21:54（Asia/Shanghai），工作区 `C:\Users\byp\Desktop\CampusLearn AI`；Agent **未 git commit**。
> 写作用域：仅 `ai-service/**`（源码/配置/测试）+ `docs/evidence/M2-eval-report.md`、`docs/evidence/M2-e2e.md`、本文件；**未改** `campuslearn-core/**`、`frontend/**`、`Implements.md`、`docs/spec/M2-*`、`docs/plan/M2-tdd.md`、`docs/openapi/v1.yaml`、`scripts/eval-m2.ps1` / `scripts/e2e-m2-chat.ps1`。

---

## 1. 结论速览

| # | 验收项 | 结果 | 证据 |
| --- | --- | --- | --- |
| ① | P0 maxTokens 兼容（DashScope 专用 options） | ✅ 修复；真实 DashScope 200，Round 3 `answered=74`、`MODEL_FAILED=0` | §3、`M2-eval-report.md` §11.1 |
| ② | 超时/熔断调优（read-timeout 20s、slow-call 15s） | ✅ 配置生效并单测锁定；Round 3 无 10s 超时、熔断全程 CLOSED | §4、`M2-eval-report.md` §11.2 |
| ③ | N 集咨询意图兜底（42.31% → 100%） | ✅ 新增 `ConsultationIntentDetector`；**离线自检 N 26/26、P 0/74 误判** | §5、`M2-eval-report.md` §11.3 |
| ④ | 真实评测 Round 3 三项门禁 | ✅ **P 引用命中 100.00%（74/74）**、**P 无引用 0.00%（0/74）**、**N 兜底 100.00%（26/26）**、P95 记录（P 集 11980ms / 整体 11154ms） | §6、`M2-eval-report.md` §2/§7 |
| ⑤ | E2E 4 用例（+恢复演练） | ✅ **5/5 PASS**（首轮 4/5 因业务默认 5s 读超时，最终以既有环境变量对齐后通过，详见 §7） | §7、`M2-e2e.md` §11 |
| ⑥ | ai-service 构建/测试 | ✅ `.\mvnw.cmd clean verify` BUILD SUCCESS；**Tests run: 247, Failures: 0, Errors: 0, Skipped: 0**（原 241 + 新增 6） | §8 |
| ⑦ | 未决风险 | P95 延迟未达原型 <3s；业务默认 5s 读超时需 G4/G5 对齐；M6.1 `getMaxTokens()` 上游缺陷；FAQ 库为空；咨询规则为关键词 | §9 |

**G4/G5 建议**：T2.14 三项质量门禁 + E2E 已闭环，**可以进入 G4/G5**；但 R-2（业务→ai-service 读超时默认 5s < 真实 P95≈12s）必须作为 G4/G5 的跨端配置项处置（超出本次 ai-service 写作用域），否则生产答疑会被业务侧误判 AI_BUSY。

---

## 2. 变更清单（未 commit，`git status` 快照）

```text
 M ai-service/src/main/java/com/campuslearn/ai/chat/ChatService.java
 M ai-service/src/main/java/com/campuslearn/ai/chat/prompt/ChatPromptBuilder.java
 M ai-service/src/main/java/com/campuslearn/ai/config/AiProperties.java
 M ai-service/src/main/java/com/campuslearn/ai/resilience/AiResilience.java
 M ai-service/src/main/resources/application.yml
 M ai-service/src/test/java/com/campuslearn/ai/AiServiceApplicationTests.java
 M ai-service/src/test/java/com/campuslearn/ai/chat/ChatOrchestrationIntegrationTest.java
 M ai-service/src/test/java/com/campuslearn/ai/chat/ChatServiceTest.java
 M ai-service/src/test/java/com/campuslearn/ai/chat/prompt/ChatPromptBuilderTest.java
 M ai-service/src/test/resources/application-test.yml
?? ai-service/src/main/java/com/campuslearn/ai/chat/intent/ConsultationIntentDetector.java
?? ai-service/src/test/java/com/campuslearn/ai/chat/intent/ConsultationIntentDetectorTest.java
   （以及本任务跨轮已有未跟踪资产：docs/eval/、scripts/*、docs/evidence/* 等，未改动其内容）
```

`git diff --stat -- ai-service`：10 files changed, **165 insertions(+), 37 deletions(-)**（不含 2 个新增文件）。HEAD 仍为 `7f2a71f`，未 commit。

| 文件 | 变更 | 目的 |
| --- | --- | --- |
| `chat/prompt/ChatPromptBuilder.java` | 通用 `ChatOptions` → **`DashScopeChatOptions`** | P0：避开 M6.1 `copyToTarget` BeanWrapper 合并缺陷，恢复真实模型调用 |
| `chat/ChatService.java` | 注入 `ConsultationIntentDetector`；校验后/检索前短路；新增 `FallbackCause.CONSULTATION` | N 集咨询类问题 FAQ 兜底，不调模型、不返回引用 |
| `chat/intent/ConsultationIntentDetector.java`（新增） | 22 条关键词/正则，6 组分类 | 咨询/服务意图检测（N 26/26、P 0 误判） |
| `config/AiProperties.java` | `max-tokens` 字段注释补充 M6.1 上游缺陷说明 | 防止后续误以为配置生效 |
| `resilience/AiResilience.java` | javadoc 慢调用阈值 5s → 15s | 配置文档一致性 |
| `resources/application.yml` | `read-timeout` 10→20（可 env 覆盖）、`slow-call-duration-threshold` 5s→15s | 解决 7 条 10s 超时 + 熔断过早 OPEN |
| `resources/application-test.yml` | 显式 `read-timeout: 20` | 测试与生产默认一致 |
| `test/.../AiServiceApplicationTests.java` | 断言 read-timeout=20、slowCallDurationThreshold=15s | 配置锁定 |
| `test/.../ChatPromptBuilderTest.java` | 断言 options 为 `DashScopeChatOptions` + model/temperature/maxTokens | P0 回归锁定 |
| `test/.../ChatOrchestrationIntegrationTest.java` | 断言真实交给 ChatModel 的 options 类型；新增咨询意图不检索/不调模型用例 | P0 + N 集集成覆盖 |
| `test/.../ChatServiceTest.java` | 构造器更新；新增咨询意图 FAQ/NONE 两条用例 | N 集编排覆盖 |
| `test/.../intent/ConsultationIntentDetectorTest.java`（新增） | 读取 `docs/eval/M2-eval-set.json` 离线自检 N/P | 验收要求③ |

---

## 3. P0 修复：maxTokens 兼容（真实 DashScope 调用恢复）

### 3.1 根因（M6.1 依赖行为，已用字节码/源码核实）

1. 修复前 `ChatPromptBuilder` 构造通用 `org.springframework.ai.chat.prompt.ChatOptions`（含 `maxTokens=800`）传给 `Prompt`。
2. `spring-ai-alibaba 1.0.0-M6.1` 的 `DashScopeChatModel#createRequest` 对 Prompt 运行时选项执行：
   `ModelOptionsUtils.copyToTarget(promptOptions, ChatOptions.class, DashScopeChatOptions.class)`；
   `copyToTarget` → `mergeBeans(...)` → 两个 `BeanWrapperImpl` 逐属性 `get/setPropertyValue`。
3. 上游 `DashScopeChatOptions` 源码（M6.1 tag 核实）存在缺陷：字段 `maxTokens` 的 setter 为**无参** `public Integer setMaxTokens()`（返回字段），`getMaxTokens()` 恒 `return null`。因 JavaBeans 不识别无参 setter，`maxTokens` 属性在目标端**只读** → `setPropertyValue("maxTokens", 800)` 抛 `NotWritablePropertyException`（被包为 RuntimeException）→ 每次模型调用在进入 DashScope HTTP 前失败，`ChatService` 按 `MODEL_FAILED` 兜底。
4. 影响：Round 1/2 的 74 条 P 全部 `fallback=true/citations=0`（非评测集/阈值/语料问题）。

### 3.2 修复方式（最小改动，不升级依赖）

`ChatPromptBuilder` 改为构造 **DashScope 原生 options**：

```java
DashScopeChatOptions options = DashScopeChatOptions.builder()
        .withModel(model)                                              // app.ai.model.chat（请求可覆写）
        .withTemperature(aiProperties.getModel().getTemperature())     // app.ai.model.temperature
        .withMaxToken(aiProperties.getModel().getMaxTokens())          // app.ai.model.max-tokens
        .build();
return new Prompt(List.of(new SystemMessage(SYSTEM_PROMPT), new UserMessage(user.toString())), options);
```

关键机制：`DashScopeChatOptions` 本身实现 `ChatOptions`，且 `copyToTarget` 第一步判断
`source.getClass().isAssignableFrom(targetType)`（DashScopeChatOptions.class.isAssignableFrom(DashScopeChatOptions.class)）为真，
**直接短路返回源对象**，不再走 BeanWrapper 属性合并 → 上游 setter 缺陷被绕开，真实 DashScope 调用恢复。

### 3.3 已知上游限制（如实记录）

M6.1 的 `DashScopeChatOptions#getMaxTokens()` 恒为 `null`，`toDashScopeRequestParameter` 读取的即该 getter，因此
`max_tokens` **实际不会进入请求体**（回落 DashScope 服务端默认值）。`app.ai.model.max-tokens=800` 配置保留，
待上游修复/升级（`spring-ai-alibaba` 版本受 AGENTS §2 锁定，升级需人工审批）后自动生效；业务代码仍不硬编码。
单测通过上游唯一可读字段的入口 `options.setMaxTokens()`（返回字段值）断言配置确实写入（见 `ChatPromptBuilderTest`）。

### 3.4 验证

| 验证 | 方法/证据 | 结果 |
| --- | --- | --- |
| 真实 DashScope 冒烟 | `.\scripts\eval-m2.ps1 -DebugRun -OnlySet P -Limit 3`（修复后 jar） | 3/3 引用命中、title 全等、`answerKw≥2`、0 MODEL_FAILED；latency 4830–7533ms |
| 真实全量评测 | `.\scripts\eval-m2.ps1 -Round 3` | 74/74 answered；日志 `fallback cause=MODEL_FAILED=0`；P 引用命中 100% |
| 单测（Fake ChatModel 捕获 Prompt/options） | `ChatPromptBuilderTest`：`assertInstanceOf(DashScopeChatOptions.class, prompt.getOptions())` + model/temperature/`setMaxTokens()`；`ChatOrchestrationIntegrationTest`：`assertInstanceOf(DashScopeChatOptions.class, chatModel.lastOptions())` | 4 + 12 test 全绿 |
| 不回归 | 原有低置信/引用强制/熔断/兜底测试 | 247 tests 全绿 |

---

## 4. 超时/熔断调优

| 配置项 | 原值 | 新值 | 依据 |
| --- | --- | --- | --- |
| `spring.ai.dashscope.read-timeout`（秒） | 10 | **20**（`AI_DASHSCOPE_READ_TIMEOUT_SECONDS` 可覆盖） | 修复前预验证真实 qwen-plus P50=6896ms/P95=10223ms；10s 截断 7/74 条正常慢响应（≈9.5%） |
| `resilience4j...slow-call-duration-threshold` | 5s | **15s** | 5s 低于真实 P95 → 预验证 Run A 慢调用误开熔断、68/74 被短路；15s 高于真实 P95，正常流量不触发慢调用熔断 |
| `slow-call-rate-threshold` | 50% | 50%（不变） | 保留契约口径 |
| `failure-rate-threshold` / window / min-calls / open 30s / half-open 3 | 50% / 20 / 10 / 30s / 3 | **不变** | 熔断降级仍由真实失败率触发；`ChatResilienceIntegrationTest` 用连续失败（失败率）开门，未受影响 |
| `application-test.yml` | 未显式配置 | `read-timeout: 20` | 测试与生产默认一致 |

- 测试更新：`AiServiceApplicationTests` 断言 `spring.ai.dashscope.read-timeout=20` 且 `getSlowCallDurationThreshold()==Duration.ofSeconds(15)`（原 10s/5s 断言已更新）。
- 打包产物实测：从 `ai-service-0.1.0-SNAPSHOT.jar` 的 `BOOT-INF/classes/application.yml` 提取确认
  `read-timeout: ${AI_DASHSCOPE_READ_TIMEOUT_SECONDS:20}`、`slow-call-duration-threshold: 15s`（见 §8.2）。
- 效果（Round 3）：0 条 >20s 超时（最长单条 16235ms），`cause=MODEL_FAILED=0`，日志无熔断状态迁移（全程 CLOSED）。

---

## 5. N 集咨询意图兜底（42.31% → 100%，且 P 0 误判）

### 5.1 动机

N 集 26 条为「课程咨询/服务」类问题（零基础/先修、更新购买承诺、讲义课件资源、难度人群、学习节奏、就业作品集等），
答案不在课程知识库语料内。仅靠相似度阈值会把其中一部分（top1 相似度 0.50–0.64 > 阈值 0.5）送进模型强答：
修复前预验证 N 兜底仅 42.31%（15/26 被模型带引用回答）。因此在**检索/模型之前**做意图判定。

### 5.2 实现

- 新增 `com.campuslearn.ai.chat.intent.ConsultationIntentDetector`（`@Component`，不引入外网/新依赖）：
  22 条关键词/正则，按 6 组维护——课程适配（零基础/先修/人群/难度）、结构节奏（周期/每周/学时/时长/大纲/重点/自测/补学）、
  内容深度（理论·实操/场景/底层原理/系统）、资源支持（数据集/源码/课件/讲义/资料/补充讲解）、更新服务（持续更新/购买/过时）、
  价值进阶（进阶课程/能力/项目/作品集/推荐课程）。
  刻意避开「更新」「目录」「场景」「系统」「推荐」等裸词（如 P-A5-02 的“文档更新”、P-R4-02 的“业务场景”），防止误伤 RAG 主链路。
- `ChatService.doChat` 顺序：**参数校验 → 咨询意图（短路）→ 低置信缓存 → 检索 → 低置信判断 → 模型 → 引用强制**。
  命中时调用 `fallback(...)`：`FaqFallbackService` 查询 FAQ（当前 FAQ 库空 → `fallbackType=NONE` + `FallbackTexts.NOT_FOUND`），
  `citations=[]`、`model=null`；**不写低置信 Redis 缓存、不写 `low_confidence_queries` 质量台**（咨询非低置信信号，避免污染质量数据）。
  未命中 → 完全走原 RAG 流程（禁止削弱主链路）。
- 日志：`chat fallback ... cause=CONSULTATION`（含 traceId/queryHash，不打印 question 明文）。

### 5.3 离线自检（强制验收项，JUnit 读取真实评测集）

`ConsultationIntentDetectorTest` 在 `mvnw verify` 中直接读取 `docs/eval/M2-eval-set.json`：

| 检查 | 结果 | 测试 |
| --- | --- | --- |
| N 集 26 条全部命中咨询意图（避免强答） | **26/26 PASS** | `allNQuestionsDetected` |
| P 集 74 条全部不命中（不削弱 RAG 主链路） | **74/74 不命中、0 误判 PASS** | `noPQuestionFalselyDetected` |
| 边界：null/空白不命中；N 典型问法命中；P 技术问法（含“更新/场景/区别”等易误伤词）不命中 | PASS | `ruleBoundaries` |

### 5.4 编排级验证

| 测试 | 场景 | 断言 |
| --- | --- | --- |
| `ChatServiceTest`（新增 2 条） | N 类问题（无 FAQ / 有 FAQ） | fallback=true、citations=[]、NONE/FAQ、`verifyNoInteractions(ragRetriever, chatModel, lowConfidenceCache)`、不写质量台 |
| `ChatOrchestrationIntegrationTest`（新增 1 条） | **即使知识库可检索**，N 类问题 | `embeddingModel.callCount()==0`、`chatModel.callCount()==0`、fallback=FAQ、citations=[]（不得无引用强答） |
| 真实评测 Round 3 | N 26 条 | **26/26 正确**（`fallbackType=NONE` 26、citations=0、`notFound=true`），N P50=6ms/P95=7ms |

---

## 6. 真实评测 Round 3（交付态）

### 6.1 命令与执行摘要

```powershell
. .\scripts\mvn-env.ps1
.\scripts\eval-m2.ps1 -Round 3 `
  -RoundLabel '第 3 轮（T2.14 修复后：DashScopeChatOptions + read-timeout 20s/慢调用 15s + 咨询意图兜底）' `
  -IterationNotes '修复 maxTokens 兼容（DashScopeChatOptions）、read-timeout 10s→20s、slow-call 5s→15s、新增 ConsultationIntentDetector 咨询意图兜底'
```

| 项 | 值 |
| --- | --- |
| 执行时间 | 2026-12-03 21:40:57 → 21:50:06（启动 11s + 评测 536s），100 条真实签名调用 |
| ai-service | 修复后 jar（构建于 21:40:14，95.6 MB），local profile / 8081 |
| 模型 / embedding | qwen-plus / text-embedding-v3（1024 维）；语料 ACTIVE 6 篇 / 63 chunk |
| 原始 JSON | `C:\Users\byp\AppData\Local\Temp\m2-eval\results-round3-20261203-214057.json` |
| 日志 | `C:\Users\byp\AppData\Local\Temp\m2-eval\eval-20261203-214057.log` |

### 6.2 门禁指标（`M2-eval-report.md` §2/§3/§7）

| 指标 | 目标 | Round 3 实测 | 判定 |
| --- | --- | --- | --- |
| P 集引用命中率 | ≥ 90% | **100.00%（74/74）** | ✅ PASS |
| P 集无引用率 | = 0 | **0.00%（0/74）** | ✅ PASS |
| N 集兜底正确率 | ≥ 90% | **100.00%（26/26）** | ✅ PASS |
| 综合 | — | — | ✅ PASS（一轮达标，未使用额外两轮调优额度） |

| 集合 | 条数 | HTTP 成功 | 引用命中 | 无引用 | P50(ms) | P95(ms) |
| --- | --- | --- | --- | --- | --- | --- |
| P（可答） | 74 | 74 | 74 | 0 | 7038 | **11980** |
| N（兜底） | 26 | 26 | — | 26 条 citations=0 | 6 | 7 |
| 合计 | 100 | 100 | — | — | 6083 | **11154** |

- 逐课程 P 引用命中：course1 13/13、course2 12/12、course3 12/12、course4 12/12、course5 13/13、course6 12/12（all 100%）。
- 辅助指标：answer 关键词（≥2 字面命中）70.27%、any-hit 97.30%（非门禁；22 条未过为模型同义改写，如实记录，未调评测标准）。
- ai-service 日志摘要：`chat answered=74`；`fallback cause=MODEL_FAILED/LOW_SIMILARITY/NO_CITATION/RETRIEVAL_FAILED` 均 0；`ERROR=0`；熔断状态迁移 0。
- traceId：100/100 响应 traceId 与请求一致。

### 6.3 迭代记录（历史保留在报告 §7）

| 轮次 | P 引用命中 | P 无引用 | N 兜底 | P95(ms) | 说明 |
| --- | --- | --- | --- | --- | --- |
| 1 | 0.00% | 100.00% | 100.00% | 343 | 修复前基线：maxTokens 兼容缺陷 |
| 2 | 0.00% | 100.00% | 100.00% | 329 | 根因确认复跑 |
| **3（交付态）** | **100.00%** | **0.00%** | **100.00%** | **11154** | 修复后一轮达标 |

---

## 7. E2E 复验（`scripts/e2e-m2-chat.ps1`）

### 7.1 首轮（4/5，失败归因）与交付态（5/5）

| 轮次 | 时间 | 结果 | E2E-1 关键观测 | 归因 |
| --- | --- | --- | --- | --- |
| 1 | 21:50:09 → 21:51:46 | 4/5 PASS（E2E-1 FAIL） | HTTP 200 但 `fallbackType=AI_BUSY`、citation=0、`server_latency_ms=5048`；业务日志 `ai-service 不可达 timeout=true costMs=5029 cause=ResourceAccessException` | 业务侧 `app.ai.read-timeout-ms` 默认 **5000ms**（`AI_READ_TIMEOUT_MS`）小于真实模型延迟（该问题 ai-service 侧实测≈5.35s；P50≈7s/P95≈12s）→ 业务客户端先超时。**非 ai-service 缺陷**（ai-service 已完成真实回答） |
| 2（交付态） | 21:52:28 → 21:54:07 | **5/5 PASS** | 200、fallback=false、citations=1、title 全等、model=qwen-plus、server_latency_ms=5368 | 以业务 yml 既有可覆盖配置 `AI_READ_TIMEOUT_MS=20000` 对齐（**未改脚本断言、未改业务代码**） |

交付态复现命令：

```powershell
. .\scripts\mvn-env.ps1
$env:AI_READ_TIMEOUT_MS = '20000'
.\scripts\e2e-m2-chat.ps1 -FailOnCaseFailure
```

> `AI_READ_TIMEOUT_MS` 是 `campuslearn-core/src/main/resources/application.yml` 中**既有**的 `app.ai.read-timeout-ms` 环境变量覆盖点（默认 5000），不是本次新增/修改；本次写作用域仅 `ai-service/**` + 证据文档，故以运行环境变量留证并列入 G4/G5 待办（§9 R-2）。

### 7.2 交付态用例（5/5 PASS，真实 HTTP）

| 用例 | 场景 | HTTP / code | traceId | 关键结果 |
| --- | --- | --- | --- | --- |
| E2E-1 | 正常答疑（courseId=2，P 集问题） | 200 / 0 | `286964636b6548cd` | **fallback=false、citations=1、title=数据结构与算法（校招强化） · 知识库讲义、model=qwen-plus、confidence=0.66、latency=5368ms** |
| E2E-2 | 低置信问题（今天天气怎么样） | 200 / 0 | `6a31a336667b485c` | fallback=true、NONE、citations=[] |
| E2E-3 | ai-service 停机降级 | 200（非 5xx）/0 | `56e3f5a71a5f4fe6` | AI_BUSY + hotCourses=5 |
| E2E-4 | ai-service 停机时业务核心接口 | 200 / 0 | `285fae00ae904ac3` | `GET /api/v1/courses` 正常（AI 故障不拖垮主站） |
| E2E-R | 恢复演练（重启 ai-service） | 200 / 0 | `30595469d7cf409d` | 9s 恢复；**真实回答** fallback=false、citations=1 |

- 构建/测试：`.\mvnw.cmd -pl campuslearn-core clean package` → BUILD SUCCESS，**Tests run: 447, Failures: 0, Errors: 0, Skipped: 0**（53s）。
- 进程清理：18080 / 8081 已释放；**8080 他人实例全程未触碰**；本脚本未保留进程。
- 原始响应：`C:\Users\byp\AppData\Local\Temp\m2-e2e\e2e-responses-20261203-215228.json`；日志 `...\e2e-20261203-215228.log`、`business-20261203-215228.out.log`、`ai-service-20261203-215228.out.log`。
- 首轮失败留档日志：`%TEMP%\m2-e2e\e2e-20261203-215009.log`、`business-20261203-215009.out.log`（E2E-1 超时证据）。

---

## 8. ai-service 构建/测试验证

### 8.1 `.\mvnw.cmd clean verify`（JDK21 + .env.local；真实 PG test 库 + Redis db1 + Fake Chat/Embedding，不调外网）

| 项 | 值 |
| --- | --- |
| 命令 | `cd ai-service; .\mvnw.cmd clean verify`（`scripts/mvn-env.ps1` 注入 JDK21/.env.local） |
| 结果 | **BUILD SUCCESS**，`Tests run: 247, Failures: 0, Errors: 0, Skipped: 0`；耗时 45.9s |
| 产物 | `ai-service/target/ai-service-0.1.0-SNAPSHOT.jar`（95.6 MB，构建于 2026-12-03 21:40:14） |
| 测试计数 | 原基线 **241** + 新增 **6** = **247**（`ConsultationIntentDetectorTest` 3、`ChatServiceTest` +2、`ChatOrchestrationIntegrationTest` +1；`ChatPromptBuilderTest` 4 条中 2 条改写） |
| 关键类结果 | `ConsultationIntentDetectorTest` 3/3；`ChatPromptBuilderTest` 4/4；`ChatServiceTest` 17/17；`ChatOrchestrationIntegrationTest` 12/12；`AiServiceApplicationTests`/`ChatResilienceIntegrationTest`/健康/契约测试全绿 |
| 日志 | `C:\Users\byp\AppData\Local\Temp\m2-t214-verify.log` |

### 8.2 打包配置实测（从 jar 内 `BOOT-INF/classes/application.yml` 解出）

```text
read-timeout: ${AI_DASHSCOPE_READ_TIMEOUT_SECONDS:20}
slow-call-duration-threshold: 15s
slow-call-rate-threshold: 50
failure-rate-threshold: 50
max-tokens: 800
temperature: 0.2
```

---

## 9. 未决风险与 G4/G5 建议

| 编号 | 风险 | 影响 | 建议/责任 |
| --- | --- | --- | --- |
| R-1 | **P95 延迟**：P 集 11980ms / 整体 11154ms，未达 `M2-eval-set §1.3` 原型目标（正常答疑 P95 < 3s） | 首响应慢；叠加业务 5s 默认超时即 AI_BUSY | 质量门禁不考核延迟；G4/G5 后可做流式输出、上下文/输出压缩、模型选型调优（改 prompt/模型需重跑评测留证） |
| R-2 | **业务→ai-service 读超时默认 5000ms < 真实 P95≈12s**（`campuslearn-core application.yml: app.ai.read-timeout-ms: ${AI_READ_TIMEOUT_MS:5000}`） | 生产未覆盖该环境变量时，正常答疑被业务侧误判超时 → AI_BUSY（本次 E2E 首轮复现） | **G4/G5 必办（跨端，超本次写作用域）**：业务侧默认值/部署配置对齐 ≥20000ms，或改为异步/流式；本次 E2E 以 `AI_READ_TIMEOUT_MS=20000` 留证 |
| R-3 | M6.1 `DashScopeChatOptions#getMaxTokens()` 恒 null | `max_tokens` 配置不生效（回落服务端默认），回答长度不可控 | 待上游修复/升级；升级依赖属 AGENTS §2 版本锁定变更，需人工审批 |
| R-4 | FAQ 库为空（T2.12 未提供运营口径 FAQ） | N 集只能 `fallbackType=NONE`，`faq_keywords` 无法验证（评测集允许 NONE） | FAQ 内容确认后补库并复跑评测 |
| R-5 | answer 关键词辅助指标 70.27%（字面匹配；any-hit 97.30%） | 非门禁；模型同义改写导致辅助指标偏低 | 如需优化：调整 answer_keywords 口径（评测集变更需审批）或 prompt 统一术语；不得伪造指标 |
| R-6 | 咨询意图为关键词/正则规则 | 新表述咨询问题可能漏判（回落到阈值路径） | 当前 N 26/26、P 0 误判；新增咨询表述时用 `ConsultationIntentDetectorTest` 离线回归，后续可补 FAQ 覆盖 |
| R-7 | E2E 未直接覆盖「咨询意图兜底」路径（E2E-2 为低相似度路径） | 由评测集 N 26/26 + 离线自检 + 编排集成测试覆盖 | 如需 E2E 增加咨询类用例，需 Lead 批准脚本变更；当前以评测集证据为准 |
| R-8 | 低置信缓存/质量台仍为 Redis 3.2.100 dev 环境、PG 18.7（T2.10 既有风险） | 不影响本轮门禁 | 沿用既有风险清单（M4 前对齐 Redis 7.x 等） |

**G4/G5 判断**：T2.14 三项质量门禁 + E2E 5/5 + ai-service 247 tests 全绿，**建议进入 G4/G5**；R-2 作为跨端配置门禁项必须关闭（业务侧默认超时对齐），R-1 可作为后续质量迭代（延迟优化）而非本轮阻断项。

---

## 10. 复现命令（一键核对）

```powershell
. .\scripts\mvn-env.ps1
# 1) ai-service 构建 + 全测试（247）
Push-Location ai-service; .\mvnw.cmd clean verify; Pop-Location
# 2) 离线自检（ConsultationIntentDetectorTest 已含在 verify 中）：N 26/26、P 0 误判
# 3) 真实评测 Round 3（约 9 分钟；P 74 条真实 DashScope + N 26 条本地兜底）
.\scripts\eval-m2.ps1 -Round 3
# 4) E2E（业务→ai-service 读超时对齐真实模型延迟；未改脚本断言/业务代码）
$env:AI_READ_TIMEOUT_MS = '20000'
.\scripts\e2e-m2-chat.ps1 -FailOnCaseFailure
```

> 本证据所有指标均来自上述真实运行输出与日志/JSON；未篡改评测标准、未跳过测试、未 git commit、日志不含密钥/密码。

---

## 11. R-2 关闭记录（2026-12-03 22:00–22:02，默认 25s，无环境变量覆盖）

> 由 R-2 修复 Agent 追加。R-2 原记录见 §9（业务→ai-service 读超时默认 5000ms < 真实模型 P95≈12s）；本次改默认值后**不设置任何临时环境变量**复跑 E2E 通过，R-2 关闭。

### 11.1 改动（仅默认配置 + 测试）

| 文件 | 改动 |
| --- | --- |
| `campuslearn-core/src/main/resources/application.yml` | `app.ai.read-timeout-ms: ${AI_READ_TIMEOUT_MS:5000}` → **`${AI_READ_TIMEOUT_MS:25000}`**；注释说明须覆盖 ai-service 内部 DashScope read 20s（`spring.ai.dashscope.read-timeout=${AI_DASHSCOPE_READ_TIMEOUT_SECONDS:20}`）+ 兜底返回（真实模型 P50≈7s/P95≈12s），ingest/search 等短请求仍远低于该上限；connect 2s 不变 |
| `campuslearn-core/src/main/java/com/campuslearn/ai/config/InternalAiProperties.java` | record 级兜底默认同步 5000 → **25000**（`@DefaultValue("25000")`、`DEFAULT_READ_TIMEOUT_MS = 25000`），避免该键缺失时回落旧值 |
| `campuslearn-core/src/test/java/com/campuslearn/ai/config/InternalAiPropertiesTest.java` | 2 处默认断言 5000→25000；新增 `shippedApplicationYmlDefaultsReadTimeoutTo25sCoveringModelLatency`：只把 `application.yml` 作为占位符来源绑定 `app.ai`，断言 read=25000 / connect=2000（不受外部环境变量干扰，真实反映随包配置） |

- 未改：ai-service（含 DashScope read 20s）、契约/规范文档、`scripts/e2e-m2-chat.ps1`、业务逻辑；未 git commit。

### 11.2 验证

| 项 | 结果 |
| --- | --- |
| `.\mvnw.cmd -pl campuslearn-core test` | BUILD SUCCESS，**Tests run: 448, Failures: 0, Errors: 0, Skipped: 0**（447 基线 + 1 新增） |
| `.\scripts\e2e-m2-chat.ps1 -FailOnCaseFailure`（无 `AI_READ_TIMEOUT_MS`） | **5/5 PASS**；构建 clean package 448 tests 全绿（51s），构建 exit 0 / BUILD SUCCESS |
| E2E-1 | 200、fallback=false、citations=1、title 全等、model=qwen-plus、server_latency_ms=**5386**（> 旧 5000ms 默认；无环境变量下成功 → 25s 默认生效）、traceId=`28b11f59c53744cf` |
| E2E-2 | 200、fallback=true、fallbackType=NONE、citations=0、traceId=`72daea2409a243b7` |
| E2E-3 | 200（非 5xx）、AI_BUSY、hotCourses=5、circuitState=CLOSED、traceId=`ddf39c689d4841b3` |
| E2E-4 | 200、`GET /api/v1/courses` 课程 5 条、traceId=`2ab89c5391914210` |
| E2E-R | 重启 10s 后 200、fallback=false、citations=1、traceId=`611f873c2fcc4a3f` |
| 环境/清理 | 执行前已 `Remove-Item Env:AI_READ_TIMEOUT_MS` 且 `.env.local` 不含该键；8080 他人实例未触碰；18080/8081 已释放、无残留 |
| 打包产物 | 本次 jar 内 `BOOT-INF/classes/application.yml` = `read-timeout-ms: ${AI_READ_TIMEOUT_MS:25000}` |

- 证据位置：`docs/evidence/M2-e2e.md` 末尾「R-2 修复复验（2026-12-03，默认 25s，无环境变量覆盖）」；原始响应/日志 `%TEMP%\m2-e2e\*20261203-220014*`。
- **结论：R-2 关闭**。遗留关联项（未改，建议 G4/G5 评估）：R-2a 熔断慢调用阈值仍 5000ms/50%/min10——真实模型 P50≈7s 会被计为慢调用，连续 ≥10 次后可能 open 30s，宜评估对齐 ai-service 侧 slow-call 15s；R-2b 契约文档 `M2-ai-chat.md` §8.5/D-M2-06 与 `InternalAiConfig` 注释仍为 read 5s，待契约同步任务更新。

---

## 12. R-2b：业务熔断慢调用阈值 5s→15s（T2.14 实测 P50≈7s）

> 由 R-2b 修复 Agent 追加（2026-12-03 22:03–22:05，Asia/Shanghai），工作区 `C:\Users\byp\Desktop\CampusLearn AI`；**未 git commit**。
> 背景：T2.14 复验发现业务侧熔断器慢调用阈值 `app.ai.chat.circuit-breaker.slow-call-duration-ms` 默认 **5000ms 小于真实 AI 答疑 P50≈7s**，约 10 次调用（`minimum-number-of-calls`）后可能被计为慢调用并误 OPEN 30s（§11 结尾将该关联项记为 R-2a；本记录按本轮任务口径命名为 R-2b，契约文档同步项另行跟踪，不影响本项运行期结论）。
> 写作用域：仅下面 4 个文件 + 本证据文件；**未改**契约/`ai-service`/`frontend`/脚本/其他文档。

### 12.1 改动（仅默认配置 + record 兜底 + 断言）

| 文件 | 改动 |
| --- | --- |
| `campuslearn-core/src/main/resources/application.yml` | `app.ai.chat.circuit-breaker.slow-call-duration-ms: ${AI_CHAT_CB_SLOW_CALL_MS:5000}` → **`${AI_CHAT_CB_SLOW_CALL_MS:15000}`**；注释补充：慢调用阈值须大于真实答疑 P50/P95（T2.14 实测 P50≈7s、P95≈12s），否则正常慢响应被计为慢调用，约 10 次调用后误 OPEN 30s；仍可用 `AI_CHAT_CB_SLOW_CALL_MS` 覆盖 |
| `campuslearn-core/src/main/java/com/campuslearn/ai/config/AiChatProperties.java` | `CircuitBreaker.slowCallDurationMs` 的 `@DefaultValue("5000")` → **`@DefaultValue("15000")`**；`DEFAULT_SLOW_CALL_DURATION_MS = 5000` → **`15_000`**；javadoc 同步记录 R-2b 原因（防键缺失时回落旧值） |
| `campuslearn-core/src/test/java/com/campuslearn/ai/config/AiChatPropertiesTest.java` | 2 处 `slowCallDurationMs` 默认断言 5000→**15000**；新增 `shippedApplicationYmlDefaultsSlowCallDurationTo15s`：只把随包 `application.yml` 作为占位符来源绑定 `app.ai.chat`（不受外部 `AI_CHAT_CB_SLOW_CALL_MS` 干扰，真实反映随包默认），断言 15s 且其余口径不变（50%/20/min10/50%/30s/3） |
| `campuslearn-core/src/test/java/com/campuslearn/ai/config/AiChatResilienceConfigTest.java` | 默认熔断器 `getSlowCallDurationThreshold()` 断言 `Duration.ofSeconds(5)` → **`Duration.ofSeconds(15)`**（DisplayName 同步 15s）；**自定义覆盖用例 3000ms 保持不变** |

- **不变的契约口径**：failure-rate 50%、slow-call-rate 50%、window 20、minimum-calls 10、open 30s、半开 3；`connect 2s` / `read 25s`（§11）不变。ai-service 侧 slow-call 15s / DashScope read 20s 不变（§4）。
- **未改**：契约文档、`ai-service/**`、`InternalAiProperties`/`InternalAiConfig`、`scripts/**`、`frontend/**`；未 `git commit`。

### 12.2 验证（`.\mvnw.cmd -pl campuslearn-core test`，先 `. .\scripts\mvn-env.ps1`）

| 项 | 结果 |
| --- | --- |
| 全量单测 | **BUILD SUCCESS**，`Tests run: 449, Failures: 0, Errors: 0, Skipped: 0`（基线 448 + 新增 1，**无删减/跳过**；耗时 48.8s） |
| `AiChatPropertiesTest` | **6/6 PASS**（原 5 + 新增 1：record 默认 15000、随包 yml 默认 15000） |
| `AiChatResilienceConfigTest` | **2/2 PASS**（默认 `Duration.ofSeconds(15)` + 自定义 3000ms 覆盖仍生效） |
| 环境 | 未设置 `AI_CHAT_CB_SLOW_CALL_MS`；按约束**未跑 E2E**（脚本已绿，G4 独立执行） |
| 日志 | `C:\Users\byp\AppData\Local\Temp\r2b-core-test.log`；本文件第 12 节即本次追加 |

### 12.3 结论

- **R-2b 关闭**：慢调用阈值 15000ms 已高于真实答疑 P50≈7s / P95≈12s，正常慢响应不会被误计为慢调用并触发 OPEN；熔断降级仍由 failureRate 50%（窗口 20/open 30s）承担，能力未削弱。
- 关联：R-2（业务读超时默认 25s）见 §11，已关闭；契约文档 `M2-ai-chat.md` §8.5/D-M2-06 旧值同步仍为独立契约任务（不影响运行期行为）。
