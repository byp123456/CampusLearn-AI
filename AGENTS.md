以下是一份针对 **CampusLearn AI** 项目的 AGENTS.md。它把技术选型中的架构决策、分层约束、AI 服务边界和验证要求，压缩成 Agent 每次进入项目都会自动加载的行为契约。文件控制在可维护的篇幅内，每条规则都尽量可机械执行，而非模糊的“建议”。

markdown

# AGENTS.md — CampusLearn AI

> 给 AI Coding Agent 的项目契约。读完再动手。  
> 本项目遵循“模块化单体 + 独立 ai-service”模式，不做全量微服务。

---

## 1. 项目身份

- **名称**：CampusLearn AI（AI 增强的在线教育/校园服务平台）
- **架构**：业务单体（用户 / 课程 / 订单 / 学习，模块间 Java 接口调用） + 独立 `ai-service`（答疑 RAG + 推荐重排）
- **语言 / 框架**：Java 21 LTS + Spring Boot 3.3.x
- **构建**：Maven 3.9+（使用 `./mvnw`，不裸调 `mvn`）
- **测试**：JUnit 5 + Mockito + Testcontainers（集成测试必须真实中间件，禁止 H2 模拟 MySQL/PG）

---

## 2. 技术栈快照（版本锁定，禁止猜测或升级）

| 类别                                                     | 产品                             | 版本                     |
| ------------------------------------------------------ | ------------------------------ | ---------------------- |
| JDK                                                    | Java                           | 21 LTS                 |
| 业务框架                                                   | Spring Boot                    | 3.3.x                  |
| ORM                                                    | MyBatis-Plus                   | 3.5.x                  |
| 业务数据库                                                  | MySQL                          | 8.0                    |
| 缓存                                                     | Redis                          | 7.x                    |
| AI 框架                                                  | Spring AI Alibaba              | 随 Spring AI 兼容版本       |
| 主力模型                                                   | DashScope qwen-max / qwen-plus | API 调用                 |
| 向量库                                                    | PostgreSQL + pgvector          | 独立 PG 实例，不与业务 MySQL 混用 |
| 韧性                                                     | Resilience4j                   | 2.x                    |
| **禁止未经确认修改 `pom.xml` 中的 parent 版本、JDK 版本或上述任何组件的主版本。** |                                |                        |

---

## 3. 目录边界与架构规则

### 3.1 业务单体（`campuslearn-core`）

src/main/java/com/campuslearn/  
├── user/ # 用户模块  
├── course/ # 课程模块  
├── order/ # 订单模块  
├── learning/ # 学习模块：选课/章节进度/学习记录/完成状态 + 学习行为画像 + 教师学习管理（章节/试看/视频/学生进度）  
├── common/ # 统一返回、异常、工具  
└── config/ # 全局配置

text

每个业务模块内部严格遵循：

controller → service → mapper

text

- **Controller**：只做参数校验（JSR-383 `@Validated`）和路由，**禁止业务逻辑，禁止直接依赖 Mapper**。

- **Service**：业务判断、事务声明、模块间调用都在这里。**返回 DTO/VO，不返回 Entity**。

- **Mapper**：只做数据访问。MyBatis-Plus 能覆盖的 CRUD 不写 XML；复杂查询落回 XML。

- **模块之间**：通过 `Service` 接口调用，**禁止跨模块直接注入对方的 Mapper 或 Entity**。

- **命名（自 `learning` 模块起）**：新增模块 Service 统一「接口 + 实现」分离——接口 `<模块名>Service`，实现 **`<模块名>ServiceImpl`（模块名 + Impl）**，如 `LearningService` / `LearningServiceImpl`；Controller 为 `<模块名>Controller`；跨模块 API 放 `<module>/api/`。存量模块不强制重命名，但**新增类必须遵守**。

- **学习模块边界（M1.7/M1.8）**：`learning` 只经 `course/api`（`CourseQueryApi`/`CourseContentApi`/`CourseStatsApi`）与 `order/api`（`OrderAccessApi`）获取课程/章节/文档与支付状态；**禁止跨模块 JOIN**。学习链路**不调用 `ai-service`/推荐**：学习行为在同一事务内写 `learning_signals`（outbox），事务提交后异步聚合画像；推荐（M3）只读画像（`LearningProfileApi`）。教师侧学习管理约定：章节/课时为单层模型（D-L-12），软删除保留学习进度、完成状态不回退；公开文档仅免费试看、全量文档必须经 learning 权益校验（D-L-15）。
  
  ### 3.2 `ai-service`（独立部署，无状态）

src/main/java/com/campuslearn/ai/  
├── chat/ # 答疑编排：检索 → 组装 prompt → 调用模型 → 引用返回  
├── rag/ # 知识库检索、pgvector 查询、重排  
├── recommend/ # 推荐重排与解释（不进入主推荐链路）  
├── fallback/ # 超时/低置信度降级：FAQ / 热门课程  
└── config/ # DashScope、pgvector、Resilience4j 配置

text

- `ai-service` **不包含用户/课程/订单的业务主数据**。需要业务数据时，通过业务单体暴露的内部接口获取，不直接连业务 MySQL。
- 答疑链路必须包含：**检索 → 引用来源 → 置信度判断 → 低置信度兜底**。禁止直接“裸调模型返回文本”充当答疑。
- 推荐链路中 **LLM 只做 Top-5 重排和理由生成**，不进入召回主链路。

---

## 4. 永久红线（Agent 绝对不得触碰）

| 编号     | 禁止                                                | 原因                                   |
| ------ | ------------------------------------------------- | ------------------------------------ |
| RED-01 | 引入 Nacos / Gateway / OpenFeign / Sentinel / Seata | 当前架构不需要全量微服务治理，引入即过度设计               |
| RED-02 | 将业务 MySQL 与 pgvector PostgreSQL 合并到同一实例           | 业务事务与向量检索职责隔离，选型文档已明确                |
| RED-03 | 在 `ai-service` 中直接连业务 MySQL                       | 破坏服务边界，ai-service 不应持有业务主数据          |
| RED-04 | 修改 `order` 模块的唯一索引或下单幂等逻辑而不经人工确认                  | 订单一致性核心，高风险                          |
| RED-05 | 删除或跳过测试（`-DskipTests`）以“让构建通过”                    | 没有验证证据的代码不算完成                        |
| RED-06 | 硬编码密钥 / Token / 数据库密码                             | 一律使用环境变量或 `${SECRET_KEY}` 占位         |
| RED-07 | 在 `synchronized` 块内执行远程调用（DashScope、HTTP、Redis）   | Java 21 虚拟线程下会 pin 住载体线程，破坏 IO 密集型优势 |

---

## 5. 关键编码纪律

### 5.1 事务

- `@Transactional` **只能标在 public 方法上**，且必须能通过 Spring 代理调用（禁止 `this.xxx()` 自调用带事务的方法）。

- **跨服务 / RPC 调用不得放在事务内**。`ai-service` 调用一律在事务提交后触发。

- 同类内部调用需要事务时，拆到另一个 Bean，或通过注入的代理调用。
  
  ### 5.2 数据访问（MyBatis-Plus）

- **禁止在循环中逐条调用 `selectById`**。批量场景使用 `selectBatchIds` 或 XML 联表。

- 分页查询必须有上限，**禁止无 `limit` 的 `selectList` 直接返回前端**。

- 新增或修改的查询，交付时**必须附 `EXPLAIN` 结果**（Agent 在验证记录中输出）。
  
  ### 5.3 异常与日志

- 业务异常统一抛 `BizException(code, msg)`，**禁止用 `RuntimeException` 传递业务语义**。

- **禁止 `catch (Exception e) {}` 空吞**；捕获后必须记录或转换。

- 手机号、身份证、邮箱等敏感字段日志必须脱敏。

- 每个请求链路带 `traceId`（MDC），`ai-service` 调用日志中必须包含 traceId 以便串联。
  
  ### 5.4 虚拟线程

- Java 21 虚拟线程用于 IO 密集型路径（答疑、远程调用）。

- 虚拟线程上的临界区使用 `ReentrantLock`，**禁止用 `synchronized` 包裹阻塞调用**（见 RED-07）。
  
  ### 5.5 对象与依赖

- Entity 与 DTO/VO 严格分离。**Controller 返回值必须是 DTO/VO，禁止 Entity 直接出 Controller**。

- 对象转换使用 MapStruct，**禁止 `BeanUtils.copyProperties`**。

- Lombok 生成 getter/setter，**禁止手写**。

- 一律使用 `jakarta.*`，**禁止 `javax.servlet` / `javax.validation`**。

### 5.6 学习模块：进度幂等与画像（M1.7）

- **进度幂等**：学习进度更新必须用「`user_id + chapter_id` 唯一索引 + 服务端单调合并」实现幂等——百分比只增不减、状态单向前进、播放位置后写覆盖（LWW）；**禁止**用客户端 `version` 覆盖或允许回退；重复/乱序上报不得报错，返回合并后的最新状态。
- **完成状态**：章节完成、课程完成**只能由服务端推导**（章节 100% → 完成；全部章节完成 → 课程完成），完成后为历史事实、不可回退；客户端不得直接写 `COMPLETED`。
- **写放大**：学习进度是高频写；客户端心跳 + 服务端合并落库（默认 ≥30s 或进度/状态变化才写），并配置限流（契约 §1.7）；**禁止每次心跳都写库**。
- **画像与推荐边界**：学习记录/画像信号必须与学习写操作在**同一事务**内落库（`learning_signals` 本地 outbox）；画像聚合在**事务提交后异步**执行，失败可重放，不回滚学习主链路；**禁止在学习事务内调用推荐或 `ai-service`**。
- **数据与缓存**：学习数据是个人强一致数据，默认不走缓存；如需缓存必须在契约登记失效策略。学习记录只增不删（用户注销后的合规策略在 M4 处理）。

---

## 6. AI 服务专项规则

### 6.1 RAG 答疑

- 每次答疑**必须返回引用来源**（课程文档 ID / chunk 位置）。无引用的回答视为不合格。

- 检索结果相似度低于阈值时，**不得强行让模型生成**。走兜底：返回 FAQ 列表或“未找到可靠内容，建议联系教师”。

- **低置信度短时缓存**（Redis）：同一低质量 query 在短时间内重复到达时，直接返回缓存兜底，避免反复打爆 `ai-service`。
  
  ### 6.2 模型调用与降级

- DashScope 调用**必须配置超时 + Resilience4j 熔断/限流**。超时默认 ≤ 业务可接受阈值，熔断后降级到本地 Ollama 简化回答或 FAQ。

- **降级路径必须实际可执行**，不能只写一个空的 fallback 方法。Agent 在测试中需要验证：模拟 DashScope 超时 → 熔断 → 返回 FAQ，整条链路可走通。

- `qwen-plus` 用于成本敏感或低风险场景，`qwen-max` 用于高质量答疑；**切换模型必须通过配置项，禁止硬编码模型名在业务代码中**。
  
  ### 6.3 推荐

- 冷启动阶段：规则 / 标签匹配 + 同专业热门回退。**禁止在没有行为数据时强行上 CF 或 embedding 模型**。

- LLM 只做 Top-5 重排和解释生成，**不进入召回主链路**，**不阻塞推荐主响应**（异步或超时独立控制）。

- **学习行为是推荐的重要信号（M1.7/M3）**：`learning` 模块写画像（最近学习课程 / 标签权重 / 累计时长），推荐只通过 `LearningProfileApi` **只读**画像做召回；**禁止学习主链路同步调用推荐或 `ai-service`**；LLM 仍只做重排解释（REC-03）。

---

## 7. 验证命令（交付前必须实际运行，输出作为证据）

```bash

# 1. 编译

./mvnw clean compile

# 2. 单元测试

./mvnw test

# 3. 集成测试（Testcontainers 启动 MySQL / PostgreSQL）

./mvnw verify

# 4. 业务单体全量构建

./mvnw clean package

# 5. ai-service 独立构建与测试

cd ai-service && ./mvnw clean verify

**“测试通过”必须附命令回显，不接受 Agent 自述。** 跳过或禁用测试（`-DskipTests`）视为 RED-05。

* * *

8. 提交与审查规则

----------

* Commit message：祈使句，首行 ≤ 50 字符，正文说明 what 和 why，不解释 how。

* 提交信息**禁止**添加工具/模型标识前缀（如方括号标签），提交只描述变更本身。

* **按模块提交**：单个 commit 只包含一个模块（或一类文档）的变更，不混提。

* **新增 public 方法必须有对应单测**；涉及事务、并发、SQL、AI 降级的改动必须有集成测试。

* 学习进度幂等/完成推导/画像 outbox 的改动必须有集成测试：重复与乱序上报、并发完成、未开通 3003、outbox 重放不重复计数。

* 新增或修改查询的 PR 必须贴 `EXPLAIN` 结果。

* **写代码的 Agent 不得审查自己的代码**；审查必须在独立上下文中进行。

* 审查重点（按顺序）：事务边界 → 模块边界 → N+1 / 索引 → AI 降级链路是否可执行 → 敏感信息 → 测试覆盖。

* * *

9. 不做什么（Non-goals，防止范围蔓延）

-------------------------

* 不拆分全量微服务。

* 不引入 Nacos / Gateway / OpenFeign / Sentinel / Seata。

* 不引入 Milvus / Qdrant（当前阶段 pgvector 足够）。

* 不自己训练/微调模型（Prompt 工程 + RAG 优先）。

* 不在无行为数据时上协同过滤或复杂推荐模型。

* 不把 RocketMQ / Prometheus / 完整链路追踪作为起步强依赖（按剩余时间取舍）。

* 不引入 MQ / ES 承载学习记录与画像（MySQL 同库 outbox + 异步聚合已足够）。

* 不在学习链路同步调用 AI/推荐。

* * *

10. 遇到不确定时

----------

1. 先查本文件和技术选型文档 `TECH_STACK.md`。

2. 若仍不确定，**停下来问，不要猜**。猜测版本、猜测接口、猜测配置的代价远高于一次确认。

3. 任何涉及 RED-01 至 RED-07 的改动，必须人工审批后才能执行。

text

---


