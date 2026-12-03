# self-M2-T2.3 编码自证 — 内部签名业务单体侧客户端（InternalSigner + InternalAiClient）

> 任务：M2 **T2.3 内部签名（业务单体侧客户端）**。ai-service 侧验签过滤器已由 T2.1 完成（`docs/evidence/self-M2-T2.1-T2.2.md` §4），本任务只做业务单体侧。
> 依据：`Implements.md` v1.4 §2（签名串/请求头/校验）、§11（内部接口）、§11.3（health）、§14（错误码）、§1.2/§1.3/§1.8；`docs/spec/M2-ai-chat.md` v0.2 §7.2/§8.5/§9；`docs/plan/M2-tdd.md` T2.3；`AGENTS.md` §3/§5。
> 执行：编码 Agent（2026-12-02，Windows PowerShell 7，DSH danger-full-access）；**未 git commit**。
> 环境：`. .\scripts\mvn-env.ps1`（JDK 21.0.12.1 + `.env.local`）；**未启动 ai-service**（遵守任务约束）；测试不依赖 ai-service/外网。

---

## 1. 交付文件清单（写作用域内）

`git status --porcelain=v1 -uall -- campuslearn-core`（25 项 = 24 新增 + 1 修改；另有 `docs/evidence/self-M2-T2.3.md` 为本文件）：

```
 M campuslearn-core/src/main/resources/application.yml
?? campuslearn-core/src/main/java/com/campuslearn/ai/package-info.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/client/InternalSigner.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/client/InternalAiClient.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/client/InternalAiClientImpl.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/client/ApiEnvelope.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/config/InternalAiProperties.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/config/InternalAiConfig.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/AiHealth.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/RagIngestCommand.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/RagIngestResult.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/RagIngestTask.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/RagSearchCommand.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/RagSearchResult.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/RagDocumentDeleteResult.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/CourseStatusCommand.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/CourseStatusResult.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/FaqListResult.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/exception/AiServiceException.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/exception/AiServiceUnavailableException.java
?? campuslearn-core/src/test/java/com/campuslearn/ai/client/AiSignatureVerifier.java
?? campuslearn-core/src/test/java/com/campuslearn/ai/client/InternalSignerTest.java
?? campuslearn-core/src/test/java/com/campuslearn/ai/client/InternalAiClientTest.java
?? campuslearn-core/src/test/java/com/campuslearn/ai/config/InternalAiPropertiesTest.java
?? campuslearn-core/src/test/java/com/campuslearn/ai/config/InternalAiConfigTest.java
```

- **未触碰**：`ai-service/**`（执行期间该目录出现 T2.4 并行任务的改动，非本任务）、`Implements.md`、`docs/spec/M2-*`、`docs/openapi/v1.yaml`、根/模块 `pom.xml`、`order/**`、`learning/**`、`application-local.yml`（默认值已满足本地，无需无意义覆盖）。
- package 结构：`com.campuslearn.ai.{client,config,dto,exception}`，符合 TDD 计划 §1 写作用域与既有「模块化单体 + 独立 ai-service」边界（RED-01 未引入 Feign/Nacos/Gateway）。

---

## 2. 内部签名实现（`Implements.md` §2.1 逐字实现）

`InternalSigner`（纯工具类，无 Spring 依赖；可多线程复用）：

```
signString = METHOD + "\n"
           + PATH + "\n"
           + sortedQueryString + "\n"
           + sha256Hex(rawBody) + "\n"
           + timestamp + "\n"
           + nonce
signature  = HMAC-SHA256(signString, secret) → 小写 hex
```

实现口径（与 ai-service `InternalSignStrings`/`InternalSignatureFilter` 对齐）：

| 项 | 实现 |
| --- | --- |
| PATH | 不含域名/query，如 `/internal/v1/rag/ingest`；GET/DELETE 无 body 时 body 为空字节 |
| requestBody | **最终发到线上的原始 UTF-8 字节**（客户端先 `ObjectMapper` 序列化请求体 → 再对同一份字节算 sha256/HMAC → 再原样发送，杜绝"签名后重新编码"偏差） |
| GET 空 body | 空串 sha256 = `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855` |
| sortedQueryString | 服务端口径：请求**原始未解码** query 按 key 字典序、同 key 再按 value 字典序（与 ai-service 逐字一致，供互验） |
| 客户端 query 规范化 | `canonicalQueryString(Map)`：key/value 先编码再按编码后 (key,value) 排序拼接；服务端对线上原始串重排后结果一致 |
| value 编码（契约未细化，测试固化） | `URLEncoder.encode(UTF-8)` 并把表单 `+` 归一为 `%20`：空格→`%20`、`+`→`%2B`、`&`→`%26`、`=`→`%3D`、中文→UTF-8 percent。**禁止静默修改**（否则签名对端不兼容） |
| 时间戳 | `System.currentTimeMillis()` 十进制字符串（header 与服务端 ±5min 窗口） |
| nonce | `UUID.randomUUID()`，每请求唯一（契约 §1.8 `UUID，5 分钟内不可重复`） |
| 双密钥轮换 | `secret`（`INTERNAL_SIGN_SECRET`）优先；仅当 `secret` 为空时用 `secretNext`（`INTERNAL_SIGN_SECRET_NEXT`）兜底并 WARN；签名始终只用当前 secret |
| 返回 | `SignedHeaders(sign, timestamp, nonce, caller)` + `toHeaderMap()`：`X-Internal-Sign/Timestamp/Nonce/Caller`（caller 默认 `business-monolith`） |
| 密钥缺失 | 不阻断应用启动；真正发起调用时抛 `AiServiceUnavailableException`（T2.9 降级），不发出无签名请求 |

### 2.1 签名串示例（不含 secret，含中文 body 的 UTF-8 sha256）

黄金向量与 ai-service `InternalSignStringsTest` **同一条**（外部工具预计算，此处用于跨服务契约互验）：

```
POST
/internal/v1/chat
a=1&b=2
d18e61073bda0d06fcb194a8716fd6d5cd2cd044966092e9c35bebff0f67955e
1700000000000
11111111-1111-1111-1111-111111111111
→ HMAC-SHA256(signString, secret=golden-secret) = 8f744cc58aaef4dbb2e72925eeda549b72c6e186dc93c7e4f616e22130a3ed7d
```

真实请求形态（跨服务互验脚本回显，`courseId=20001&onShelfOnly=true` 为服务端排序后的线上 query）：

```
POST
/internal/v1/rag/search
courseId=20001&onShelfOnly=true
08fb0ffac2aff3cf45382d6f2a899054fc8dd64fd88153bd3b23fe78c2f74682
1700000000000
22222222-2222-2222-2222-222222222222
→ 业务侧 InternalSigner = ea84738681e247132ea548aa3b5f6f481103cdaec84dc46dfb99f290c6f3b7d3
→ ai-service InternalSignStrings 重建 HMAC = ea84738681e247132ea548aa3b5f6f481103cdaec84dc46dfb99f290c6f3b7d3 → MATCH
```

---

## 3. 客户端实现（`InternalAiClient` + `InternalAiClientImpl`）

| 方法 | 内部接口（`Implements.md`） | 使用任务 |
| --- | --- | --- |
| `health()` | `GET /internal/v1/health`（§11.3，status/components） | T2.8/T2.9 熔断探测 |
| `ragIngest(RagIngestCommand)` | `POST /internal/v1/rag/ingest`（§11.4，DocumentId/fileId/courseId/title/sourceUrl/contentHash/fileType/chunkStrategy → taskId/status） | T2.11 |
| `ragIngestStatus(taskId)` | `GET /internal/v1/rag/ingest/{taskId}`（§11.5） | T2.11 |
| `ragSearch(RagSearchCommand)` | `POST /internal/v1/rag/search`（§11.6，courseId/query/topK/efSearch/onShelfOnly → chunks） | T2.5 |
| `deleteRagDocument(documentId)` | `DELETE /internal/v1/rag/documents/{documentId}`（§11.7.1，无 body） | T2.11 |
| `ragCourseStatus(courseId,onShelf)` | `POST /internal/v1/rag/course-status`（§11.7.2） | T2.11 |
| `listFaq(courseId)` | `GET /internal/v1/faq`（§11.8.1，courseId 可空=全局兜底模式） | T2.7 |

实现要点：

1. **每次请求自动签名**：序列化 body → 签名 → 发送同一字节；四个 `X-Internal-*` 头由 `InternalSigner` 统一生成（显式构建，避免拦截器二次编码）。
2. **RestClient + JDK HttpClient**：`JdkClientHttpRequestFactory`（Spring 6.1）承载 read 超时，`HttpClient.newBuilder().connectTimeout()` 承载 connect 超时；均来自 `app.ai.*`（默认 2s/5s），**禁止无限等待**；`followRedirects(NEVER)`。
3. **traceId**：从 `TraceContext`（MDC）读取 → POST body 顶层 `traceId` 字段 + `X-Trace-Id` 头；缺失时生成并**回写 MDC**（AC-M2-09 串联业务日志/响应/ai-service 日志）。
4. **请求体 DTO**：record + Jackson（`@JsonInclude(NON_NULL)`，可选字段不发送）；响应 DTO `@JsonIgnoreProperties(ignoreUnknown=true)` 兼容契约"只加不删"（如 §11.3 health 组件新字段）。
5. **错误映射**（内部 code/HTTP status 只进日志，**不向前端暴露**）：

| 场景 | 抛出 | 对外映射（`toPublicErrorCode()`/`getPublicMessage()`） |
| --- | --- | --- |
| 非 2xx 且响应为统一包裹（code/message/traceId） | `AiServiceException(internalCode, httpStatus, traceId, internalMessage)` | 7003 依赖超时 / 其余统一 7002 AI 不可用 |
| 非 2xx 且响应非 JSON（如网关 HTML） | `AiServiceException(7001, 真实 httpStatus)` | 7002 |
| 2xx 但 code!=0 / 非 JSON / 空响应（防御分支） | `AiServiceException(7001 或响应 code, 200)` | 7002 |
| 连接失败 / DNS / IO / 读超时 | `AiServiceUnavailableException`（继承 `AiServiceException`，单一 catch 可捕获；`isTimeout()` 区分） | 超时→7003，其余→7002 |
| 本地未配置签名密钥 | `AiServiceUnavailableException.signingNotConfigured()` | 7002（T2.9 降级，不抛 5xx） |
| 2010/2011/2012（签名/nonce/caller 失败） | `AiServiceException`，`signingFailure()=true`（需运维告警，按契约禁止重试） | 7002 |

6. **不重试**：契约 §11 通用约定仅允许幂等 GET 与可重试 5xx/7003 重试，且 1001/2010/2011/2012 禁止重试；重试策略交 T2.9/T2.11 按调用语义实现。
7. **事务边界**：`InternalAiClientImpl`/接口**均无 `@Transactional`**（反射测试固化），类注释明确"远程调用必须在事务提交后执行"（AGENTS §5.1；写操作由调用方经 `AfterCommitRunner`）；不在 `synchronized` 内做阻塞调用（RED-07）。
8. **日志安全**：只记录 method/path/traceId/耗时/HTTP status/内部 code；**不打印 secret、完整签名、请求/响应 body**（用户 query 不落明文日志）；测试用 Logback `ListAppender` 断言日志不含 secret/签名/query（见 §7 `logsNeverLeakSecretSignatureOrBody`）。

---

## 4. 配置（`application.yml` 仅追加 `app.ai.*`；RED-06 无硬编码密钥）

```diff
+  # M2 T2.3：业务单体 → ai-service 内部接口配置（Implements.md §2/§11、M2 Spec §8.5/§9）
+  ai:
+    base-url: ${AI_SERVICE_BASE_URL:http://127.0.0.1:8081}
+    connect-timeout-ms: ${AI_CONNECT_TIMEOUT_MS:2000}      # 契约 §8.5 connect 2s
+    read-timeout-ms: ${AI_READ_TIMEOUT_MS:5000}            # 契约 §8.5 read 5s
+    caller: ${AI_INTERNAL_CALLER:business-monolith}
+    internal-sign:
+      # RED-06：密钥只来自环境变量，禁止硬编码/入库/入日志；支持 secret/secret-next 双密钥轮换
+      secret: ${INTERNAL_SIGN_SECRET:}
+      secret-next: ${INTERNAL_SIGN_SECRET_NEXT:}
```

`InternalAiProperties`（`@ConfigurationProperties("app.ai")`，record + `@DefaultValue`）默认值：`baseUrl=http://127.0.0.1:8081`、`connectTimeoutMs=2000`、`readTimeoutMs=5000`、`caller=business-monolith`；非法 timeout（≤0）回落默认、baseUrl 去尾斜杠、`secret` 空则 `secretNext` 兜底。`InternalAiConfig` 用 `@EnableConfigurationProperties` + `@Bean` 装配（与 `StorageConfig/OssProperties` 现有风格一致）；密钥缺失只 WARN 不阻断启动。

**RED-06 验证**：`.env.local` 中真实 `INTERNAL_SIGN_SECRET` 在 `campuslearn-core/src`、`docs` 全量检索命中数 = **0**；yml 仅 `${INTERNAL_SIGN_SECRET:}` 占位；测试内 `unit-test-secret` 为明显假值、仅存在于 test 源码。

---

## 5. TDD：先红后绿

**① Red（先写测试，生产类尚未实现 → 测试编译失败，2026-12-02 23:38）**

```
> .\mvnw.cmd -B -pl campuslearn-core test "-Dtest=InternalSignerTest,InternalAiClientTest,InternalAiPropertiesTest,InternalAiConfigTest"
[ERROR] .../InternalAiClientTest.java:[3,33] 找不到符号  符号: 类 InternalAiProperties
[ERROR] .../InternalSignerTest.java:[47,19] 找不到符号  符号: 类 InternalSigner
[ERROR] .../InternalAiConfigTest.java:[3,33] 找不到符号  符号: 类 InternalAiClient
...（Dto/Exception 同样找不到符号）
[INFO] BUILD FAILURE   （testCompile 失败，exit code: 1）
```

**② Green（实现后同一命令，2026-12-02 23:41）**

```
> .\mvnw.cmd -B -pl campuslearn-core test "-Dtest=InternalSignerTest,InternalAiClientTest"
[INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.client.InternalAiClientTest
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.client.InternalSignerTest
[INFO] Tests run: 35, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS   Total time: 7.540 s
```

**③ 任务测试类合计 41 个（0 fail / 0 error / 0 skip）**：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `InternalSignerTest` | 13 | §2.1 签名串逐字；空 body/中文 body sha256 固定值；**ai-service 黄金向量**；query 排序（服务端口径 & 客户端口径）；编码规则冻结；timestamp/nonce 参与签名；4 个 header；caller 可配；nonce UUID 唯一（200 次）；secret/secret-next 双密钥；密钥缺失→`AiServiceUnavailableException`；body 原始字节 |
| `InternalAiClientTest` | 22 | 7 个内部接口的成功链路（含 query 排序、空 body DELETE、body traceId 注入、chunks/FAQ/任务解析）；**独立实现重算签名**（`AiSignatureVerifier`，不复用生产代码）；MDC traceId 生成回写；401+2010/2011、403+2012、503+7002、非 JSON 错误体、2xx code!=0、2xx 非 JSON → `AiServiceException` 映射；连接失败/读超时 → `AiServiceUnavailableException`；**真实 JDK RestClient read 超时 200ms 生效**；密钥缺失不发请求；**日志不泄密**；**无 `@Transactional`** |
| `InternalAiPropertiesTest` | 4 | 契约默认值、覆盖/去尾斜杠、secret→secretNext 轮换兜底、非法 timeout/空 caller 归一 |
| `InternalAiConfigTest` | 2 | Bean 装配（Signer/Client/RestClient/Properties）、密钥缺失不阻断启动 |
| **合计** | **41** | 0 fail / 0 error / 0 skip |

**④ 全量回归（业务单体）**

```
> .\mvnw.cmd -B -pl campuslearn-core test
[INFO] Tests run: 363, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS   Total time: 54.043 s   （Finished at: 2026-12-02T23:42:38+08:00）
```

与 T2.3 动手前基线（363 − 41 = 322 个既有用例）相比无回归；本任务新增 41 个用例。`ArchitectureTest`（11）、`ApplicationContextTest`、`Contract/OpenApiConsistencyTest` 及存量业务用例全绿；两次全量结果差异仅为本任务新增的"真实超时/日志安全"两条用例（361 → 363）。

---

## 6. 与 ai-service 契约互验（不启动服务）

除 `InternalSignerTest` 的冻结黄金向量外，另用**两侧真实编译产物**做一次性互验脚本（临时目录，不入仓；classpath = `campuslearn-core/target/classes` + `ai-service/target/classes`）：

```
> java -cp "<temp>;campuslearn-core\target\classes;ai-service\target\classes" SignInteropCheck
[GOLDEN] business sign = 8f744cc58aaef4dbb2e72925eeda549b72c6e186dc93c7e4f616e22130a3ed7d
[GOLDEN] expected      = 8f744cc58aaef4dbb2e72925eeda549b72c6e186dc93c7e4f616e22130a3ed7d
[GOLDEN] MATCH         = true
[POST] signString     = POST\n/internal/v1/rag/search\ncourseId=20001&onShelfOnly=true\n08fb0ffa…f74682\n1700000000000\n22222222-2222-2222-2222-222222222222
[POST] business sign  = ea84738681e247132ea548aa3b5f6f481103cdaec84dc46dfb99f290c6f3b7d3
[POST] ai-service hm  = ea84738681e247132ea548aa3b5f6f481103cdaec84dc46dfb99f290c6f3b7d3
[POST] MATCH          = true
[GET]  nonce          = 94f45548-f6e5-4d78-a3ac-3535fa91f4f2
[GET]  MATCH          = true
INTEROP_OK
```

**结论**：业务侧 `InternalSigner` 生成的签名（含中文 body 原始 UTF-8 字节、服务端排序后的 query、timestamp/nonce）与 ai-service `InternalSignStrings` 重建值**逐字节一致**；`InternalAiClientTest` 中每个出站请求的签名均由测试侧独立 `Mac/MessageDigest` 实现重算并断言相等 → 契约级互验成立。**真实 HTTP E2E（业务 client → 运行中的 ai-service 200）未在本任务执行**（任务明确不启动 ai-service；建议 G4 由 Lead 补，见 §8 R-1）。

---

## 7. 越界 / 红线自查

| 检查项 | 结果 |
| --- | --- |
| `ai-service/**` | 未修改（`git status` 中 ai-service 改动为 T2.4 并行任务，时间上晚于本任务且非本 Agent 写入） |
| `Implements.md` / `docs/spec/M2-*` / `docs/openapi/v1.yaml` / 根 pom / 订单/学习代码 | 未修改 |
| git commit | **未执行**（任务要求） |
| 硬编码密钥 / Token | 无；密钥仅环境变量占位；真实 secret 检索命中 0（§4） |
| RED-01 Feign/Nacos/Gateway/Sentinel/Seata | 未引入（仅 Spring 自带 RestClient/JDK HttpClient） |
| RED-04 订单唯一索引/幂等 | 未触碰 |
| RED-05 `-DskipTests` | 未使用；全量 0 skip |
| RED-06 密钥 | 无硬编码、日志不打印（测试断言） |
| RED-07 `synchronized` 内远程调用 | 无 `synchronized`；虚拟线程默认开启（`spring.threads.virtual.enabled=true`），客户端无共享可变状态 |
| 事务内远程调用（AGENTS §5.1） | 客户端不开事务，注释+测试固化；调用方（T2.9/T2.11）须在提交后调用 |
| 空 catch | 无；所有 catch 均记录或转换（`parseErrorPayload` 的 debug 分支仅忽略非 JSON 解析细节，不吞业务异常） |
| 敏感日志 | 不打印 secret/签名/body；traceId/path/耗时齐全 |

---

## 8. 未决项 / 风险（交 Lead / 后续任务）

| 编号 | 项 | 影响 | 建议 |
| --- | --- | --- | --- |
| R-1 | **未跑真实 HTTP E2E**（client → 运行中 ai-service 200/2010/2011/2012） | T2.3 验收含"集成：业务 client → ai-service 200" | 黄金向量 + 两侧编译产物互验已覆盖签名公式；建议 G4/T2.9 启动 ai-service 后补一条冒烟（健康 + 一次签名 POST），本任务遵守"不启动 ai-service"约束 |
| R-2 | 重试/熔断未实现 | 本任务范围外 | T2.9 用 Resilience4j 实现（failureRate 50%/窗口 20/open 30s，M2 Spec §8.5），仅按契约允许的场景重试 |
| R-3 | `contentHash` 口径 | T2.1 证据 R-1 已统一"裸 64 位小写 hex"；客户端不校验格式 | T2.4/T2.11 保证传裸 hex；如契约变更需回归黄金向量测试 |
| R-4 | 双密钥轮换未做真实轮换演练 | 业务侧签名优先 `secret`，仅 `secret` 空用 `secret-next` 兜底 | 运维按"先同时配置两密钥 → 换 secret → 移除 next"顺序；ai-service 侧已同时接受两者 |
| R-5 | `application-local.yml` 未改 | 默认 base-url 已为 `127.0.0.1:8081`；本地改端口需 `AI_SERVICE_BASE_URL` | 无实际影响；如需 local 专属值，后续按需追加（不写死） |
| R-6 | health 组件 DTO 前向兼容 | `AiHealth.ComponentHealth` 忽略未知字段（v1.4 只加不删） | T2.8 新增组件字段无需改客户端 |
| R-7 | 2010/2011/2012 对外映射为 7002 | 签名失败是配置/时钟问题，非 AI 业务故障 | 上层用 `signingFailure()` 打告警日志（不打印原因细节）；禁止自动重试 |
| R-8 | connect 超时未单独真实模拟 | 连接拒绝即时失败，已用 read 超时真实测试覆盖"超时→Unavailable" | 配置绑定测试 + read 超时真实测试已足够；E2E 可顺带验证 connect |
| R-9 | 并行任务（T2.4）同时修改 `ai-service/**` | 本任务未触碰；全量 core 测试与 ai-service 无关不受影响 | G4 全量门禁时统一复核两任务 diff |

## 9. 后续任务建议

- **T2.4/T2.5 可继续**：`ragIngest/ragIngestStatus/ragSearch` 客户端契约已就绪并有 mock 契约测试；T2.4 只需 ai-service 侧入库实现 + 联调（E2E 建议由 Lead 启动服务后跑一次）。
- **T2.7/T2.9/T2.11 可直接复用**：`listFaq`（T2.7）、`health` + 错误映射/降级捕获（T2.9，catch `AiServiceUnavailableException` 或统一 `AiServiceException`）、`ragIngest/status/delete/courseStatus`（T2.11）。
