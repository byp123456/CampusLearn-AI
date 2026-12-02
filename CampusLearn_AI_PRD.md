# CampusLearn AI 需求规格说明书 v1.1

> 依据《AGENTS.md》《TECH_STACK.md》生成；面向校招项目 / 毕业设计 / 原型到小规模上线。  
> 本文档同时是产品 PRD 与工程需求基线：功能可验收、架构红线可检查、AI 质量可评测。  
> v1.1（2026-12-02）：回填 M1.6/M1.7/M1.8 已交付需求（资料/角色/文件、学习模块、教师学习管理），保持 M2–M4 需求不变。

---

## 0. 文档信息

| 项 | 内容 |
|---|---|
| 项目代号 | CampusLearn AI |
| 文档版本 | v1.1（2026-12-02 修订：回填 M1.6/M1.7/M1.8 已交付需求） |
| 生成日期 | 2026-11-30（v1.0）；2026-12-02（v1.1 增量回填） |
| 参考输入 | `/mnt/agents/upload/AGENTS.md`、`/mnt/agents/upload/TECH_STACK.md`、`docs/spec/M1.6/M1.7/M1.8`、`Implements.md` v1.3 |
| 架构基线 | 模式 B：模块化单体 + 独立 `ai-service`，不做全量微服务 |
| 技术基线 | Java 21 LTS、Spring Boot 3.3.x、MyBatis-Plus 3.5.x、MySQL 8.0、Redis 7.x、Spring AI Alibaba、DashScope qwen-max/qwen-plus、PostgreSQL + pgvector、Resilience4j 2.x |
| 验证基线 | `./mvnw clean compile`、 `./mvnw test`、 `./mvnw verify`、 `./mvnw clean package`、 `cd ai-service && ./mvnw clean verify`；禁止 `-DskipTests` |

---

## 1. 背景与问题陈述

市场类似在线教育/校园平台通常具备：统一身份、课程目录、报名/订单、学习资源、搜索/答疑、推荐、运营后台。本项目要在用户/课程/订单闭环之上，增加“不是套壳”的 AI 能力：

1. **答疑质量不可控**：通用大模型容易编造课程细节，必须 RAG 检索、引用来源、置信度判断与低置信兜底。
2. **推荐需要可解释**：冷启动没有行为数据，先用规则/标签/热门回退；LLM 只做 Top-5 重排与解释，不进入召回主链路。
3. **AI 服务故障必须隔离**：业务调用 `ai-service` 必须有超时、熔断、限流、可执行降级路径，不能让模型延迟拖垮主站。
4. **工程克制**：校招/毕设阶段避免全量 Spring Cloud Alibaba、Seata、Milvus、复杂推荐训练等过度设计；每个组件都要有“不选另一个”的理由。

---

## 2. 目标与成功指标

> 指标为项目目标与验收口径；涉及外部市场数据时不作承诺，以可观测系统实测为准。

| 类别 | 目标 | 指标/口径 | 优先级 |
|---|---|---|---|
| 业务闭环 | 用户可注册/登录，浏览课程，创建并支付/取消订单，看到订单状态流转 | 核心链路 E2E 通过；重复下单被唯一索引/幂等拦截 | P0 |
| 学习闭环 | 选课/购课后可学习；章节进度幂等推进；学习记录可追溯；完成状态准确 | 重复/乱序上报进度不倒退；完成状态服务端推导且不可逆；学习行为画像可回溯 | P0 |
| 教学内容闭环 | 教师可管理章节/课时、免费试看、课时视频，并查看学生学习进度与课程销量 | 章节 CRUD/排序/软删 `force` 生效；试看权限隔离；学生进度/销量仅教师本人/运营/管理员可见 | P0 |
| AI 答疑可信 | 答疑必须返回课程文档引用；低置信走兜底 | 评测集引用命中率 ≥ 90%；低置信 query 不强行生成；兜底链路可演示 | P0 |
| AI 可用性 | DashScope 超时/熔断时业务不崩 | 模拟超时 → 熔断 → FAQ/本地简化回答/热门课程，链路全通；有命令与测试回显 | P0 |
| 推荐可解释 | 新用户可得到同专业热门；有行为后规则/相似课程可解释；LLM 不阻塞主推荐 | 推荐主响应不依赖 LLM 成功；解释文本标注“由 AI 生成，仅供学习参考” | P1 |
| 工程可维护 | 模块边界清晰，事务边界正确，无 N+1，新增查询附 EXPLAIN | 审查按：事务边界 → 模块边界 → N+1/索引 → AI 降级 → 敏感信息 → 测试覆盖 | P0 |
| 性能基线 | 业务页面与答疑在原型规模可接受 | 单机/容器原型目标：普通列表 P95 < 300ms；答疑首 token P95 < 3s（DashScope 正常）；熔断兜底 P95 < 800ms；具体以实测压测报告修正 | P1 |

---

## 3. 角色与使用场景

| 角色 | 诉求 | 典型场景 |
|---|---|---|
| 学生/学习者 | 找课、买课、问课程问题、获得解释性推荐 | 注册选专业/兴趣 → 看课程详情 → 下单 → 学习页提问 → 看引用来源与推荐 |
| 教师/运营 | 维护课程内容与知识库，观察学习与答疑质量 | 维护章节/课时/视频/试看 → 查看学生学习进度与销量 → 上传课程文档（M2 入库）→ 查看低置信问题并补充材料 |
| 管理员 | 用户、订单、课程上下架、敏感操作审计 | 课程上下架、订单退款审核、查看 traceId 串联日志 |
| 系统/AI 服务 | 稳定运行、故障隔离、可降级、可观测 | DashScope 超时自动熔断；Redis 缓存低置信问题；Actuator/日志暴露健康状态 |

---

## 4. 范围

### 4.1 In Scope（本期必须）

- Web 管理端/学习端后端 API；小程序/前端如存在，仅通过同一 API 接入。
- 业务单体模块：`user`、`course`、`order`、`learning`、`common`、`config`；模块间 Java Service 接口调用。
- 学习模块（M1.7，2026-12-01 新增）：选课/开通、章节进度（幂等）、学习记录、完成状态、学习行为画像（供 M3 推荐读取）；契约见 `Implements.md` §19，规格见 `docs/spec/M1.7-learning.md`。
- 教师学习管理（M1.8，2026-12-02 新增）：章节/课时 CRUD、排序、软删除 `force`、免费试看、课时视频、学生学习进度（只读）、课程销量统计、学习人数校准；规格见 `docs/spec/M1.8-teacher-learning.md`。
- 资料/角色/文件（M1.6，2026-12-01 交付）：个人信息页扩展（用户名/邮箱/密码/头像，敏感修改需当前密码、改密吊销会话）、ADMIN 角色变更、OSS 文件上传（头像/封面/文档/视频）、课程预览文档。
- `ai-service`：`chat` 答疑编排、`rag` 检索、`recommend` 重排解释、`fallback` 降级、`config`。
- MySQL 业务数据、Redis 缓存/会话/低置信短时缓存、独立 PostgreSQL + pgvector 向量库。
- DashScope qwen-max/qwen-plus；可配置切换；可选 Ollama 本地兜底。
- Resilience4j：业务调用 `ai-service`、ai-service 调用 DashScope 的超时/熔断/限流/降级。
- 最小可观测：`traceId` MDC、关键日志、Actuator health/metrics；Micrometer/Zipkin/Prometheus 为可选项，不作为 P0。

### 4.2 Out of Scope / Non-goals（本期明确不做）

- 不拆分全量微服务；不引入 Nacos、Gateway、OpenFeign、Sentinel、Seata。
- 不把业务 MySQL 与 pgvector PostgreSQL 合并到同一实例。
- 不在 `ai-service` 直接连接业务 MySQL；业务数据经业务单体内部接口获取。
- 不引入 Milvus/Qdrant；不上自己训练/微调模型；不在无行为数据时强行上 CF/embedding 复杂模型。
- RocketMQ、完整链路追踪、Prometheus 告警不作为起步强依赖；如时间不足，用同步调用 + 降级 + 可解释设计表达取舍。
- 学习模块不做：直播/作业/考试/证书/打卡、视频 DRM 与强反作弊、学习数据后台删除。
- 教师答疑管理（提问/回答/FAQ/转 AI）与课程审核状态机归 M2；退款后学习权回收（D-L-01）为 P1 演进项。

### 4.3 模块总览与设计点（面试叙事统一口径）

| 模块 | 核心功能 | 关键设计点（面试可讲） | 与 AI 的关系 |
| --- | --- | --- | --- |
| 用户 `user` | 注册/登录、资料、角色权限、冻结/注销；资料扩展（用户名/邮箱/密码/头像） | Redis 会话即时吊销；脱敏 VO；RBAC；乐观锁；敏感修改需当前密码 | 专业/兴趣标签 → 推荐冷启动信号 |
| 课程 `course` | 目录/详情/CRUD/上下架/预览文档/**章节课时、免费试看、课时视频** | 分页守门；乐观锁；cache-aside；上下架可见性；软删除保留学习进度 | 课程标签/难度 → 推荐候选与答疑检索范围 |
| 订单 `order` | 下单/支付回调/取消/退款/我的订单/**课程销量统计** | `Idempotency-Key` + 唯一索引双保险；状态机；事务边界；支付成功自动开通学习 | 已购关系 → 学习权与答疑课程范围 |
| **学习 `learning`** | **选课/购课后学习、章节进度、学习记录、完成状态；教师端学生学习进度** | **学习进度幂等更新（唯一索引 + 单调合并）；进度与课程章节关联；学习行为是推荐的重要信号** | **学习行为写入画像（本地 outbox + 异步聚合），供 M3 推荐只读使用；学习链路不依赖 AI** |
| 文件/内容 `file` | 头像/封面/文档/视频上传；OSS 公共读直链 | 类型 + 大小 + magic number 校验；UUID 命名 | 课程文档/视频 → M2 RAG 知识库素材 |
| AI 答疑 `chat` | 检索 → 组装 prompt → 引用返回；低置信兜底 | 引用强制；阈值兜底；Resilience4j 超时熔断可执行 | 核心 AI 能力，不拖垮业务 |
| 知识库 `rag` | 文档入库/检索/删除同步 | 幂等入库；独立 pgvector；下架同步 SLO | 答疑检索与 embedding |
| 推荐 `recommend` | 冷启动规则/相似课程/LLM 重排解释 | 规则召回可解释；LLM 不入召回主链路、不阻塞主响应 | LLM 仅 Top-5 重排与解释（REC-03） |
| 运营后台 `admin` | 用户/订单/课程管理、审计、FAQ/质量台 | 二次确认 + 审计；最小权限 | 低置信 query 运营闭环、FAQ 兜底 |

---

## 5. 总体约束（需求与验收共用）

1. **分层**：`controller → service → mapper`；Controller 仅校验与路由，不直接依赖 Mapper；Service 返回 DTO/VO，不返回 Entity；Entity 不出 Controller。
2. **事务**：`@Transactional` 仅 public 且经 Spring 代理；禁止 `this.xxx()` 自调用带事务方法；禁止跨服务/RPC/AI 调用在事务内；需要时在事务提交后触发。
3. **数据访问**：禁止循环 `selectById`，批量用 `selectBatchIds`/XML 联表；分页必须上限；新增/修改查询交付附 `EXPLAIN`。
4. **异常日志**：业务异常统一 `BizException(code,msg)`；禁止空吞异常；敏感字段脱敏；全链路 `traceId`。
5. **并发/虚拟线程**：IO 密集路径用虚拟线程友好写法；临界区用 `ReentrantLock`；禁止在 `synchronized` 内执行 DashScope/HTTP/Redis 等远程调用。
6. **依赖规范**：`jakarta.*`；MapStruct 做转换，禁止 `BeanUtils.copyProperties`；Lombok 生成 getter/setter；密钥走环境变量或 `${SECRET_KEY}`。
7. **版本锁定**：未经确认不得修改 `pom.xml` parent、JDK 21、Spring Boot 3.3.x、MyBatis-Plus 3.5.x、MySQL 8.0、Redis 7.x、Spring AI Alibaba 兼容版本、Resilience4j 2.x。

---

## 6. 功能需求

### 6.1 用户模块 FE-USER

| 编号 | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| USER-01 | 注册/登录/退出，支持密码登录；会话可由 Redis 管理 | P0 | Given 未登录用户提交合法注册信息，When 注册成功，Then 返回脱敏用户 DTO；重复用户名/邮箱返回统一 BizException；日志不出现明文密码。 |
| USER-02 | 用户资料：昵称、头像、角色、专业/兴趣标签 | P0 | Controller 入参 JSR-303 校验；返回 VO 不含密码哈希/盐/身份证/手机号全量；更新接口幂等。 |
| USER-03 | 权限最小化：学生、教师/运营、管理员 | P0 | 管理端接口必须鉴权；未授权返回 401/403；越权访问课程/订单他人数据被拒绝。 |
| USER-04 | 用户注销/冻结（管理端） | P1 | 冻结用户不能登录/下单；操作记录审计日志含 traceId 与操作者。 |

### 6.2 课程模块 FE-COURSE

| 编号 | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| COURSE-01 | 课程目录：分页、筛选（分类/专业/标签/难度/价格）、排序 | P0 | 分页带最大 pageSize 限制；无 limit 的全量 `selectList` 禁止暴露；热门课程可走 Redis，失效策略明确。 |
| COURSE-02 | 课程详情：基础信息、教师信息、章节/文档摘要、上下架状态 | P0 | 未上架课程仅管理员/教师可见；返回 VO 不含内部字段；详情访问可埋点（不落库也可日志）。 |
| COURSE-03 | 课程与知识库绑定 | P0 | 一门课程可关联 N 个文档 chunk；下架课程默认不参与答疑检索，除非运营显式允许。 |
| COURSE-04 | 课程 CRUD（教师/运营） | P0 | 新增/修改走 Service 事务；删除仅软下架；重要操作审计。 |

### 6.3 订单模块 FE-ORDER

| 编号 | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| ORDER-01 | 创建订单：用户 + 课程快照 + 金额 + 状态机 | P0 | 同一 `user_id + course_id` 未完成订单唯一约束生效；重复提交/网络重试不重复扣费/不重复生成有效订单；状态只按允许流转。 |
| ORDER-02 | 下单幂等与事务边界 | P0 | Service 方法 public + Spring 代理；扣减/占用与订单创建同事务；事务内不调用 AI/远程推荐；Redis 防重令牌与 DB 唯一索引双保险。 |
| ORDER-03 | 支付回调/取消/退款（原型可用模拟支付） | P0 | 回调验签与幂等；重复回调不重复变更；退款必须二次确认并留审计；任何唯一索引/幂等逻辑变更须人工审批（红线）。 |
| ORDER-04 | 我的订单/订单详情 | P0 | 仅本人或管理员可见；分页上限；金额分/元口径统一，前端展示由 VO 格式化。 |

### 6.4 AI 答疑 FE-AI-CHAT

| 编号 | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| AI-01 | 答疑编排固定为：检索 → 组装 prompt → 调用模型 → 引用返回 | P0 | 未检索直接生成视为缺陷；响应包含 answer、citations（document_id/chunk_id/相似度）、confidence、fallback 标记。 |
| AI-02 | 引用来源强制返回 | P0 | 无 citation 的回答不合格；前端/接口可展示“来源课程文档”；评测集中引用命中率 ≥ 90%。 |
| AI-03 | 置信度阈值与低置信兜底 | P0 | 相似度低于阈值时不让模型硬答；返回 FAQ 列表或“未找到可靠内容，建议联系教师”；同 query 短时可走 Redis 低置信缓存。 |
| AI-04 | DashScope 调用韧性 | P0 | 必须配置超时 + Resilience4j 熔断/限流；超时默认不超过业务可接受阈值；熔断后走可执行降级：本地 Ollama 简化回答或 FAQ。 |
| AI-05 | 降级路径真实可执行 | P0 | 集成测试模拟 DashScope 超时/5xx → 触发熔断 → 返回 FAQ/简化回答；测试不 mock 掉 Resilience4j 核心行为。 |
| AI-06 | 模型可配置切换 | P0 | qwen-max/qwen-plus 通过配置项切换；业务代码禁止硬编码模型名；成本敏感场景可默认 qwen-plus。 |
| AI-07 | 流式输出（可选） | P1 | 如实现 SSE/stream，必须处理客户端断连、超时与完整 citation 最终帧。 |

### 6.5 知识库/RAG FE-AI-RAG

| 编号 | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-01 | 文档入库：上传 → 解析 → 切分 → embedding → pgvector 落库 | P0 | 教师/运营可触发入库；同一文档重入可幂等覆盖或版本化；chunk 元数据含 course_id/document_id/chunk_no。 |
| RAG-02 | 向量检索与过滤 | P0 | 检索按 course/上架状态过滤；`hnsw.ef_search` 可配置；返回 Top-K 与相似度；独立 PG 实例，不连业务 MySQL。 |
| RAG-03 | 重排（可选起步） | P1 | 如加重排，必须可关闭；开启时记录重排前后分数与耗时；默认阈值可配置。 |
| RAG-04 | 删除/下架同步 | P0 | 课程下架或文档删除后，检索不可返回失效 chunk；有测试验证过滤条件。 |

### 6.6 推荐 FE-REC

| 编号 | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| REC-01 | 冷启动推荐 | P0 | 无行为数据时：专业/兴趣标签匹配 + 同专业热门回退；推荐理由规则可解释。 |
| REC-02 | 有行为后相似课程 | P1 | 可用课程 embedding 余弦相似或 Item-CF；必须能输出“为什么推荐”的证据字段；不阻塞主响应。 |
| REC-03 | LLM 仅 Top-5 重排与解释 | P1 | 召回主链路不依赖 LLM；LLM 失败/超时仅丢失解释，不返回空推荐；解释文本明确 AI 生成属性。 |
| REC-04 | 评估口径 | P1 | 埋点支持点击率/曝光；保留 NDCG@K 计算输入；项目答辩可解释“现阶段为什么不上复杂模型”。 |

### 6.7 管理与运营 FE-ADMIN

| 编号 | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| ADMIN-01 | 课程/订单/用户管理基础后台 API | P0 | 全部鉴权；敏感操作二次确认；所有写操作有审计日志。 |
| ADMIN-02 | AI 质量运营台（最小） | P1 | 可查看低置信 query、无引用回答、降级次数、DashScope 失败/熔断状态；支持将 query 标记进 FAQ。 |
| ADMIN-03 | FAQ 维护 | P1 | FAQ 可作为低置信兜底与人工补充材料；FAQ 变更生效不需重启。 |

### 6.8 集成与降级矩阵 FE-INT

| 调用方 | 被调方 | 超时/熔断/限流 | 降级动作 | 验收 |
|---|---|---|---|---|
| 业务单体 | `ai-service` 答疑 | Resilience4j `@TimeLimiter/@CircuitBreaker/@RateLimiter` 可配置 | 返回 FAQ/“AI 繁忙”/热门课程；不抛裸异常到前端 | P0，集成测试验证 |
| 业务单体 | `ai-service` 推荐重排 | 独立超时；不阻塞推荐主响应 | 返回规则召回结果，仅解释缺失 | P1 |
| `ai-service` | DashScope | 超时 ≤ 阈值；熔断/限流 | Ollama 简化回答或 FAQ | P0 |
| `ai-service` | pgvector | 超时/重试有限 | 检索失败不硬答，走兜底 | P0 |

### 6.9 学习模块 FE-LEARN（M1.7，2026-12-01 新增）

> 编号追加为 6.9 以保持既有 6.1–6.8 引用稳定；契约见 `Implements.md` §19，阶段规格见 `docs/spec/M1.7-learning.md`。

| 编号 | 需求 | 优先级 | 验收标准 |
| --- | --- | --- | --- |
| LEARN-01 | 选课/开通学习：付费课程以「已支付订单」为学习权来源，免费课程可直接选课 | P0 | 已支付/免费可开通；未支付或非免费 → 403/3003；重复/并发只产生 1 行学习档案；已购但下架允许开通 |
| LEARN-02 | 章节进度：进度粒度到课程章节；服务端幂等更新 | P0 | `user_id+chapter_id` 唯一索引 + 单调合并；重复/乱序上报只前进不后退；写放大受控；与 `course_chapters` 关联 |
| LEARN-03 | 学习记录：开始/推进/完成 + 时长/位置，可追溯 | P0 | 分页可查；`eventId` 去重；学习记录是推荐信号的事实来源 |
| LEARN-04 | 完成状态：章节 100% → 完成，全部章节完成 → 课程完成 | P0 | 完成只能由服务端推导；并发只计一次；完成后不可回退，新增章节不重置已完成者 |
| LEARN-05 | 我的学习/学习详情：列表、逐章进度、最近章节、继续学习 | P0 | 仅本人；分页/状态筛选；批量查询无 N+1；未开通 3003 |
| LEARN-06 | 学习行为画像：最近学习课程/标签权重/累计时长，供推荐读取 | P0 | 同事务写 outbox + 事务后异步聚合；失败可重放且不重复计数；学习链路不调用 AI/推荐 |
| LEARN-07 | 教师/运营课程学习概览：学习人数、完成率、平均进度 | P1 | 教师仅本人课程；聚合查询命中索引 |
| LEARN-08 | 退款后学习权回收 | P1（演进） | 由订单退款事件触发学习档案暂停；本期显式登记为已知缺口（D-L-01） |

### 6.10 已交付增量需求（M1.6 / M1.8，2026-12-02 回填）

> 以下需求已实现（M1.6 于 2026-12-01 发布；M1.8 代码/前端/E2E 完成、待门禁），此处回填以保持 PRD 与实现一致；契约见 `Implements.md` v1.3。编号沿用 `USER/COURSE/ORDER/LEARN` 域，括号内为阶段 Spec 内部编号。

| 编号 | 需求 | 优先级 | 验收标准 |
| --- | --- | --- | --- |
| USER-05 | 个人信息页扩展（M1.6 F14）：用户名/邮箱/密码/头像/专业/兴趣标签；敏感修改需当前密码；改密吊销全部会话 | P0 | 当前密码错误 401/2001；重复用户名/邮箱 4001；改密后旧 token 401 |
| USER-06 | 角色权限管理（M1.6 F15）：ADMIN 修改用户角色，禁止改自己，变更吊销会话 + 审计 | P0 | 非 ADMIN 403/2002；改自己 403；目标用户旧 token 失效；审计 `USER_ROLE_CHANGE` |
| FILE-01 | 文件上传（M1.6 F16）：头像/课程封面/课程文档/课时视频；OSS 公开读 HTTPS；类型+大小+魔数校验 | P0 | 超限/类型不符 → 400/1001；KEY 形如 `yy/MM/dd/<uuid>.<ext>`；凭据仅环境变量（RED-06） |
| COURSE-05 | 课程预览文档与免费试看（M1.6 F17）：教师本人/运营/管理员上传删除；游客/未开通仅试看，已开通看全量 | P0 | 公开列表仅 `freePreview`；全量文档经 learning 权益接口（LEARN-10）；越权 2002 |
| COURSE-06 | 章节/课时管理（M1.8）：教师本人/运营/管理员 CRUD、排序、软删除、免费试看、课时视频 | P0 | 单层章节模型；有学习者删除未 `force` → 422/5001；学习进度保留、完成不回退 |
| ORDER-05 | 课程销售统计（M1.8）：已支付订单数/金额/退款数；教师仅本人课程 | P0 | 教师越权 2002；金额单位为分；`student_count` 与学习档案数一致 |
| LEARN-09 | 教师端学生学习进度（M1.8）：只读分页/状态筛选/昵称；教师本人/运营/管理员 | P1 | 学生访问 403/2002；分页正确；无 N+1 |
| LEARN-10 | 学习全量文档（M1.8）：已开通学生可见全部课程文档（含非试看） | P0 | 未开通 3003；与公开试看列表互补 |

## 7. 非功能需求

| 类别 | 要求 | 验收 |
|---|---|---|
| 性能 | 普通读接口 P95 < 300ms（原型规模）；答疑首 token 目标 P95 < 3s；熔断兜底 P95 < 800ms | 提供压测/采样报告；指标口径写明并发、数据量、环境 |
| 可用性 | AI 故障不影响登录/课程/订单主链路 | 故障演练：关闭 DashScope 后主站核心 API 仍可用 |
| 安全 | 鉴权、参数校验、SQL 注入防护、密钥不入库不入日志、敏感字段脱敏 | 依赖扫描/日志抽查/越权测试 |
| 隐私合规 | 手机号/邮箱/身份证等最小化展示与脱敏；答疑内容不默认进入公开语料 | 日志与 DTO 抽查；配置项关闭训练用途表达 |
| 事务一致 | 本地事务 + 唯一索引优先；跨服务最终一致可解释 | 事务边界审查；重复下单/回调幂等测试 |
| 可观测 | traceId 贯穿业务与 ai-service；关键日志含降级原因/熔断状态/模型名配置引用 | 检索日志可按 traceId 串联一次答疑 |
| 可测试 | Testcontainers 真实 MySQL/PG/Redis；禁止 H2 模拟；新增 public 方法有单测；AI 降级有集成测试 | 第 12 节命令全部实际运行并回显 |
| 兼容 | Java 21、Spring Boot 3.3.x、`jakarta.*`；不使用 `javax.servlet/javax.validation` | 编译与依赖扫描 |
| 容量 | 原型数据量：课程百级、订单万级、知识库 chunk 十万级以内；向量检索 P99 目标 10–40ms 可调参复测 | 说明容量假设；超出后按演进路径评估 Qdrant |

---

## 8. 数据需求概要（关键不变量，非完整 DDL）

| 域 | 关键表/集合 | 关键约束/索引 | 备注 |
|---|---|---|---|
| 用户 | `users`（含 password_changed_at）、用户标签/角色 | username/email 唯一；手机号加密或脱敏存储 | 密码哈希不可逆；日志脱敏 |
| 课程 | `courses`、`course_chapters`（`video_url`/`free_preview`/`deleted`）、`course_documents`（`free_preview`） | 上架状态索引；分类/专业/标签联合查询索引；章节排序索引 | 详情/列表分页上限；章节软删除保留学习进度 |
| 订单 | `orders`（含生成列 `active_flag`）、`payments`、`refunds` | `user_id + course_id + 未完成状态` 唯一或等价幂等约束；订单号唯一；状态机索引 | 唯一索引/幂等变更人工审批 |
| 学习 | `learning_enrollments`、`learning_chapter_progress`、`learning_records`、`learning_signals`、`user_learning_profiles` | `user_id+course_id`、`user_id+chapter_id`、`event_id` 唯一；进度单调；outbox 游标 | 进度幂等；画像异步；只存学习衍生数据 |
| 文件 | `files` | `file_key` 唯一；bizType/上传者；OSS 公共读 | 类型/大小魔数校验；引用方为课程文档/章节视频/头像 |
| 会话/缓存 | Redis key 规范 | TTL 明确；低置信 query 缓存短 TTL；防重令牌一次性 | 不存敏感明文 |
| 向量库 | `document`、`chunk`、`embedding` | `course_id`、上架过滤、`document_id+chunk_no` 唯一；pgvector HNSW | 独立 PostgreSQL，不连业务 MySQL |

> 所有新增/修改 SQL 在 PR 中附 `EXPLAIN`，并标注数据量级、索引命中、rows 估算、是否全表扫描。

---

## 9. 接口需求概要

| 接口域 | 示例 | 关键要求 |
|---|---|---|
| Auth/User | `POST /api/v1/auth/register`、`POST /api/v1/auth/login`、`GET/PUT /api/v1/users/me`、`PATCH /api/v1/admin/users/{id}/role` | 统一返回；脱敏 VO；限流；敏感修改需当前密码；角色变更吊销会话 |
| File | `POST /api/v1/files`（AVATAR/COURSE_COVER/COURSE_DOC/COURSE_VIDEO） | 类型/大小/magic number 校验；OSS 公开读 HTTPS |
| Course | `GET /api/v1/courses`、`GET /api/v1/courses/{id}`、课程/章节/文档 CRUD、`GET .../sales/stats` | 分页上限；未上架访问控制；试看权限；章节软删除 `force` |
| Order | `POST /api/v1/orders`、`POST /api/v1/orders/{id}/cancel`、支付回调 | 幂等键；状态机；回调验签；金额单位明确；所有登录角色可购买（D-L-17） |
| Learning | `POST /api/v1/learning/courses/{id}/enroll`、`PUT .../progress`、`GET .../courses`、`GET .../documents`、`GET /courses/{id}/learning/students` | 进度幂等（唯一索引 + 单调合并）；完成状态服务端推导；学习链路不依赖 AI；字段级见 `Implements.md` §19 |
| AI Chat | `POST /api/ai/chat` 或内部 `ai-service/chat` | 必填 question、course_id 可选、trace_id；响应必含 citations/confidence/fallback |
| RAG Admin | `POST /api/admin/rag/ingest`、`DELETE /api/admin/rag/documents/{id}` | 教师/运营权限；入库幂等；下架同步 |
| Recommend | `GET /api/recommendations?userId=&scene=` | 主响应不依赖 LLM；解释可缺失但推荐不为空 |

统一返回建议：`{code, message, data, traceId}`；错误码与 `BizException` 映射稳定；外部错误不泄露堆栈、密钥、SQL。

---

## 10. AI 质量与评测需求

1. 建立课程答疑评测集：覆盖高频问题、边缘问题、诱导编造问题、课程外问题；每题标注期望引用文档与是否应兜底。
2. 必测指标：引用命中率、无引用率、低置信正确兜底率、DashScope 超时降级成功率、端到端 P95/P99。
3. 禁止用模型自评作为唯一质量证据；需保留检索分数、prompt 版本、模型配置引用、traceId。
4. 每次 prompt/阈值/模型配置变更，需回归评测集并记录差异。

---

## 11. 安全与红线映射

| 红线 | 需求落点 |
|---|---|
| RED-01 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata | 第 4.2 节；集成通过内部 HTTP 客户端 + Resilience4j，不用 Feign |
| RED-02 MySQL 与 pgvector 不合并 | 第 8 节；独立 PG 实例 |
| RED-03 ai-service 不直连业务 MySQL | 业务数据经业务单体接口；ai-service 仅访问自有 PG/Redis/模型 |
| RED-04 订单唯一索引/幂等不擅自改 | ORDER-01/03；变更须人工审批 |
| RED-05 禁 skip tests | 第 12 节；证据不足视为未完成 |
| RED-06 不硬编码密钥 | 配置 `${...}`/环境变量；日志与仓库扫描 |
| RED-07 synchronized 内不做远程调用 | AI-04、非功能并发；虚拟线程路径代码评审必查 |

---

## 12. 交付前验证（必须实际运行）

```bash
./mvnw clean compile
./mvnw test
./mvnw verify                 # Testcontainers 启动 MySQL / PostgreSQL / Redis，禁止 H2 冒充
./mvnw clean package
cd ai-service && ./mvnw clean verify
```

证据要求：

- 命令回显 + 关键测试名 + 通过数量；不接受“自述通过”。
- 新增/修改 SQL 附 `EXPLAIN`。
- AI 降级链路集成测试必须展示：DashScope 超时 → 熔断计数增加 → 返回 FAQ/简化回答 → traceId 可串联。
- 新增 public 方法有单测；事务/并发/SQL/AI 降级改动有集成测试。
- Commit message：祈使句、首行 ≤ 50 字符、说明 what/why；AI 生成 commit 带 `[AI]` 前缀。

---

## 13. 里程碑建议

| 里程碑 | 范围 | 出口标准 |
|---|---|---|
| M0 底座 | 工程骨架、模块边界、统一返回/异常、日志 traceId、CI 命令 | 验证命令全绿；空模块边界符合 AGENTS.md |
| M1 业务闭环 | 用户/课程/订单 P0；支付模拟；幂等与唯一索引 | 重复下单/重复回调被拦截；订单状态机测试通过 |
| M1.5 前端（Web） | 学生端 6 页 + 管理端 4 页；Vue 3 + Vite + Element Plus | 前后端联调通过；type-check/test/build 全绿 |
| M1.6 资料/权限/文件 | 个人信息页、角色管理、OSS 上传、课程预览文档 | 改密吊销会话；上传魔数校验；试看权限隔离 |
| M1.7 学习模块 | 选课/开通、章节进度、学习记录、完成状态、学习行为画像 | 进度重复/乱序幂等；完成状态服务端推导且不可逆；画像异步可回溯；学习链路不依赖 AI |
| M1.8 教师学习管理 | 章节/课时 CRUD、排序、软删除、免费试看、课时视频、学生学习进度、销量统计 | 教师本人课程权限隔离；有学习者删除需 `force`；E2E 通过 |
| M2 AI 答疑可信 | RAG 入库、检索、引用、置信度、低置信缓存、DashScope 韧性；教师答疑/审核状态机 | 评测集引用命中率达标；降级链路演练通过 |
| M3 推荐与运营 | 冷启动推荐、Top-5 重排解释、FAQ/质量台最小版 | LLM 失败不空推荐；低置信 query 可运营处理 |
| M4 硬化答辩 | 压测、EXPLAIN、安全脱敏、故障演练、文档 | 可完整演示“业务不依赖 AI 可用，但 AI 增强体验” |

> M1.5/M1.6/M1.7/M1.8 为 M1 之后的增量里程碑，审批与阶段状态见 `docs/decisions.md`、`docs/01-process.md` §8；M2 起不改变原有范围（M1.8 中的教师答疑/审核状态机归入 M2）。

---

## 14. 风险与决策记录模板

| 风险/决策 | 触发条件 | 应对 | 是否触红线 |
|---|---|---|---|
| DashScope 配额/超时 | 失败率升高、P99 超标 | 熔断 + 限流 + qwen-plus 降本 + FAQ/Ollama 兜底 | 否 |
| pgvector 性能不足 | chunk 规模/召回延迟超目标 | 调 `hnsw.ef_search`、重建索引、过滤下推；仍不足再评估 Qdrant | 演进而非起步 |
| 订单一致性误改 | 有人提议改唯一索引/幂等 | 停止并人工审批；补影响分析与回滚方案 | 是，RED-04 |
| 范围蔓延 | 提议引入注册中心/网关/分布式事务/Milvus | 引用第 4.2 与第 11 节拒绝或转入后续演进 | 多数是，RED-01/02 |
| 契约/文档漂移 | 实现先于契约（如 M1.6/M1.8 先落代码后补文档） | 每阶段 G8 沉淀时回填 `Implements.md`/`docs/openapi/v1.yaml`/PRD/FE Spec，并在下一阶段 G1 前核对（v1.3 已完成一次回填） | 否 |

---

## 15. 开放问题（需确认，不猜）

> v1.1 状态：以下问题已按 `docs/decisions.md` 冻结（D-03 冻结支付/文档格式/Ollama/评测集；D-FE-01 修订前端范围为交付 Web 前端），保留原文作为需求历史。

1. 是否实现真实支付，还是原型仅模拟支付回调？默认建议：M1 用模拟回调，接口预留验签。
2. 前端范围：Web、管理端是否必交？小程序是否仅 API 兼容？默认建议：本期以后端 API 为主。
3. 知识库文档格式：PDF/Word/Markdown/视频字幕？默认建议：Markdown + PDF 文本层优先。
4. 是否引入 Ollama 本地兜底？默认建议：做成可选 profile，不强依赖。
5. 推荐埋点与评测集规模：默认建议先 50–200 条评测问题，埋点只留必需字段。

**冻结结论（2026-12-02 现状）**：支付=模拟回调 + HMAC 验签（D-03）；前端=已交付 Web 学生端+管理端（D-FE-01，M1.5/M1.6/M1.7/M1.8）；小程序仅 API 兼容（未排期）；知识库格式=Markdown + PDF 文本层优先；Ollama=可选 profile；评测集=50–200 条。

---

## 16. 一句话验收原则

**业务闭环可用且不被 AI 拖垮；AI 答疑有检索、有引用、有阈值、有兜底；工程实现克制、可测、可讲清取舍。**
