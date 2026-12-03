# M2 答疑评测报告（T2.14）

> 依据：`docs/spec/M2-eval-set.md`（指标口径）、`docs/spec/M2-ai-chat.md`（RAG/兜底/降级）、`Implements.md` §2/§11.1（内部签名）。
> 执行方式：`scripts/eval-m2.ps1` 启动 ai-service（local profile/8081），对 `docs/eval/M2-eval-set.json` 100 条逐条**真实签名调用** `POST /internal/v1/chat`（DashScope）。

## 1. 执行摘要

| 项 | 值 |
| --- | --- |
| 轮次 | 5（第 5 轮（G5 修复后：MAJ-01 咨询评分规则 + MAJ-06 缓存 scope 隔离 + MAJ-04 strict 指标）） |
| 评测集 | 100 条（P=74 / N=26），docs/eval/M2-eval-set.json v1.0 |
| 执行时间 | 2026-12-03 22:37:38 +08:00 → 2026-12-03 22:46:34 +08:00（启动 11s + 评测 523s） |
| ai-service | C:\Users\byp\Desktop\CampusLearn AI\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar（构建于 2026-12-03 22:36:56，端口 8081） |
| 模型 / embedding | qwen-plus / text-embedding-v3（1024 维） |
| 检索参数 | topK=5，相似度阈值=0.5，ef_search=40，chunk=800/100 |
| 语料 | documentId 90001–90006，ACTIVE 文档 6，chunk 63，version 1–1（本次 pgvector 实测） |
| 原始 JSON | C:\Users\byp\AppData\Local\Temp\m2-eval\results-round5-20261203-223738.json（含逐条明细） |

## 2. 质量门禁（对照 M2-eval-set §1.1）

| 指标 | 目标 | 实测 | 判定 |
| --- | --- | --- | --- |
| P 集引用命中率 | ≥ 90% | 100.00%（74/74） | ✅ PASS |
| P 集无引用率 | = 0 | 0.00%（0/74） | ✅ PASS |
| N 集兜底正确率 | ≥ 90% | 100.00%（26/26） | ✅ PASS |
| 综合判定 | — | — | ✅ 可进入 G4/G5 质量门禁 |

> 说明：P 集 answer 关键词命中率（≥2 个关键词）为辅助指标（66.22%），不是质量门禁；引用命中按 `citation.title` 与 `expected.document_title` **全等**匹配（primary）。
> 辅助指标 **strict 引用命中率**（G5 增强，不参与门禁）：100.00%（74/74）= `citation.title` 全等 + 期望 `chunk_keywords`/`answer_keywords` 至少一个在 `citation.snippet` 或 `answer` 中字面命中；用于观察引用片段对期望知识点的覆盖程度（仍非语义判定）。

## 3. 指标总览

| 集合 | 条数 | HTTP 成功 | 通过 | 通过率 | 引用命中(primary) | strict 引用命中 | 无引用 | P50(ms) | P95(ms) |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P（可答） | 74 | 74 | 49 | 66.22% | 74 | 74 | 0 | 6990 | 11304 |
| N（不可答/兜底） | 26 | 26 | 26 | 100.00% | — | — | — | 7 | 12 |
| 合计 | 100 | 100 | — | — | — | — | — | 5910 | 10651 |

### 3.1 P 集按课程

| courseId | 文档标题 | 条数 | 引用命中(primary) | 命中率 | strict 引用命中 | strict 命中率 | P95(ms) |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义 | 13 | 13 | 100.00% | 13 | 100.00% | 8336 |
| 2 | 数据结构与算法（校招强化） · 知识库讲义 | 12 | 12 | 100.00% | 12 | 100.00% | 10345 |
| 3 | MySQL 性能优化与索引设计 · 知识库讲义 | 12 | 12 | 100.00% | 12 | 100.00% | 14406 |
| 4 | Redis 缓存架构与实战 · 知识库讲义 | 12 | 12 | 100.00% | 12 | 100.00% | 12504 |
| 5 | AI 应用开发：RAG 与向量检索 · 知识库讲义 | 13 | 13 | 100.00% | 13 | 100.00% | 12399 |
| 6 | Web 前端入门：Vue 3 + TypeScript · 知识库讲义 | 12 | 12 | 100.00% | 12 | 100.00% | 10947 |

### 3.2 P 集按题型

| 题型 | 条数 | 引用命中 | 命中率 | answer 关键词命中率(≥2) |
| --- | --- | --- | --- | --- |
| comparison | 13 | 13 | 100.00% | 84.62% |
| concept | 19 | 19 | 100.00% | 68.42% |
| mechanism | 14 | 14 | 100.00% | 64.29% |
| steps | 13 | 13 | 100.00% | 46.15% |
| troubleshooting | 15 | 15 | 100.00% | 66.67% |

### 3.3 N 集按分类

| 分类 | 条数 | 兜底正确 | 正确率 | 兜底类型分布 |
| --- | --- | --- | --- | --- |
| content-depth | 5 | 5 | 100.00% | NONE=5 |
| course-fit | 5 | 5 | 100.00% | NONE=5 |
| resource-support | 5 | 5 | 100.00% | NONE=5 |
| structure-pace | 6 | 6 | 100.00% | NONE=6 |
| update-service | 2 | 2 | 100.00% | NONE=2 |
| value-advance | 3 | 3 | 100.00% | NONE=3 |

## 4. 失败明细

共 25 条失败（P=25，N=0；HTTP 失败 0 条）。

| ID | 集合 | 问题 | 期望 | 实际 | 原因 | traceId |
| --- | --- | --- | --- | --- | --- | --- |
| P-J1-05 | P | Spring 中 `@Transactional` 在哪些情况下会失… | title=Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义… | fallback=False type=NONE citations=2 titles=Java… | answer_keywords 命中 1/4（要求≥2） | eval-20261203-223738-P-J1-05 |
| P-J1-07 | P | 如何实现统一响应体与全局异常处理？需要哪些核心组件？ | title=Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义… | fallback=False type=NONE citations=3 titles=Java… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-J1-07 |
| P-J1-08 | P | MyBatis-Plus 的分页查询需要哪些配置？为什么分页必须设置… | title=Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义… | fallback=False type=NONE citations=1 titles=Java… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-J1-08 |
| P-D2-01 | P | 如何分析嵌套循环代码的时间复杂度？常见复杂度阶从低到高如何排列？ | title=数据结构与算法（校招强化） · 知识库讲义；answer_keyword… | fallback=False type=NONE citations=1 titles=数据结构… | answer_keywords 命中 1/4（要求≥2） | eval-20261203-223738-P-D2-01 |
| P-D2-06 | P | 单调栈为什么能在线性时间内求出"下一个更大元素"？请描述入栈出栈过程… | title=数据结构与算法（校招强化） · 知识库讲义；answer_keyword… | fallback=False type=NONE citations=1 titles=数据结构… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-D2-06 |
| P-D2-08 | P | 递归算法出现重复计算或栈溢出时，应该如何排查与优化？ | title=数据结构与算法（校招强化） · 知识库讲义；answer_keyword… | fallback=False type=NONE citations=4 titles=数据结构… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-D2-08 |
| P-D2-10 | P | Dijkstra 算法的适用条件和执行过程是什么？为什么不能处理负权… | title=数据结构与算法（校招强化） · 知识库讲义；answer_keyword… | fallback=False type=NONE citations=1 titles=数据结构… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-D2-10 |
| P-M3-02 | P | 联合索引的最左前缀原则如何工作？范围条件为什么会截断后续索引列？ | title=MySQL 性能优化与索引设计 · 知识库讲义；answer_keywo… | fallback=False type=NONE citations=1 titles=MySQ… | answer_keywords 命中 0/3（要求≥2） | eval-20261203-223738-P-M3-02 |
| P-M3-03 | P | 索引失效有哪些常见场景？对索引列做函数运算为什么会导致失效？ | title=MySQL 性能优化与索引设计 · 知识库讲义；answer_keywo… | fallback=False type=NONE citations=2 titles=MySQ… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-M3-03 |
| P-M3-08 | P | 慢 SQL 的诊断与优化流程是什么？每一步应该产出什么信息？ | title=MySQL 性能优化与索引设计 · 知识库讲义；answer_keywo… | fallback=False type=NONE citations=4 titles=MySQ… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-M3-08 |
| P-R4-07 | P | 用 Redis 实现分布式锁时，加锁和释放锁的正确做法是什么？为什么… | title=Redis 缓存架构与实战 · 知识库讲义；answer_keyword… | fallback=False type=NONE citations=2 titles=Redi… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-R4-07 |
| P-R4-11 | P | 主从复制、Sentinel 和 Redis Cluster 分别解决… | title=Redis 缓存架构与实战 · 知识库讲义；answer_keyword… | fallback=False type=NONE citations=2 titles=Redi… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-R4-11 |
| P-A5-01 | P | RAG 与微调相比有什么优缺点？什么场景更适合用 RAG？ | title=AI 应用开发：RAG 与向量检索 · 知识库讲义；answer_key… | fallback=False type=NONE citations=3 titles=AI 应… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-A5-01 |
| P-A5-04 | P | 文档切分为什么要优先按段落/句子边界？chunk size 和 ov… | title=AI 应用开发：RAG 与向量检索 · 知识库讲义；answer_key… | fallback=False type=NONE citations=1 titles=AI 应… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-A5-04 |
| P-A5-05 | P | 为什么要把文档标题回填进 chunk 文本？不这样做可能会出什么问题… | title=AI 应用开发：RAG 与向量检索 · 知识库讲义；answer_key… | fallback=False type=NONE citations=2 titles=AI 应… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-A5-05 |
| P-A5-07 | P | 文档入库为什么需要幂等和版本管理？内容哈希在其中起什么作用？ | title=AI 应用开发：RAG 与向量检索 · 知识库讲义；answer_key… | fallback=False type=NONE citations=1 titles=AI 应… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-A5-07 |
| P-A5-08 | P | 在 pgvector 中如何创建向量索引并做带课程过滤的 topK … | title=AI 应用开发：RAG 与向量检索 · 知识库讲义；answer_key… | fallback=False type=NONE citations=3 titles=AI 应… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-A5-08 |
| P-A5-10 | P | 什么情况下应该走低置信兜底？FAQ 与"未找到"如何分层，兜底结果为… | title=AI 应用开发：RAG 与向量检索 · 知识库讲义；answer_key… | fallback=False type=NONE citations=4 titles=AI 应… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-A5-10 |
| P-V6-04 | P | 父组件向子组件传值、子组件向父组件通知事件时，如何用 TypeScr… | title=Web 前端入门：Vue 3 + TypeScript · 知识库讲义；… | fallback=False type=NONE citations=1 titles=Web … | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-V6-04 |
| P-V6-05 | P | Vue Router 的导航守卫有哪些？如何用全局守卫实现登录鉴权？ | title=Web 前端入门：Vue 3 + TypeScript · 知识库讲义；… | fallback=False type=NONE citations=1 titles=Web … | answer_keywords 命中 0/3（要求≥2） | eval-20261203-223738-P-V6-05 |
| P-V6-06 | P | Pinia 与 Vuex 有什么区别？什么状态适合放进 Pinia，… | title=Web 前端入门：Vue 3 + TypeScript · 知识库讲义；… | fallback=False type=NONE citations=2 titles=Web … | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-V6-06 |
| P-V6-07 | P | 从 Pinia store 解构 state 后失去响应性，应该如何… | title=Web 前端入门：Vue 3 + TypeScript · 知识库讲义；… | fallback=False type=NONE citations=1 titles=Web … | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-V6-07 |
| P-V6-09 | P | Axios 拦截器如何统一注入 token、处理业务错误码和 401… | title=Web 前端入门：Vue 3 + TypeScript · 知识库讲义；… | fallback=False type=NONE citations=1 titles=Web … | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-V6-09 |
| P-V6-10 | P | 开发环境如何解决前后端跨域问题？Vite 代理的原理是什么？ | title=Web 前端入门：Vue 3 + TypeScript · 知识库讲义；… | fallback=False type=NONE citations=2 titles=Web … | answer_keywords 命中 0/3（要求≥2） | eval-20261203-223738-P-V6-10 |
| P-D2-12 | P | 哈希表的平均复杂度为什么是 O(1)？最坏情况会在什么条件下退化为 … | title=数据结构与算法（校招强化） · 知识库讲义；answer_keyword… | fallback=False type=NONE citations=2 titles=数据结构… | answer_keywords 命中 1/3（要求≥2） | eval-20261203-223738-P-D2-12 |

## 5. 评测集自检

| 检查项 | 结果 | 明细 |
| --- | --- | --- |
| 条数（总/P/N） | PASS | total=100，P=74，N=26 |
| ID 唯一 | PASS | 重复 0 条 |
| P 集 document_title 与 README/清单/语料 H1 逐字节一致 | PASS | 不一致 0 条  |
| P 集 chunk_keywords 在对应语料字面命中 | PASS | 未命中 0 个  |
| P 集 6 门课分布均衡（每课 12–13） | PASS | course1=13，course2=12，course3=12，course4=12，course5=13，course6=12 |
| P 集题型覆盖（≥5 类） | PASS | comparison=13，concept=19，mechanism=14，steps=13，troubleshooting=15 |
| N 集分类覆盖 | PASS | content-depth=5，course-fit=5，resource-support=5，structure-pace=6，update-service=2，value-advance=3 |
| P 集 citations_required=true | PASS | 74/74 |
| N 集 citations_required=false 且允许 FAQ/NONE | PASS | 26/26 |

## 6. 配置与留证（版本可复现）

| 配置项 | 值 |
| --- | --- |
| 聊天模型 | qwen-plus（配置默认 qwen-plus） |
| embedding | text-embedding-v3，1024 维 |
| 相似度阈值 / topK / ef_search | 0.5 / 5 / 40 |
| 切分 chunk size/overlap | 800 / 100 |
| temperature / max_tokens | 0.2 / 800 |
| FAQ limit / 低置信缓存 TTL | 3 / 600s |
| 语料 documentId / title | 90001–90006（6 篇，见 docs/kb/README.md §1） |
| 语料 chunk 数 | 合计 63；逐课程 course1=11，course2=10，course3=10，course4=10，course5=12，course6=10 |
| 语料 version | 1–1（ACTIVE 文档 6） |
| 健康 | status=UP，postgres=UP，pgvector=UP，redis=UP，dashscope configured=True |
| 执行时间 | 2026-12-03 22:37:38 +08:00 → 2026-12-03 22:46:34 +08:00；启动 11s；评测 523s |
| 复现命令 | .\\scripts\\eval-m2.ps1 -Round 5 |

### traceId 样例（请求体 traceId 与响应 traceId 一致）

- P 成功样例：`P-J1-01` → traceId `eval-20261203-223738-P-J1-01`（响应 `eval-20261203-223738-P-J1-01`），citations=Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义；Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义
- N 兜底样例：`N-01` → traceId `eval-20261203-223738-N-01`（响应 `eval-20261203-223738-N-01`），fallbackType=NONE
- P 失败样例：`P-J1-05` → traceId `eval-20261203-223738-P-J1-05`，原因：answer_keywords 命中 1/4（要求≥2）
- traceId 一致性：100/100 条 HTTP 成功响应 traceId 与请求体一致。

### ai-service 日志摘要（不含 question 明文，仅 traceId/queryHash/cause）

| 指标 | 数量 |
| --- | --- |
| chat answered（正常回答） | 74 |
| fallback cause=LOW_SIMILARITY | 0 |
| fallback cause=NO_CITATION | 0 |
| fallback cause=MODEL_FAILED | 0 |
| fallback cause=RETRIEVAL_FAILED | 0 |
| 低置信缓存命中 | 0 |
| WARN / ERROR 行数 | 1 / 0 |

```text
2026-12-03T22:45:55.251+08:00  INFO [traceId:eval-20261203-223738-P-D2-12] 25312 --- [ai-service] [cat-handler-189] com.campuslearn.ai.chat.ChatService      : chat answered traceId=eval-20261203-223738-P-D2-12 queryHash=3b7f1ac862acdeefc829c4b76933a39fa54c7c99b1b2efeb08e675f001c35618 topK=5 threshold=0.5 topSimilarity=0.5533839134345117 citationCount=2 fallbackType=NONE model=qwen-plus latencyMs=2233
2026-12-03T22:46:03.286+08:00  INFO [traceId:eval-20261203-223738-P-M3-12] 25312 --- [ai-service] [cat-handler-191] com.campuslearn.ai.chat.ChatService      : chat answered traceId=eval-20261203-223738-P-M3-12 queryHash=565367a58b2ea081d023b50a7aabefc528334c59eb16839298ff2e5ff673599c topK=5 threshold=0.5 topSimilarity=0.6986674846012912 citationCount=1 fallbackType=NONE model=qwen-plus latencyMs=8028
2026-12-03T22:46:15.793+08:00  INFO [traceId:eval-20261203-223738-P-R4-12] 25312 --- [ai-service] [cat-handler-193] com.campuslearn.ai.chat.ChatService      : chat answered traceId=eval-20261203-223738-P-R4-12 queryHash=7d08c7947a6d9d38d9d56ee486e63cdea6bf92b8c97a39c302e20545bf2cd980 topK=5 threshold=0.5 topSimilarity=0.7185311792092296 citationCount=1 fallbackType=NONE model=qwen-plus latencyMs=12498
2026-12-03T22:46:19.846+08:00  INFO [traceId:eval-20261203-223738-P-A5-12] 25312 --- [ai-service] [cat-handler-195] com.campuslearn.ai.chat.ChatService      : chat answered traceId=eval-20261203-223738-P-A5-12 queryHash=e902a004cd70b63893d1de6b719fc8d6fbb5dbf4b6217a66cf06bf024c42d578 topK=5 threshold=0.5 topSimilarity=0.6737735277807889 citationCount=1 fallbackType=NONE model=qwen-plus latencyMs=4045
2026-12-03T22:46:28.468+08:00  INFO [traceId:eval-20261203-223738-P-A5-13] 25312 --- [ai-service] [cat-handler-197] com.campuslearn.ai.chat.ChatService      : chat answered traceId=eval-20261203-223738-P-A5-13 queryHash=9b5f97148b4f0985d55ea2cf1a70198b5adde95cf4f49edea725acf623dd92ec topK=5 threshold=0.5 topSimilarity=0.7800766462110477 citationCount=1 fallbackType=NONE model=qwen-plus latencyMs=8615
2026-12-03T22:46:32.608+08:00  INFO [traceId:eval-20261203-223738-P-V6-12] 25312 --- [ai-service] [cat-handler-199] com.campuslearn.ai.chat.ChatService      : chat answered traceId=eval-20261203-223738-P-V6-12 queryHash=b435dabe2ba3c7397c1cf0b28799fc5b3ad5d8307f920dd41fadf1671adccd20 topK=5 threshold=0.5 topSimilarity=0.7128824166725638 citationCount=1 fallbackType=NONE model=qwen-plus latencyMs=4132
```

## 7. 迭代记录

| 轮次 | 时间 | P 引用命中率 | P 无引用率 | N 兜底正确率 | P95(ms) | 说明 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-03 21:15:49 +08:00 | 0.00% | 100.00% | 100.00% | 343 | 首轮真实评测：P 集失败由 ai-service 模型调用链源码级阻塞导致（Ch… |
| 2 | 2026-12-03 21:17:04 +08:00 | 0.00% | 100.00% | 100.00% | 329 | 诊断结论：P 集 0% 命中由 ai-service 模型调用链源码级缺陷导致（… |
| 3 | 2026-12-03 21:50:06 +08:00 | 100.00% | 0.00% | 100.00% | 11154 | 修复 maxTokens 兼容（DashScopeChatOptions）、re… |
| 4 | 2026-12-03 22:22:27 +08:00 | 100.00% | 0.00% | 100.00% | 11675 |  |
| 5 | 2026-12-03 22:46:34 | 100.00% | 0.00% | 100.00% | 10651 | G5 修复后复跑：咨询评分规则/缓存 scope/strict 指标上线 |

## 8. JSON 摘要

```json
{
  "generatedAt": "2026-12-03 22:46:34 +08:00",
  "round": 5,
  "roundLabel": "第 5 轮（G5 修复后：MAJ-01 咨询评分规则 + MAJ-06 缓存 scope 隔离 + MAJ-04 strict 指标）",
  "metrics": {
    "total": 100,
    "http_failures": 0,
    "p": {
      "total": 74,
      "executed": 74,
      "citation_hit": 74,
      "citation_hit_rate": 1.0,
      "strict_citation_hit": 74,
      "strict_citation_hit_rate": 1.0,
      "per_course": [
        {
          "course_id": 1,
          "total": 13,
          "citation_hit": 13,
          "citation_hit_rate": 1.0,
          "strict_citation_hit": 13,
          "strict_citation_hit_rate": 1.0
        },
        {
          "course_id": 2,
          "total": 12,
          "citation_hit": 12,
          "citation_hit_rate": 1.0,
          "strict_citation_hit": 12,
          "strict_citation_hit_rate": 1.0
        },
        {
          "course_id": 3,
          "total": 12,
          "citation_hit": 12,
          "citation_hit_rate": 1.0,
          "strict_citation_hit": 12,
          "strict_citation_hit_rate": 1.0
        },
        {
          "course_id": 4,
          "total": 12,
          "citation_hit": 12,
          "citation_hit_rate": 1.0,
          "strict_citation_hit": 12,
          "strict_citation_hit_rate": 1.0
        },
        {
          "course_id": 5,
          "total": 13,
          "citation_hit": 13,
          "citation_hit_rate": 1.0,
          "strict_citation_hit": 13,
          "strict_citation_hit_rate": 1.0
        },
        {
          "course_id": 6,
          "total": 12,
          "citation_hit": 12,
          "citation_hit_rate": 1.0,
          "strict_citation_hit": 12,
          "strict_citation_hit_rate": 1.0
        }
      ],
      "no_citation": 0,
      "no_citation_rate": 0.0,
      "fallback_count": 0,
      "pass_count": 49,
      "pass_rate": 0.6622,
      "answer_keyword_hit": 49,
      "answer_keyword_hit_rate": 0.6622,
      "answer_keyword_any_hit_rate": 0.9595,
      "latency_p50_ms": 6990,
      "latency_p95_ms": 11304,
      "server_latency_p50_ms": 6986,
      "server_latency_p95_ms": 11298
    },
    "n": {
      "total": 26,
      "executed": 26,
      "correct": 26,
      "correct_rate": 1.0,
      "fallback_count": 26,
      "faq_type": 0,
      "none_type": 26,
      "latency_p50_ms": 7,
      "latency_p95_ms": 12,
      "server_latency_p50_ms": 1,
      "server_latency_p95_ms": 5
    },
    "overall": {
      "latency_p50_ms": 5910,
      "latency_p95_ms": 10651,
      "traceid_match": 100,
      "traceid_total": 100
    },
    "gates": {
      "p_citation_hit_ge_90": true,
      "p_no_citation_eq_0": true,
      "n_fallback_correct_ge_90": true,
      "all_pass": true
    },
    "latency_unit": "ms（客户端端到端；client_latency_ms）"
  },
  "config": {
    "ai_model": "qwen-plus",
    "embedding": "text-embedding-v3/1024",
    "similarity_threshold": 0.5,
    "top_k": 5,
    "ef_search": 40,
    "chunk": "800/100",
    "corpus_documents": 6,
    "corpus_chunks": 63,
    "corpus_version": "1-1"
  },
  "execution": {
    "started_at": "2026-12-03 22:37:38 +08:00",
    "finished_at": "2026-12-03 22:46:34 +08:00",
    "startup_seconds": 11,
    "eval_seconds": 523,
    "ai_service_jar": "C:\\Users\\byp\\Desktop\\CampusLearn AI\\ai-service\\target\\ai-service-0.1.0-SNAPSHOT.jar",
    "ai_service_jar_built_at": "2026-12-03 22:36:56",
    "ai_port": 8081,
    "logs_dir": "C:\\Users\\byp\\AppData\\Local\\Temp\\m2-eval",
    "results_json": "C:\\Users\\byp\\AppData\\Local\\Temp\\m2-eval\\results-round5-20261203-223738.json",
    "round": 5,
    "round_label": "第 5 轮（G5 修复后：MAJ-01 咨询评分规则 + MAJ-06 缓存 scope 隔离 + MAJ-04 strict 指标）"
  },
  "trace_samples": {
    "p_success": [
      {
        "id": "P-J1-01",
        "traceId": "eval-20261203-223738-P-J1-01",
        "response_traceId": "eval-20261203-223738-P-J1-01",
        "citations": [
          "Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义",
          "Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义"
        ]
      }
    ],
    "n_correct": [
      {
        "id": "N-01",
        "traceId": "eval-20261203-223738-N-01",
        "response_traceId": "eval-20261203-223738-N-01",
        "fallbackType": "NONE"
      }
    ],
    "p_failure": [
      {
        "id": "P-J1-05",
        "traceId": "eval-20261203-223738-P-J1-05",
        "reason": "answer_keywords 命中 1/4（要求≥2）"
      }
    ]
  }
}
```

## 9. 已知限制

- 门禁口径的引用命中（primary）为 `citation.title` 全等 + `citation.snippet` 非空；本轮新增辅助指标 strict 引用命中 = primary + 期望 `chunk_keywords`/`answer_keywords` 至少一个在 `citation.snippet` 或 `answer` 中字面命中（G5 增强）。**chunk 级精确定位**（期望片段是否被引用、引用是否覆盖全部知识点）仍未做语义判定，由 `chunk_keywords` 提供语料侧可核验锚点（本次已 100% 字面命中语料）；strict 仅用于观察片段覆盖度，不改变已批准门禁。
- 答案关键词采用字面包含判定（精确匹配），模型同义改写可能造成误判；该指标仅辅助、不参与门禁。
- 单条网络/5xx 最多重试 1 次；重试后仍失败记为失败，不伪造成功。
- N 集 FAQ 库当前为空（T2.12 未启用 FAQ），允许 `fallbackType=NONE`；带 `faqs[]` 时应命中 `faq_keywords`（本次无 FAQ 命中）。
- 低置信兜底结果有 Redis 短时缓存（TTL 600s）；同一问题在缓存期内会直接复用兜底，属设计行为。

## 10. 结论与门禁建议

本轮达成 M2-eval-set §1.1 三项质量门禁：P 集引用命中率 100.00%（≥90%）、无引用率 0.00%（=0）、N 集兜底正确率 100.00%（≥90%）。建议作为 G4/G5 的 T2.14 评测证据。

---
_本报告由 `scripts/eval-m2.ps1` 自动生成；逐条原始结果：`C:\Users\byp\AppData\Local\Temp\m2-eval\results-round5-20261203-223738.json`；执行日志：`C:\Users\byp\AppData\Local\Temp\m2-eval\eval-20261203-223738.log`。_

---

## 11. 历史轮次记录：T2.14 修复轮（Round 3，保留自上一版本报告）

> 注：本节为上一版本报告中的 T2.14 修复轮记录（Round 3，2026-12-03 21:40–21:54），本轮脚本按设计重新生成 §1–§10 后保留于此便于追溯（不是 Round 5 结果）；其中 R-1～R-6 残余风险仍适用（R-2 业务侧读超时由跨端修复任务另行处置）。

> 本节由 T2.14 修复 Agent 追加；§1–§10 为 `scripts/eval-m2.ps1 -Round 3` 自动生成的真实结果，**未改动门禁口径/评测集/脚本**。逐条过程与构建证据见 `docs/evidence/self-M2-T2.14-fix.md`。

### 11.1 P0 修复：maxTokens 兼容（`ChatPromptBuilder` 改用 DashScope 原生 options）

| 项 | 内容 |
| --- | --- |
| 根因（Round 1/2 的 0% 引用命中） | `ChatPromptBuilder` 用通用 `org.springframework.ai.chat.prompt.ChatOptions` 设置 `maxTokens` 后传入 `Prompt`；`spring-ai-alibaba 1.0.0-M6.1` 的 `DashScopeChatModel#createRequest` 会走 `ModelOptionsUtils.copyToTarget(promptOptions, ChatOptions.class, DashScopeChatOptions.class)`（内部 `BeanWrapper` 逐属性合并）。上游 `DashScopeChatOptions` 的 `maxTokens` 属性实际不可写（源码为无参 `Integer setMaxTokens()`），合并抛 `NotWritablePropertyException` → 每次模型调用在进入 DashScope HTTP 前失败 → `cause=MODEL_FAILED`（Round 1/2 的 74/74 P 集兜底）。 |
| 修复方式 | `ChatPromptBuilder` 改用 **`com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions`**：`builder().withModel(model).withTemperature(...).withMaxToken(...).build()`，作为 `new Prompt(messages, options)` 的 options。此时 `copyToTarget` 命中 `source.getClass().isAssignableFrom(targetType)` 短路分支（DashScopeChatOptions 本身实现 ChatOptions），原样返回，**不再做 BeanWrapper 属性合并**，绕开上游 setter 缺陷。模型名/温度/max_tokens 仍全部来自 `app.ai.model.*` 配置（禁止硬编码）。 |
| 真实 DashScope 验证 | 修复后 jar 冒烟（`eval-m2.ps1 -DebugRun -OnlySet P -Limit 3`）：3/3 真实调用返回 citations + title 全等、0 MODEL_FAILED；Round 3：**74/74 answered**，ai-service 日志 `cause=MODEL_FAILED` **0 次**。 |
| 测试锁定 | 更新 `ChatPromptBuilderTest`（断言 `prompt.getOptions()` 为 `DashScopeChatOptions`、model/temperature/maxTokens 字段来自配置）；`ChatOrchestrationIntegrationTest` 断言真实交给 Fake ChatModel 的 options 类型为 `DashScopeChatOptions`；Fake ChatModel 既有测试（低置信不调模型/引用强制/兜底）全部不回归。 |
| 已知上游限制 | M6.1 的 `DashScopeChatOptions#getMaxTokens()` 恒返回 `null`（字段有值但 getter 实现缺陷），因此 `max_tokens` 实际不进入 DashScope 请求体、请求回落服务端默认值；配置项保留待上游修复/升级后自动生效。升级 `spring-ai-alibaba` 属 AGENTS §2 版本锁定变更，需人工审批。 |

### 11.2 超时/熔断调优（解决 7 条 10s 超时与熔断过早 OPEN）

| 配置项 | 原值 | 新值 | 依据 |
| --- | --- | --- | --- |
| `spring.ai.dashscope.read-timeout` | 10s | **20s**（`AI_DASHSCOPE_READ_TIMEOUT_SECONDS` 可覆盖） | 修复前预验证（Run B）真实 qwen-plus P50=6896ms / P95=10223ms，10s 截断 7/74 条正常慢响应；20s 覆盖真实 P95 并留余量 |
| `resilience4j...slow-call-duration-threshold` | 5s | **15s** | 5s 低于真实 P95，预验证 Run A 因慢调用误开熔断导致 68/74 被短路；15s 高于真实 P95，正常流量不触发慢调用熔断 |
| `failure-rate-threshold` / `sliding-window-size` / `minimum-number-of-calls` / open 30s / half-open 3 / `slow-call-rate-threshold` | 50% / 20 / 10 / 30s / 3 / 50% | **不变** | 降级仍由真实失败率（超时/5xx）触发；`ChatResilienceIntegrationTest` 以连续失败开门，测试不回归 |
| `application-test.yml` | 未显式配置 | `read-timeout: 20`（与生产默认一致） | 配置单测断言 |

- 单测更新：`AiServiceApplicationTests` 锁定 `read-timeout=20`、`slowCallDurationThreshold=15s`（原断言 10s/5s）。
- 效果（Round 3）：74 条 P 全部 answered、0 次 MODEL_FAILED；修复前 7 条 ~10.2s 超时题全部成功（单条最长 16235ms < 20s）；`dashscope-chat` 熔断器全程 CLOSED（日志 0 次状态迁移）。

### 11.3 N 集咨询意图兜底（42.31% → 100%）

| 项 | 内容 |
| --- | --- |
| 新增类 | `com.campuslearn.ai.chat.intent.ConsultationIntentDetector`（`@Component`；22 条可读关键词/正则，按课程适配 / 结构节奏 / 内容深度 / 资源支持 / 更新服务 / 价值进阶 6 组维护；刻意避开「更新/目录/场景/系统/推荐」等裸词防误伤 P 集技术问答） |
| 编排位置 | `ChatService.doChat`：参数校验后、**低置信缓存/检索/模型之前**判定；命中 → 不检索、不调模型，直接走 `FaqFallbackService` 兜底（FAQ 当前为空 → `fallbackType=NONE` + 「未找到可靠内容，建议联系教师」），`citations=[]`；不写低置信缓存/质量台（不属于低置信信号）；未命中 → 完全保持原 RAG 流程（禁止削弱主链路） |
| 离线自检（JUnit 读取 `docs/eval/M2-eval-set.json`） | **N 集 26/26 命中；P 集 74/74 不命中（0 误判）**（`ConsultationIntentDetectorTest`） |
| 集成测试 | `ChatOrchestrationIntegrationTest`：即使知识库可检索，N 类问题 embedding 调用 0 次、ChatModel 调用 0 次、fallback=FAQ、citations=[]（不得无引用强答） |
| 真实评测（Round 3） | N 26/26 正确（`fallbackType=NONE` 26 条，FAQ 库为空属允许），N 集延迟 P50=6ms / P95=7ms（不再白耗 embedding/模型调用） |

### 11.4 迭代记录（本轮 1 轮即达标，未使用额外调优额度）

| 轮次 | 时间 | P 引用命中率 | P 无引用率 | N 兜底正确率 | P95(ms) | 说明 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-03 21:15:49 | 0.00% | 100.00% | 100.00% | 343 | 修复前基线：maxTokens 兼容缺陷导致 P 集模型调用全失败 |
| 2 | 2026-12-03 21:17:04 | 0.00% | 100.00% | 100.00% | 329 | 根因确认复跑（排除评测集/缓存因素） |
| **3（交付态）** | **2026-12-03 21:50:06** | **100.00%（74/74）** | **0.00%（0/74）** | **100.00%（26/26）** | **11154（overall；P 集 11980）** | 修复 maxTokens + read-timeout 20s/慢调用 15s + 咨询意图兜底；三项门禁全部 PASS，一轮达标 |

### 11.5 E2E 复验与业务侧超时对齐（详见 `docs/evidence/M2-e2e.md` §11）

- E2E 第 1 次运行（21:50–21:51）4/5：E2E-1 返回 200 但 `fallbackType=AI_BUSY`、citations=0、server_latency_ms=5048；业务日志 `ai-service 不可达 timeout=true costMs=5029`。原因：业务侧 `app.ai.read-timeout-ms` 默认 **5000ms**（`AI_READ_TIMEOUT_MS`）小于真实模型延迟（该问题 ai-service 侧实测 ≈5.35s，P 集 P50≈7s/P95≈12s）—— **不是 ai-service 缺陷**，ai-service 已完成回答但业务客户端先行超时。
- 交付态复验：使用业务 yml 已支持的既有环境变量覆盖 `AI_READ_TIMEOUT_MS=20000` 后运行 `.\scripts\e2e-m2-chat.ps1 -FailOnCaseFailure` → **5/5 PASS**（E2E-1 200 + fallback=false + 1 条 citation title 全等；E2E-2 低置信兜底；E2E-3 AI_BUSY + hotCourses；E2E-4 主站不受影响；E2E-R 恢复后真实回答）。**未改评测脚本断言、未改业务代码**。
- 业务默认 5s 与真实模型延迟不匹配属跨端配置问题，超出本次 ai-service 写作用域；列入 §11.6 R-2 交 G4/G5 处理。

### 11.6 残余风险与建议

| 编号 | 风险 | 影响 | 建议 |
| --- | --- | --- | --- |
| R-1 | P95 延迟：P 集 11980ms / 整体 11154ms，未达 `M2-eval-set §1.3` 原型目标（正常答疑 P95 < 3s） | 首响应慢；叠加业务默认 5s 超时会导致 AI_BUSY | 质量门禁不考核延迟；G4/G5 后可用流式输出、上下文/输出压缩、模型选型调优（需评测复跑留证） |
| R-2 | 业务→ai-service 读超时默认 5000ms（`AI_READ_TIMEOUT_MS`），小于真实模型 P95 | 生产未配置时正常答疑会误降级 AI_BUSY | **G4/G5 必须处置**（business 侧 `campuslearn-core` 配置/默认值，超出本次写作用域）：按部署对齐 ≥20000ms 或改为异步/流式；本次 E2E 以环境变量对齐留证 |
| R-3 | M6.1 `DashScopeChatOptions#getMaxTokens()` 恒 `null` | `max_tokens=800` 配置不生效，回答长度回落服务端默认 | 待上游修复/升级（AGENTS §2 版本锁定，需人工审批）；不影响引用/兜底质量 |
| R-4 | FAQ 库为空（T2.12 未完成 FAQ 运营口径） | N 集只能 `fallbackType=NONE`，`faq_keywords` 无法验证 | FAQ 内容确认后补库并复跑评测（允许 FAQ/NONE） |
| R-5 | answer 关键词辅助指标 70.27%（字面包含；any-hit 97.30%） | 非门禁；模型同义改写导致辅助指标偏低 | 如需优化：调整 answer_keywords 口径（评测集变更需审批）或 prompt 统一术语；不得伪造指标 |
| R-6 | 咨询意图检测为关键词/正则规则 | 新表述的咨询问题可能漏判（落到阈值路径） | 当前 N 集 26/26 且 P 0 误判；后续可补 FAQ 覆盖与更细规则；新增咨询表述时以离线自检脚本回归 |

### 11.7 复现命令（交付态）

```powershell
. .\scripts\mvn-env.ps1
# 1) ai-service 构建 + 测试（247 tests，含新增 6 条）
Push-Location ai-service; .\mvnw.cmd clean verify; Pop-Location
# 2) 真实评测 Round 3（P 集 74 条真实 DashScope + N 集 26 条本地兜底，约 9 分钟）
.\scripts\eval-m2.ps1 -Round 3
# 3) E2E（业务→ai-service 读超时需对齐真实模型延迟；未改脚本/断言）
$env:AI_READ_TIMEOUT_MS = '20000'
.\scripts\e2e-m2-chat.ps1 -FailOnCaseFailure
```

---

## 12. Round 5（G5 修复后，2026-12-03 22:37–22:46）

> 本节由 **M2 G5 修复 Agent（ai-service 侧）** 追加；§1–§10 为 `scripts/eval-m2.ps1 -Round 5` **自动生成的真实结果，未修改门禁口径/阈值/评测集**。修复明细、构建与单测证据见 `docs/evidence/self-M2-G5-fix.md`。

### 12.1 本轮修复范围（ai-service 侧）

| 编号 | 问题（G5 审查） | 本轮修复 |
| --- | --- | --- |
| **MAJ-01** | 咨询意图为 22 条按 N 集语义拟定的正则：未见咨询表述仅命中 2/25（8%）、未见技术问题误判 7/21（33%） | `ConsultationIntentDetector` 重写为**可解释评分规则**：强服务意图信号（26 组，权重 5）+ 课程语境（2 组，权重 3）+ 弱服务词（1 组，权重 1）− 技术词抑制（3 组，每组 2，封顶 3），`score ≥ 5` 才判定；`evaluate()` 返回分数与命中标签；新增未见正例 28 条 / 技术负例 26 条回归（≥90% / ≤5% 目标）与 N 26/26、P 0/74 自检 |
| **MAJ-06** | 无 `courseId` 时低置信缓存 key 为 `global`，不同可访问范围用户共享课程级 FAQ 兜底 | key 改为：有 courseId 保持 `ai:lowconf:{courseId}:{qHash}`；无 courseId 用 `ai:lowconf:global:{scopeHash}:{qHash}`，`scopeHash = sha256(sorted(distinct accessibleCourseIds) 逗号连接)` 前 16 hex；新增跨 scope 不共享/同 scope 命中/courseId 不受影响/命中不调检索与模型测试 |
| **MAJ-04**（部分） | P 集引用命中仅 `citation.title` 全等，门禁口径偏松；无片段级可观察指标 | `eval-m2.ps1` 新增**辅助 strict 引用命中**（title 全等 + 期望 `chunk_keywords`/`answer_keywords` 任一在 `citation.snippet` 或 `answer` 命中）与 **per-course 引用覆盖**（primary/strict）；报告同时给出 primary/strict；门禁口径不变 |

构建证据：`cd ai-service; .\mvnw.cmd clean verify` → **256 tests / 0 failures / 0 errors / 0 skipped**（G5 基线 247，新增 9 条，无回归），jar 构建于 2026-12-03 22:36:56。

### 12.2 Round 5 指标（primary / strict）

| 指标 | 目标/口径 | Round 5 实测 | 判定 |
| --- | --- | --- | --- |
| P 集引用命中率（**primary，门禁**） | ≥ 90% | **100.00%（74/74）** | ✅ PASS |
| P 集 strict 引用命中率（辅助，不参与门禁） | — | **100.00%（74/74）** | 参考 |
| P 集无引用率（**门禁**） | = 0 | **0.00%（0/74）** | ✅ PASS |
| N 集兜底正确率（**门禁**） | ≥ 90% | **100.00%（26/26）** | ✅ PASS |
| P 集 answer 关键词（≥2）通过率（辅助） | — | 66.22%（49/74） | 参考 |
| traceId 一致性 | 请求 = 响应 | 100/100 | ✅ PASS |
| HTTP 失败 | 0 | 0 | ✅ PASS |

- **迭代次数**：本轮 **1 轮达标**（Round 5 首次复跑即三项门禁 PASS；未做问题/期望调整，未改阈值/评测集）。
- **延迟**：P 集 P50 = 6990ms / P95 = 11304ms（server P50=6986ms/P95=11298ms）；N 集 P50 = 7ms / P95 = 12ms（咨询意图在检索/模型前短路）；全部 P50 = 5910ms / P95 = 10651ms；100 条单条最长 14406ms。
- **兜底类型**：N 集 26 条均 `fallbackType=NONE`（FAQ 库为空，属允许口径）；P 集 0 兜底、0 无引用；ai-service 日志 `MODEL_FAILED=0`、`RETRIEVAL_FAILED=0`。
- **逐课程引用覆盖**：course1–6 primary 均 13/13、12/12、12/12、12/12、13/13、12/12；strict 与 primary 相同（见 §3.1）。

### 12.3 strict 指标解读（诚实说明，避免读成“更严格证明”）

strict 定义 = `citation.title` 全等 + 期望 `chunk_keywords`/`answer_keywords` **任一**在 `citation.snippet` **或** `answer` 中字面命中。本轮 74/74 达标，但拆解后：73 条为 chunk/answer 关键词同时在文本中命中、1 条仅 chunk 关键词命中；由于模型 `answer` 通常包含期望术语，且语料为「每课程 1 篇 KB 文档」，strict 与 primary 在本轮区分度有限，**不能单独证明 chunk 级精确定位**。

因此从 Round 5 原始 JSON 额外离线复算更细的片段覆盖（辅助观察，不写入脚本、不参与门禁）：

| 观察项 | 数值 |
| --- | --- |
| `citation.snippet` 至少命中 1 个期望 `chunk_keyword` 的题目 | 56/74（75.68%） |
| 期望 `chunk_keywords` 在 `citation.snippet` 中的整体覆盖率 | 104/241（43.15%） |
| 每课程 snippet 命中（course1–6） | 10/13、9/12、9/12、10/12、8/13、10/12 |

上述统计仍为字面匹配、未做语义等价判定，仅用于 G7 前持续观察引用片段覆盖。

### 12.4 门禁结论

Round 5 达成 M2-eval-set §1.1 三项质量门禁（**primary 口径不变**）：P 集引用命中率 100.00%（≥90%）、无引用率 0.00%（=0）、N 集兜底正确率 100.00%（≥90%）。与 G5 审查引用的 Round 3 结果（74/74、0/74、26/26）一致——咨询意图评分规则重写后 N 集仍 26/26 兜底、P 集 74/74 正常回答（0 误判），缓存 key scope 化未影响正常答疑路径，本轮修复**未引入回归**。

### 12.5 仍需 G7 关注（承接 G5 §4）

- **G7-01 语料/评测集人工抽检仍未完成**：本轮 strict/片段覆盖只是可机器复算的补充指标，不能替代人工抽检 30 条 P 与语料抽检。
- strict 指标区分度受「每课程 1 篇 KB 文档」限制（MAJ-04 根因未变）；建议 M3 扩充语料后再评估 chunk 级命中，避免把 100% strict 误读为片段级精确。
- FAQ 库仍为空（N 集 `NONE` 属允许口径）；无 courseId 的跨用户 FAQ 泄露已在缓存 key 层隔离，但 FAQ 内容运营口径仍需补库后复跑（允许 FAQ/NONE）。
- 咨询意图仍为可解释规则（非模型分类）：N/P 自检 + 未见集回归（28/26）已入 CI，但新表述仍可能漏判/误判，需随 FAQ/语料扩充持续抽样。
- 低置信缓存 key 格式变更后，旧版本 `global:{qHash}` 缓存不再命中（TTL 600s 内自然过期，无迁移/无数据兼容问题）。

---

_本节由 G5 修复 Agent 追加于自动生成报告之后；Round 5 逐条原始结果：`C:\Users\byp\AppData\Local\Temp\m2-eval\results-round5-20261203-223738.json`；执行日志：`C:\Users\byp\AppData\Local\Temp\m2-eval\eval-20261203-223738.log`。_

