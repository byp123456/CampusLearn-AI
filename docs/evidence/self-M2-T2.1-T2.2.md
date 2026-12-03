# self-M2-T2.1/T2.2 编码自证 — ai-service 骨架 + 内部签名 + health + PG 迁移 V1

> 任务：M2 **T2.1**（ai-service 独立工程骨架 / 版本 spike / 内部签名 / health）与 **T2.2**（Flyway V1 + pgvector 索引 + EXPLAIN/验证）。
> 依据：`docs/spec/M2-ai-chat.md` v0.2（G1 已批准）、`docs/plan/M2-tdd.md` T2.1/T2.2、`Implements.md` §2/§11/§12/§14、`AGENTS.md` §2–§6。
> 执行：编码 Agent（2026-12-02，Windows PowerShell 7，DSH danger-full-access）；**未 git commit**。
> 环境：`. .\scripts\mvn-env.ps1`（JDK 21.0.12.1 + `.env.local`），PG 18.7 + pgvector 0.8.7（`campuslearn_ai_test`），Redis 3.2.100 db1，DashScope 假 Key（测试不调用外网）。

---

## 1. 交付文件清单（写作用域内）

`git status --porcelain=v1 -uall -- ai-service .gitignore`（34 个新文件 + 1 行 .gitignore）：

```
 M .gitignore
?? ai-service/.mvn/wrapper/maven-wrapper.jar
?? ai-service/.mvn/wrapper/maven-wrapper.properties
?? ai-service/mvnw
?? ai-service/mvnw.cmd
?? ai-service/pom.xml
?? ai-service/src/main/java/com/campuslearn/ai/AiServiceApplication.java
?? ai-service/src/main/java/com/campuslearn/ai/common/api/ApiResponse.java
?? ai-service/src/main/java/com/campuslearn/ai/common/error/ErrorCode.java
?? ai-service/src/main/java/com/campuslearn/ai/common/trace/TraceContext.java
?? ai-service/src/main/java/com/campuslearn/ai/common/trace/TraceIdFilter.java
?? ai-service/src/main/java/com/campuslearn/ai/config/AiProperties.java
?? ai-service/src/main/java/com/campuslearn/ai/config/InternalSignProperties.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/health/ComponentHealth.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/health/DashScopeHealthProbe.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/health/HealthController.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/health/HealthResponse.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/health/HealthService.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/health/PostgresHealthProbe.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/health/RedisHealthProbe.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/sign/CachedBodyHttpServletRequest.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/sign/InternalSignatureFilter.java
?? ai-service/src/main/java/com/campuslearn/ai/internal/sign/InternalSignStrings.java
?? ai-service/src/main/resources/application-local.yml
?? ai-service/src/main/resources/application.yml
?? ai-service/src/main/resources/db/migration/V1__rag_schema.sql
?? ai-service/src/test/java/com/campuslearn/ai/AiServiceApplicationTests.java
?? ai-service/src/test/java/com/campuslearn/ai/dependency/NacosExclusionTest.java
?? ai-service/src/test/java/com/campuslearn/ai/internal/health/HealthControllerTest.java
?? ai-service/src/test/java/com/campuslearn/ai/internal/health/HealthServiceTest.java
?? ai-service/src/test/java/com/campuslearn/ai/internal/sign/InternalSignStringsTest.java
?? ai-service/src/test/java/com/campuslearn/ai/internal/sign/InternalSignatureFilterTest.java
?? ai-service/src/test/java/com/campuslearn/ai/rag/RagSchemaMigrationTest.java
?? ai-service/src/test/java/com/campuslearn/ai/support/InternalSignTestSupport.java
?? ai-service/src/test/resources/application-test.yml
```

- 根 `pom.xml`、`campuslearn-core/**`、`Implements.md`、M2 文档**未由本任务修改**。
- 根 `.gitignore` 仅新增一行（Maven wrapper jar 否则被 `*.jar` 忽略）：
  ```diff
  *.jar
  !.mvn/wrapper/maven-wrapper.jar
  +!ai-service/.mvn/wrapper/maven-wrapper.jar
  ```
  验证：`git check-ignore -v ai-service/.mvn/wrapper/maven-wrapper.jar` →
  `.gitignore:6:!ai-service/.mvn/wrapper/maven-wrapper.jar  ai-service/.mvn/wrapper/maven-wrapper.jar`（未被忽略）。
- 说明：执行期间工作区 `Implements.md` 出现 v1.4 契约增量修改（T2.0 并行任务产出，非本任务；本任务只读不写）。`git status` 因此同时显示 ` M Implements.md`。

---

## 2. T2.1 工程与版本（D-M2-01 / D-M2-02）

### 2.1 独立 Maven 工程

- `ai-service/pom.xml`：`parent = org.springframework.boot:spring-boot-starter-parent:3.3.13`（**Boot 3.3.13 不变**），`groupId=com.campuslearn`、`artifactId=ai-service`、`version=0.1.0-SNAPSHOT`、Java 21。
- **不加入根聚合**：根 `pom.xml` 未修改（modules 仍只有 `campuslearn-core`）。
- 自带 wrapper（复制根 `.mvn/` + `mvnw` + `mvnw.cmd`）：
  ```
  ai-service/.mvn/wrapper/maven-wrapper.jar          63093 bytes
  ai-service/.mvn/wrapper/maven-wrapper.properties     279 bytes
  ai-service/mvnw                                     11336 bytes
  ai-service/mvnw.cmd                                  7903 bytes
  ```
  `cd ai-service; .\mvnw.cmd -v` 回显（wrapper 管理发行版，而非裸 mvn）：
  ```
  Apache Maven 3.9.9 (8e8579a9e76f7d015ee5ec7bfcdc97d260186937)
  Maven home: C:\Users\byp\.m2\wrapper\dists\apache-maven-3.9.9-bin\33b4b2b4\apache-maven-3.9.9
  Java version: 21.0.12.1, vendor: Oracle Corporation, runtime: D:\JAVA\java\jdk-21...
  ```

### 2.2 依赖关键坐标（版本锁定）

| 组件 | 坐标/版本 | 说明 |
| --- | --- | --- |
| Spring Boot parent | `org.springframework.boot:spring-boot-starter-parent:3.3.13` | AGENTS §2 锁定 |
| Spring AI BOM | `org.springframework.ai:spring-ai-bom:1.0.0-M6`（dependencyManagement import） | D-M2-01 |
| Spring AI Alibaba | `com.alibaba.cloud.ai:spring-ai-alibaba-starter:1.0.0-M6.1`（exclude Nacos，见 §3） | D-M2-01/D-M2-09 |
| pgvector store | `org.springframework.ai:spring-ai-pgvector-store-spring-boot-starter:1.0.0-M6` | T2.2/T2.5 |
| Resilience4j | `io.github.resilience4j:resilience4j-spring-boot3:2.2.0` | T2.6/T2.8 使用 |
| PG 驱动 | `org.postgresql:postgresql`（Boot BOM = 42.7.7，runtime） | — |
| Flyway | `org.flywaydb:flyway-core` + `flyway-database-postgresql`（Boot BOM = 10.10.0） | T2.2 |
| Starter | web / validation / actuator / data-redis / aop；`lombok` optional；`spring-boot-starter-test` test | — |

M6.1 属性名以 Alibaba autoconfigure jar 的 `spring-configuration-metadata.json` 核对后写入（**非猜测**）：
`spring.ai.dashscope.api-key`、`spring.ai.dashscope.chat.options.model`、`spring.ai.dashscope.embedding.options.model`、
`spring.ai.dashscope.embedding.options.dimensions`、`spring.ai.dashscope.read-timeout`（实现为 `Duration.ofSeconds`，**单位秒**，默认 10）。

### 2.3 配置（`application.yml` + `application-local.yml` + test profile）

| 键 | 值 | 证据/说明 |
| --- | --- | --- |
| `server.port` | **8081** | `AiServiceApplicationTests.m2ConfigurationLocked` 断言 |
| `spring.datasource.url` | `${PG_URL}` / `${PG_USER}` / `${PG_PASSWORD}` | 测试 profile 用 `${PG_TEST_URL}` |
| `spring.data.redis.*` | host/port/password 环境变量；`database=${REDIS_DATABASE:2}`；test 固定 **db1** | 测试断言 db=1 |
| `spring.ai.dashscope.api-key` | `${DASHSCOPE_API_KEY:}`；test profile 假 Key `test-key` | RED-06：真实 Key 不入仓 |
| `app.ai.model.chat` / `.embedding` | `${AI_CHAT_MODEL:qwen-plus}` / `${AI_EMBEDDING_MODEL:text-embedding-v3}`，并绑定到 `spring.ai.dashscope.*.options.model` | 模型名禁止硬编码（AGENTS §6.2） |
| `app.ai.rag.top-k/similarity-threshold/ef-search` | 5 / 0.5 / 40 | 测试断言 |
| `app.ai.lowconf-cache-ttl-seconds` | 600 | 测试断言 |
| `app.ai.chunk.size/overlap` | 800 / 100 | 测试断言 |
| `app.internal-sign.secret/secret-next` | `${INTERNAL_SIGN_SECRET:}` / `${INTERNAL_SIGN_SECRET_NEXT:}` | 双密钥轮换 |
| `app.internal-sign.timestamp-window-seconds/allowed-caller` | 300 / `business-monolith` | §2.3 |
| Flyway | enabled，`classpath:db/migration` | T2.2 |
| Actuator | 暴露 `health,info` | §12.1（liveness/readiness 由 Boot 默认组提供） |

`application-local.yml`：local 专属调试日志 + `app.ai.kb-seed-enabled=false`（T2.10 预留）。
`src/test/resources/application-test.yml`：PG test 库 + Redis db1 + 假 DashScope Key/模型名 + 测试专属签名假密钥；**不连业务 MySQL（RED-03）**。

---

## 3. D-M2-09 / RED-01：Nacos 传递依赖排除结论（spike 结果）

`spring-ai-alibaba-starter` → `spring-ai-alibaba-core` POM 直接声明了
`com.alibaba.nacos:nacos-client-mse-extension:1.0.4`、`com.alibaba.cloud:spring-alibaba-nacos-config:2023.0.1.3`。
已在 `ai-service/pom.xml` 的 starter 依赖上显式 exclude 二者（仅库级依赖，未引入任何 Nacos 治理能力）。

**结论：exclude 可行，无需 D-M2-09 回退登记。** 证据：

1) `dependency:tree` 过滤为空（命令与回显）：
   ```
   > .\mvnw.cmd -B dependency:tree "-Dincludes=com.alibaba.nacos"
   [INFO] --- dependency:3.6.1:tree (default-cli) @ ai-service ---
   [INFO] BUILD SUCCESS          ← 无任何 com.alibaba.nacos 依赖行

   > .\mvnw.cmd -B dependency:tree "-Dincludes=com.alibaba.cloud:spring-alibaba-nacos-config"
   [INFO] --- dependency:3.6.1:tree (default-cli) @ ai-service ---
   [INFO] BUILD SUCCESS          ← 无 spring-alibaba-nacos-config 依赖行
   ```
2) `NacosExclusionTest`（3 tests 绿）：`com.alibaba.nacos.api.NacosFactory`、`com.alibaba.nacos.client.naming.NacosNamingService`、
   `com.alibaba.cloud.nacos.NacosConfigProperties` 均 `ClassNotFoundException`；`META-INF/maven/com.alibaba.nacos/` 与
   `spring-alibaba-nacos-config/pom.properties` 资源不存在；同时断言 `DashScopeChatModel`/`DashScopeEmbeddingModel`/`PgVectorStore` 存在（exclude 未误伤）。
3) 打包 jar 实际启动成功（§5.1），启动日志无 `nacos/Nacos` 行（上下文可正常加载 = 无 Nacos 自动配置硬依赖）。
4) `spring-ai-alibaba-autoconfigure` 的 `PromptTemplateAutoConfiguration` 由 `spring.ai.nacos.prompt.template.enabled=false`（默认）关闭，未创建任何 Nacos 相关 Bean。

> 备注：`NacosPromptTmplProperties` 类仍位于（允许的）Alibaba autoconfigure jar 中，但包名为 `com.alibaba.cloud.ai.*`，不属于 `com.alibaba.nacos` 类；未启用治理能力。

---

## 4. T2.1 内部签名过滤器（`Implements.md` §2 逐字实现）

- 适用路径：`/internal/v1/**`（`shouldNotFilter` 仅放过非内部路径）。
- **health 选择「同样签名」**（不放行匿名）：契约 §2「适用所有 /internal/v1/** 接口」，§11.3 亦明确 GET 无 body 时按空 body sha256 签名。
- 请求头：`X-Internal-Sign` / `X-Internal-Timestamp`（epochMillis）/ `X-Internal-Nonce`（UUID）/ `X-Internal-Caller: business-monolith`。
- 签名串（`InternalSignStrings`，无第三方依赖）：
  ```
  signString = METHOD + "\n" + PATH + "\n" + sortedQueryString + "\n"
             + sha256Hex(rawBody) + "\n" + timestamp + "\n" + nonce
  signature  = HMAC-SHA256(signString, secret) 小写 hex
  ```
  - `PATH` 用 `request.getRequestURI()`（不含域名/query）；
  - `sortedQueryString` 用**原始未解码** key/value，按 key 字典序、同 key 再按 value；无 query 为空串；
  - body 使用**原始字节**（`CachedBodyHttpServletRequest` 在过滤器链最前一次性缓存，保持 UTF-8 原字节，controller 可再次读取）。
- 校验顺序与返回（失败统一 `ApiResponse` 风格 JSON：`code/message/data:null/traceId`，不泄露具体失败原因；HTTP 状态按 §14）：
  1. 缺头/非法 nonce 长度 → `401` + `2010`
  2. 时间戳不可解析或偏差 > ±300s → `401` + `2010`
  3. caller ≠ `business-monolith` → `403` + `2012`
  4. HMAC 不匹配（secret / secret-next 任一匹配即通过）→ `401` + `2010`
  5. nonce Redis `SET NX EX 300` 失败 → `401` + `2011`
  - 常量时间比较（`MessageDigest.isEqual`）；密钥/签名/nonce 明文不进日志；traceId 透传入站 `X-Trace-Id`（缺失则生成）。
  - Redis 异常时 fail-closed 返回 2010（签名通过前不消费 nonce，避免恶意耗尽 nonce）。
- 单测黄金向量（外部 PowerShell/.NET 预计算，测试内独立实现重算签名以自证契约）：
  - 空 body sha256 = `e3b0c442…b855`；
  - 含中文 body `{"question":"你好","courseId":20001}`（UTF-8）sha256 = `d18e6107…955e`；
  - `POST\n/internal/v1/chat\na=1&b=2\n<sha>\n1700000000000\n1111…` + `golden-secret` 的 HMAC =
    `8f744cc58aaef4dbb2e72925eeda549b72c6e186dc93c7e4f616e22130a3ed7d`。

---

## 5. 构建、启动与 health 回显

### 5.1 `.\mvnw.cmd clean verify`（最终回显，EXIT=0）

```
[INFO] Tests run: 5,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.AiServiceApplicationTests
[INFO] Tests run: 3,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.dependency.NacosExclusionTest
[INFO] Tests run: 1,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.health.HealthControllerTest
[INFO] Tests run: 4,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.health.HealthServiceTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.sign.InternalSignatureFilterTest
[INFO] Tests run: 6,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.sign.InternalSignStringsTest
[INFO] Tests run: 10, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.RagSchemaMigrationTest
[INFO] Tests run: 41, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: ...\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar
[INFO] Replacing main artifact ... with repackaged archive, adding nested dependencies in BOOT-INF/.
[INFO] BUILD SUCCESS
[INFO] Total time:  24.672 s
```

- 无 `-DskipTests`，0 fail / 0 error / **0 skip**；测试全部真实 PG test 库 + 真实 Redis db1（无 H2、无 mock PG/Redis 核心行为；仅 `HealthServiceTest` 用 Mockito 验证聚合降级逻辑、`HealthControllerTest` 走真实中间件）。
- 打包产物可执行 jar：`ai-service/target/ai-service-0.1.0-SNAPSHOT.jar`。

### 5.2 jar 启动（8081）

```
... c.campuslearn.ai.AiServiceApplication : Starting AiServiceApplication v0.1.0-SNAPSHOT using Java 21.0.12.1 ...
... org.flywaydb.core.FlywayExecutor        : Database: jdbc:postgresql://127.0.0.1:5432/campuslearn_ai_test (PostgreSQL 18.7)
... o.f.core.internal.command.DbMigrate     : Schema "public" is up to date. No migration necessary.
... o.s.b.w.embedded.tomcat.TomcatWebServer : Tomcat started on port 8081 (http) with context path '/'
... c.campuslearn.ai.AiServiceApplication   : Started AiServiceApplication in 7.858 seconds ...
```
（启动日志无 Nacos 相关行。）

### 5.3 `/internal/v1/health` 真实 HTTP 回显（jar + test PG + Redis db1 + 假 Key）

**① 未签名 → 401（证明 health 未放行匿名，需内部签名）：**
```
HTTP 401
{"code":2010,"message":"内部调用签名校验失败","data":null,"traceId":"2379a5f9095447cb"}
```
**② 错误密钥签名 → 401 + 2010：**
```
HTTP 401
{"code":2010,"message":"内部调用签名校验失败","data":null,"traceId":"evidence-wrong-0001"}
```
**③ 正确签名（`.env.local` 真实 `INTERNAL_SIGN_SECRET`，GET 空 body sha256）→ 200：**
```
HTTP 200
X-Trace-Id: evidence-health-0001
{"code":0,"message":"OK","data":{"status":"UP","components":{
  "postgres":{"status":"UP","pgvector":"0.8.7"},
  "postgres.pgvector":{"status":"UP"},
  "pgvector":{"status":"UP","version":"0.8.7"},
  "redis":{"status":"UP"},
  "dashscope":{"configured":true,"status":"UP"}}},
  "traceId":"evidence-health-0001"}
```
**④ 同一 nonce 重放 → 401 + 2011：**
```
HTTP 401
{"code":2011,"message":"内部调用重复","data":null,"traceId":"evidence-health-0001"}
```
**⑤ 失败响应同样透传 `X-Trace-Id` 响应头**（`evidence-health-0001`），与 body `traceId` 一致。

> **与任务卡简写形状的差异（显式说明）**：任务卡写 `{status, components:{postgres:{status,pgvector}, redis:{status}, dashscope:{configured}}}`；
> 执行期间 T2.0 已把 `Implements.md` 升级到 v1.4，§11.3 明确「成功响应 §1.2 包裹」+ 组件键 `components["postgres.pgvector"].status`、
> `components.pgvector.status`（兼容字段）、`components.dashscope.status` 等。本实现**以 v1.4 契约为准**，同时在 `data.components` 内保留
> `postgres:{status,pgvector}`（任务卡形态）与 `pgvector:{status,version}` 兼容键，故两种断言口径均可命中所需数据；
> `HealthControllerTest` 对上述全部路径做了断言。若 G4 按旧简写期望裸 `status` 根字段，需同步按 v1.4 口径复核。

---

## 6. T2.2 PG 迁移 V1（Flyway）

### 6.1 迁移文件

`ai-service/src/main/resources/db/migration/V1__rag_schema.sql`（PostgreSQL，Flyway 10.10.0）：
- 顶部 `CREATE EXTENSION IF NOT EXISTS vector;`（两库已预装 0.8.7，幂等兜底；执行时 Flyway 记录
  `WARN … extension "vector" already exists, skipping (SQL State: 42710)`，迁移成功，无需移除）。
- `rag_documents`（§6.1）：`UNIQUE(document_id, version)`、`idx(course_id,status)`、`idx(content_hash)`、status/version/chunk_count CHECK。
- `rag_chunks`（§6.2）：FK→`rag_documents(id) ON DELETE CASCADE`、`UNIQUE(rag_document_id, chunk_no)`、
  `embedding vector(1024)`、**HNSW `vector_cosine_ops`（m=16, ef_construction=64）**、`idx(course_id)`。
- `ingest_tasks`（§6.3）：status/fail_code/retryable/version，`idx(document_id)`、`idx(course_id)`、`idx(status, created_at)`。
- `faq_entries`（§6.4）：`course_id` 可空（全局），`idx(course_id, enabled)`。
- `low_confidence_queries`（§6.5）：trace_id/query_hash/query_preview/top_similarity/fallback_type，`idx(created_at)`、`idx(course_id, created_at)`。

### 6.2 迁移执行回显（`campuslearn_ai_test`）

```
> psql -d campuslearn_ai_test -c "SELECT installed_rank, version, description, type, success FROM flyway_schema_history;"
 installed_rank | version | description | type | success
              1 | 1       | rag schema  | SQL  | t
```
`\dt`：`faq_entries / flyway_schema_history / ingest_tasks / low_confidence_queries / rag_chunks / rag_documents`（5 张业务表 + history）。

`\d rag_chunks`（关键行）：
```
 embedding       | vector(1024)                   |
Indexes:
    "rag_chunks_pkey" PRIMARY KEY, btree (id)
    "idx_rag_chunks_course_id" btree (course_id)
    "idx_rag_chunks_embedding_hnsw" hnsw (embedding vector_cosine_ops) WITH (m='16', ef_construction='64')
    "uk_rag_chunks_document_chunk" UNIQUE CONSTRAINT, btree (rag_document_id, chunk_no)
Foreign-key constraints:
    "fk_rag_chunks_document" FOREIGN KEY (rag_document_id) REFERENCES rag_documents(id) ON DELETE CASCADE
```
`\d rag_documents`（关键行）：
```
 content_hash | character(64)  | not null |
Indexes:
    "idx_rag_documents_content_hash" btree (content_hash)
    "idx_rag_documents_course_status" btree (course_id, status)
    "uk_rag_documents_document_version" UNIQUE CONSTRAINT, btree (document_id, version)
```
- 自动化断言（`RagSchemaMigrationTest`，10 tests）：5 表存在、`format_type = vector(1024)`、HNSW 索引
  `USING hnsw ... vector_cosine_ops`、两条 UNIQUE、FK、12 个期望索引、status CHECK 拒绝非法值、
  **重复 `flyway.migrate()` 为 no-op（迁移可重复）**、EXPLAIN 断言（见 §6.3）。

### 6.3 EXPLAIN 证据（检索排序 SQL；样本行在事务内 ROLLBACK，未污染库）

```sql
BEGIN;
-- insert 1 doc + 3 chunks（1024 维常量向量）
SET LOCAL hnsw.ef_search = 40;
SET LOCAL enable_seqscan = off;
EXPLAIN (ANALYZE, BUFFERS)
  SELECT id, course_id, content FROM rag_chunks
  ORDER BY embedding <=> '<vector(1024)>'::vector LIMIT 5;
ROLLBACK;
```
**结论（无过滤检索）**：
```
Limit (actual time=0.031..0.043 rows=3)
  ->  Index Scan using idx_rag_chunks_embedding_hnsw on rag_chunks
        Order By: (embedding <=> '[...]'::vector)
        Index Searches: 1
```
→ **`ORDER BY embedding <=> ? LIMIT topK` 命中 HNSW 余弦索引**；`hnsw.ef_search=40` 可按配置在会话级设置。

**过滤检索（`WHERE course_id = 20001`）在小数据集（3 行）上的计划**：
```
Limit
  -> Sort (Sort Key: (embedding <=> '[...]'::vector))
       -> Bitmap Heap Scan on rag_chunks (Recheck Cond: course_id = 20001)
            -> Bitmap Index Scan on idx_rag_chunks_course_id
```
→ 小数据集下规划器选择「course_id 索引过滤 + 排序」（代价更低，符合预期）；HNSW 索引本身已验证可用。
**T2.5 必须在真实语料数据量下复测过滤检索的 `EXPLAIN (ANALYZE, BUFFERS)` 并调 `ef_search`/查询形态**（见 §9 未决项）。

**回滚说明**：Flyway Community 无 undo 脚本；本迁移为 forward-only。本地/测试库回滚方式仅为
`DROP TABLE rag_chunks, rag_documents, ingest_tasks, faq_entries, low_confidence_queries CASCADE;` +
`DELETE FROM flyway_schema_history WHERE version='1';`（**仅限本地/测试**；生产不回滚，走后续 V2 修复）。

---

## 7. 测试清单（41 tests）

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `AiServiceApplicationTests` | 5 | test profile 上下文；PG test 库；无 MySQL 驱动（RED-03）；端口 8081/Redis db1/app.ai 默认值；签名配置 |
| `InternalSignStringsTest` | 6 | §2.1 签名串逐字（空 body/query）、query 字典序、sha256 固定向量、HMAC 黄金向量、常量时间比较 |
| `InternalSignatureFilterTest` | 12 | MockMvc+真实 Redis：正确签名 200、乱序 query 排序、错签 2010、缺头 2010、过期/非法时间戳 2010、caller 2012、nonce 重放 2011、secret-next 轮换、POST UTF-8 body 缓存可再读、`/actuator` 不被过滤、失败透传 traceId |
| `HealthControllerTest` | 1 | 真实 PG/Redis：200 + `data.status=UP`、postgres UP + pgvector=0.8.7、redis UP、dashscope.configured=true、v1.4 组件键 |
| `HealthServiceTest` | 4 | 聚合降级：全 UP / PG DOWN / Redis DOWN / DashScope 未配置 DEGRADED+UNCONFIGURED |
| `RagSchemaMigrationTest` | 10 | Flyway V1/可重复、5 表、vector(1024)、HNSW、UNIQUE/FK/CHECK、12 索引、EXPLAIN 命中 HNSW |
| `NacosExclusionTest` | 3 | Nacos client/config class 与 maven 元数据均不存在；DashScope/pgvector 核心类存在 |
| **合计** | **41** | 0 fail / 0 error / 0 skip |

---

## 8. `git status`（任务收尾）

```
$ git status --porcelain=v1
 M .gitignore
 M Implements.md     ← T2.0 并行任务的契约 v1.4 修改，非本任务改动
?? ai-service/       ← 本任务 34 个新文件（见 §1）
```
- 未执行 `git add` / `git commit`；未修改 `campuslearn-core/**`、根 `pom.xml`、M2 文档与历史证据/审查文件。
- `ai-service/target/` 已被根 `.gitignore` 的 `target/` 忽略（未出现在 status）。

---

## 9. 未决项 / 风险（交 Lead / 后续任务）

| 编号 | 项 | 影响 | 建议 |
| --- | --- | --- | --- |
| R-1 | `rag_documents.content_hash` 按 Spec §6.1 为 `CHAR(64)`，但契约 §11.4 请求字段 `contentHash` 定义为 `sha256:<64 hex>`（71 字符） | T2.4 入库幂等键落库会超列长 | **T2.4 前需拍板**：落库存裸 64 hex（推荐，`sha256:` 前缀仅在传输层）或改 `VARCHAR(71)`（需 V2 迁移）。当前 V1 未建约束冲突数据 |
| R-2 | Flyway 10.10.0（Boot 3.3.13 BOM）对 PostgreSQL 18.7 提示「newer than supported version(16)」 | 仅 WARN，V1 实测成功 | 维持锁定（AGENTS §2）；M4 硬化时按审批升级 Flyway |
| R-3 | 过滤检索（`course_id + ORDER BY 距离`）在小数据集走 course_id 索引 + 排序，未走 HNSW | 大语料下性能/召回需验证 | T2.5 用真实语料跑 `EXPLAIN (ANALYZE, BUFFERS)`，必要时调整 SQL（先按课程过滤再 HNSW / 部分索引 / ef_search） |
| R-4 | health `dashscope` 仅检查凭据是否配置（不调用外网，T2.1 范围） | 无法反映 DashScope 真实可达性 | T2.8 增加真实探活/熔断状态（保持 `configured` 字段不变，只加不删） |
| R-5 | 契约 §11 通用约定「GET/DELETE 无 body 时 `X-Trace-Id` 必填」，服务端当前缺失时生成（容错） | 规则未强制 | T2.3 业务侧 `InternalSignClient` 必须始终发送；是否在服务端强制由 T2.3/审查决定（契约 §1.8 中 X-Trace-Id 为可选，存在轻微张力） |
| R-6 | health 成功响应按 v1.4 使用 §1.2 包裹（含 `postgres` 任务卡兼容键 + `pgvector`/`postgres.pgvector` 契约键） | 与任务卡简写形状不同 | G4/G5 按 `Implements.md` v1.4 §11.3 复核；多余键为「只加不删」 |
| R-7 | D-M2-09 结论：Nacos 已成功 exclude（classpath 无 Nacos，启动正常） | RED-01 无风险 | 无需人类例外确认；建议在 G4/G5 顺带确认该结论 |

## 10. 后续任务建议

- **T2.3 可继续**：签名过滤器 + 双密钥 + nonce 已可用；业务侧 `InternalSignClient` 按本任务 §4 公式实现并复用同形测试向量（建议将黄金向量纳入契约测试）。
- **T2.4 可继续（先解 R-1）**：Flyway V1 表结构与 HNSW 已就绪；入库管道需先确认 contentHash 存储口径。
- **T2.5 依赖 T2.4** 并须复测过滤检索 EXPLAIN（R-3）。
