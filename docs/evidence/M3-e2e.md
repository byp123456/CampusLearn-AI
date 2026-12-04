# M3 推荐 / 埋点 / 质量台 / FAQ 闭环 / AI 停机降级 E2E（T3.11）

> 依据：`docs/spec/M3-recommend.md`（REC-01~04、AC-M3-04）、`Implements.md` v1.5.2 §7/§9/§11.2/§11.9（G5 MAJ-01/02 修复：解释异步缓存 + 熔断慢调用）、`AGENTS.md` §7（验证命令）。
> 方式：`scripts/e2e-m3.ps1` **真实构建业务 jar（全测试）+ 真实构建 ai-service jar（全测试）+ 真实启动 ai-service/业务单体 + 真实 HTTP**，真实 MySQL / PG(pgvector) / Redis / DashScope，不 mock、不跳过测试、不 git commit。

## 1. 执行摘要

| 项 | 值 |
| --- | --- |
| 执行时间 | 2026-12-04 22:49:24 +08:00 → 2026-12-04 22:53:26 +08:00（总耗时 242s） |
| 业务构建 | `.\mvnw.cmd -pl campuslearn-core clean package`；BUILD SUCCESS=True；耗时 110s |
| 业务测试 | Tests run: 558，Failures: 0，Errors: 0，Skipped: 0 |
| ai-service 构建 | `cd ai-service; .\mvnw.cmd clean package`；BUILD SUCCESS=True；耗时 86s |
| ai-service 测试 | Tests run: 319，Failures: 0，Errors: 0，Skipped: 0 |
| 业务 jar | `C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar`（60.4 MB，构建于 2026-12-04 22:51:16） |
| ai-service jar | `C:\Users\byp\Desktop\CampusLearn AI\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar`（95.6 MB，构建于 2026-12-04 22:52:42） |
| 服务端口 | ai-service 18081（local）+ 业务单体 18080（local）；**8080 他人实例全程未触碰** |
| 启动耗时 | ai-service 11s；业务单体 10s |
| 用例结果 | **8/8 PASS**（失败 0） |
| 原始响应/日志 | `C:\Users\byp\AppData\Local\Temp\m3-e2e\e2e-responses-20261204-224924.json`；日志目录 `C:\Users\byp\AppData\Local\Temp\m3-e2e` |

## 2. 环境与预检

| 项 | 证据 |
| --- | --- |
| Runtime | PowerShell 7.5.5；java version "21.0.12.1" 2026-08-18 LTS |
| JDK | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`（AGENTS §2 版本锁定 JDK21） |
| 环境变量 | 已通过 `. .\scripts\mvn-env.ps1` 注入：DEV_TEACHER_PASSWORD, DEV_ADMIN_PASSWORD, INTERNAL_SIGN_SECRET, DASHSCOPE_API_KEY, DB_HOST, DB_PORT, DB_NAME, DB_USER, DB_PASSWORD, DB_URL, DB_TEST_URL, REDIS_HOST, REDIS_PORT, PG_URL, PG_USER, PG_PASSWORD, PG_TEST_URL（值不打印） |
| 中间件 | MySQL 3306 OPEN、Redis 6379 OPEN、PG(pgvector) 5432 OPEN（.NET TcpClient 探测） |
| 8080 | 执行前 LISTENING（他人实例）；**本脚本全程未触碰**（仅用 18080/18081） |
| ai-service 端口说明 | 8081 已被他人实例占用（未触碰），本次 ai-service 使用 18081（8080/8081 他人实例均未触碰） |
| git 快照 | HEAD=`32da501`，未提交改动 11 条（未 commit；未触碰用户未提交文件） |
| ai-service 签名 health | status=UP，postgres=UP，pgvector=UP，redis=UP，dashscope configured=True |
| 业务单体 /actuator/health | status=UP |
| Flyway V12 / recommend_events | V12 success=1；表存在=1（启动时自动迁移） |
| 登录 teacher_dev | HTTP 200，userId=4，role=TEACHER，token=`<redacted len=32>`，traceId=`068ee140885b4558` |
| 登录 admin_dev | HTTP 200，userId=3，role=ADMIN，token=`<redacted len=32>`，traceId=`48d89ede581943e6` |
| 冷启动学生 | 路径=register，userId=40，role=STUDENT，major=计算机科学与技术，interestTags=java,spring,微服务，HTTP=200，密码=随机生成且不落盘/不打印 |
| teacher 学习档案 | 已开通课程 2 门：courseIds=2,14（用于 B/E/F 场景；答疑测试课程 courseId=2） |

git status 快照（未提交改动，均为既有用户文件 + 本脚本；未 commit）：

```text
 M CampusLearn_AI_PRD.md
 M ai-service/src/main/resources/application.yml
 M ai-service/src/test/java/com/campuslearn/ai/recommend/RecommendRerankApiContractTest.java
 M ai-service/src/test/java/com/campuslearn/ai/recommend/RecommendResilienceSlowCallTest.java
 M campuslearn-core/src/main/java/com/campuslearn/ai/config/RecommendRerankConfig.java
 M campuslearn-core/src/main/java/com/campuslearn/ai/config/RecommendRerankProperties.java
 M campuslearn-core/src/main/resources/application.yml
 M campuslearn-core/src/test/java/com/campuslearn/recommend/config/RecommendRerankConfigTest.java
 D docs/resume/CampusLearnAI-resume.md
?? docs/evidence/M3-g4-verification-r2.md
?? docs/reviews/M3-review-r2.md
```

## 3. 构建与测试（命令回显摘要）

```powershell
. .\scripts\mvn-env.ps1
.\mvnw.cmd -pl campuslearn-core clean package          # 业务：全测试，禁止 -DskipTests
cd ai-service; .\mvnw.cmd clean package               # ai-service：全测试，禁止 -DskipTests
```

| 项 | 业务单体 | ai-service |
| --- | --- | --- |
| 命令 | `.\mvnw.cmd -pl campuslearn-core clean package` | `cd ai-service; .\mvnw.cmd clean package` |
| 退出码 | 0 | 0 |
| BUILD SUCCESS | True | True |
| 耗时 | 110s | 86s |
| surefire 汇总 | Tests run: 558，Failures: 0，Errors: 0，Skipped: 0 | Tests run: 319，Failures: 0，Errors: 0，Skipped: 0 |
| jar | `C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar`（60.4 MB） | `C:\Users\byp\Desktop\CampusLearn AI\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar`（95.6 MB） |
| 完整构建日志 | `C:\Users\byp\AppData\Local\Temp\m3-e2e\build-business-20261204-224924.log` | `C:\Users\byp\AppData\Local\Temp\m3-e2e\build-ai-service-20261204-224924.log` |

## 4. 用例结果

| 用例 | 场景 | 期望 | HTTP | code | 结果 | traceId |
| --- | --- | --- | --- | --- | --- | --- |
| E2E-A | 冷启动推荐（新学生 HOME，limit=5） | HTTP 200 + items 非空（≤limit=5）+ reason/reasonType 合法 + 不含已购/下架课程 + trac… | 200 | 0 | ✅ PASS | `2bdbeece9aaa4c46` |
| E2E-B | 行为/学习场景推荐（teacher LEARNING… | HTTP 200 + items 非空 + reasonType ∈ {RULE_TAG,RULE_HOT,SIMILAR_COURSE} … | 200 | 0 | ✅ PASS | `b0627405633f4983` |
| E2E-C | LLM 解释异步缓存（首次不等待 + 二次命中/降级… | 首次 GET <1s 且 explainAvailable=false/fallback=false（主响应不等待 LLM）；第二次同参数请… | 200 | 0 | ✅ PASS | `f3be549db5284f8c` |
| E2E-D | 埋点幂等（同 eventId 单批重复 + 重发） | 两次 POST 均 200：首次 accepted=1/duplicated=1，第二次 accepted=0/duplicated=2；M… | 200 | 0 | ✅ PASS | `c80576abaaef420c` |
| E2E-E | 质量台（低置信兜底 + 列表 + 指标） | chat 200 + fallback=true；admin 低置信列表 200 + records 非空（含该 traceId 为佳）；m… | 200 | 0 | ✅ PASS | `5f3069953bcd4b9e` |
| E2E-F | FAQ 闭环（新增 → 低置信 FAQ 兜底 → 列… | POST FAQ 201 + faqId；新无关问题 chat 200 + fallback=true + fallbackType=FAQ… | 201 | 0 | ✅ PASS | `0539fe695ef44682` |
| E2E-G | AI 停机降级（推荐规则兜底 + 核心接口 + 恢复… | 停 ai-service 后：teacher 推荐 200 + items 非空（规则结果）+ 非 5xx（解释异步缓存：explainAv… | 200 | 0 | ✅ PASS | `828f59a801914722` |
| E2E-H | 权限（STUDENT / 未登录访问质量台） | STUDENT 访问质量台 401/403；未登录访问质量台 401/403（按现有安全语义记录） | 403 | 2002 | ✅ PASS | `5713f6e2b5b24f2b` |

### 4.1 每用例关键字段（真实响应）

#### E2E-A 冷启动推荐（新学生 HOME，limit=5） — ✅ PASS

```json
{
  "identity": "register",
  "cold_student_user_id": 40,
  "major": "计算机科学与技术",
  "interest_tags": [
    "java",
    "spring",
    "微服务"
  ],
  "http_status": 200,
  "code": 0,
  "item_count": 5,
  "reason_type_dist": [
    {
      "type": "RULE_HOT",
      "count": 4
    },
    {
      "type": "RULE_TAG",
      "count": 1
    }
  ],
  "items": [
    {
      "courseId": 1,
      "title": "Java 后端实战：Spring Boot 3 与微服务",
      "reasonType": "RULE_TAG",
      "reason": "与你关注的标签「java、spring、微服务」匹配",
      "score": 1.0
    },
    {
      "courseId": 2,
      "title": "数据结构与算法（校招强化）",
      "reasonType": "RULE_HOT",
      "reason": "同专业热门课程（计算机科学与技术）",
      "score": 0.32
    },
    {
      "courseId": 11,
      "title": "E2E 免费学习课",
      "reasonType": "RULE_HOT",
      "reason": "热门课程",
      "score": 0.07
    },
    {
      "courseId": 14,
      "title": "R2 免费课 213637",
      "reasonType": "RULE_HOT",
      "reason": "热门课程",
      "score": 0.07
    },
    {
      "courseId": 5,
      "title": "AI 应用开发：RAG 与向量检索",
      "reasonType": "RULE_HOT",
      "reason": "热门课程",
      "score": 0.03
    }
  ],
  "fallback": false,
  "explain_available": false,
  "owned_course_ids": [],
  "off_shelf_violations": [],
  "reason_invalid": [],
  "score_invalid": [],
  "learning_courses": [],
  "trace_id": "2bdbeece9aaa4c46"
}
```

#### E2E-B 行为/学习场景推荐（teacher LEARNING） — ✅ PASS

```json
{
  "scene": "LEARNING",
  "teacher_learning_courses": [
    2,
    14
  ],
  "http_status": 200,
  "code": 0,
  "item_count": 5,
  "reason_type_dist": [
    {
      "type": "RULE_HOT",
      "count": 5
    }
  ],
  "items": [
    {
      "courseId": 1,
      "title": "Java 后端实战：Spring Boot 3 与微服务",
      "reasonType": "RULE_HOT",
      "reason": "热门课程",
      "score": 0.2
    },
    {
      "courseId": 11,
      "title": "E2E 免费学习课",
      "reasonType": "RULE_HOT",
      "reason": "热门课程",
      "score": 0.07
    },
    {
      "courseId": 5,
      "title": "AI 应用开发：RAG 与向量检索",
      "reasonType": "RULE_HOT",
      "reason": "热门课程",
      "score": 0.03
    },
    {
      "courseId": 12,
      "title": "M1.7 免费课 212216",
      "reasonType": "RULE_HOT",
      "reason": "热门课程",
      "score": 0.03
    },
    {
      "courseId": 15,
      "title": "R3 免费课 214941",
      "reasonType": "RULE_HOT",
      "reason": "热门课程",
      "score": 0.03
    }
  ],
  "fallback": false,
  "explain_available": false,
  "excluded_accessible": [],
  "reason_type_invalid": [],
  "trace_id": "b0627405633f4983"
}
```

#### E2E-C LLM 解释异步缓存（首次不等待 + 二次命中/降级） — ✅ PASS

```json
{
  "scene": "COURSE_DETAIL",
  "course_id": 1,
  "first_request": {
    "http_status": 200,
    "code": 0,
    "client_elapsed_ms": 123,
    "explain_available": false,
    "fallback": false,
    "explain_text": null,
    "item_count": 5,
    "trace_id": "f3be549db5284f8c"
  },
  "second_request": {
    "http_status": 200,
    "code": 0,
    "client_elapsed_ms": 33,
    "explain_available": true,
    "fallback": false,
    "explain_text_preview": "按规则分降序排列，优先推荐热门课程中得分更高的E2E免费课和AI应用开发课。",
    "explain_text_present": true,
    "item_count": 5,
    "trace_id": "ec40ac1e607041e9"
  },
  "poll_attempts": 2,
  "outcome": "cache_hit",
  "first_within_1000ms": true,
  "first_semantics_ok": true,
  "second_semantics_ok": true,
  "is_5xx": false,
  "trace_id": "f3be549db5284f8c"
}
```

> 解释异步缓存命中：首次请求主响应不等待 LLM（explainAvailable=false/fallback=false），后台重排成功后写缓存，第二次请求 explainAvailable=true/explainText 非空（G5 MAJ-01 修复语义）

#### E2E-D 埋点幂等（同 eventId 单批重复 + 重发） — ✅ PASS

```json
{
  "event_id": "m3e2e-20261204-224924-4b0a2bcd",
  "request_1": {
    "http_status": 200,
    "code": 0,
    "ack": true,
    "accepted": 1,
    "duplicated": 1
  },
  "request_2": {
    "http_status": 200,
    "code": 0,
    "ack": true,
    "accepted": 0,
    "duplicated": 2
  },
  "mysql_row_count": 1,
  "mysql_row": "4\t1\tHOME\tCLICK\t1",
  "note": "单批 2 条使用相同 eventId（position 不同）；第二次重发同批。唯一索引 uk_recommend_events_event_id 收敛。",
  "trace_id_1": "c80576abaaef420c",
  "trace_id_2": "dab8e22413ff4015"
}
```

#### E2E-E 质量台（低置信兜底 + 列表 + 指标） — ✅ PASS

```json
{
  "question": "今天天气怎么样（E2E 校验 20261204-224924）",
  "question_candidates": [
    "量子纠缠和这门课有什么关系（E2E 校验 20261204-224924）",
    "今天天气怎么样（E2E 校验 20261204-224924）"
  ],
  "attempts": [
    {
      "question": "量子纠缠和这门课有什么关系（E2E 校验 20261204-224924）",
      "http_status": 200,
      "fallback": false,
      "fallback_type": "NONE",
      "confidence": 0.52,
      "trace_id": "ff2f922133d44749"
    },
    {
      "question": "今天天气怎么样（E2E 校验 20261204-224924）",
      "http_status": 200,
      "fallback": true,
      "fallback_type": "NONE",
      "confidence": 0.44,
      "trace_id": "5f3069953bcd4b9e"
    }
  ],
  "course_id": 2,
  "chat_http_status": 200,
  "chat_code": 0,
  "chat_fallback": true,
  "chat_fallback_type": "NONE",
  "chat_confidence": 0.44,
  "chat_citation_count": 0,
  "chat_faq_count": 0,
  "chat_latency_ms": 229,
  "chat_trace_id": "5f3069953bcd4b9e",
  "quality_list_http": 200,
  "quality_total": 25,
  "quality_records_count": 5,
  "quality_trace_found": true,
  "quality_first_record": {
    "id": 25,
    "traceId": "5f3069953bcd4b9e",
    "userId": 4,
    "courseId": 2,
    "queryHash": "7bcb438df84286a3e5472b176e423069ba49d6ed6c6dfdb30c8f0bdaac24ed7e",
    "queryPreview": "今天天气怎么样（E2E 校验 20261204-224924）",
    "topSimilarity": 0.4382,
    "fallbackType": "NONE",
    "createdAt": "2026-12-04T22:53:12.175+08:00"
  },
  "metrics_http": 200,
  "metrics": {
    "chatTotal": 2,
    "fallbackCount": 15,
    "noCitationCount": 0,
    "dashscopeFailureCount": 0,
    "circuitOpenCount": 0,
    "p95LatencyMs": 2676,
    "note": "P0 诚实口径（M3 Spec §8 / D-M3-06）：fallbackCount=low_confidence_queries 区间计数（仅低置信/检索失败兜底落库的 query，非全部兜底场景）；chatTotal=ai_chat_total 计数器（自进程启动累计，含参数校验失败，非区间）；noCitationCount 恒为 0（M2 已强制无引用→兜底，不落无引用回答）；dashscopeFailureCount=答疑 ChatModel 调用失败计数（异常/超时/熔断短路；自启动累计，embedding 检索失败不计入）；circuitOpenCount=当前 OPEN 状态熔断器数量（采样快照，非区间累计；含 da…"
  },
  "metrics_missing_fields": [],
  "trace_id": "5f3069953bcd4b9e"
}
```

#### E2E-F FAQ 闭环（新增 → 低置信 FAQ 兜底 → 列表 → 删除） — ✅ PASS

```json
{
  "faq_create_http": 201,
  "faq_create_code": 0,
  "faq_id": 9,
  "faq_course_id": 2,
  "faq_pre_count": 0,
  "chat_http_status": 200,
  "chat_code": 0,
  "chat_fallback": true,
  "chat_fallback_type": "FAQ",
  "chat_faqs_count": 1,
  "chat_faq_ids": [
    9
  ],
  "test_faq_hit": true,
  "chat_confidence": 0.45,
  "chat_trace_id": "0539fe695ef44682",
  "faq_list_visible": true,
  "faq_list_total_after": 1,
  "faq_delete_http": 200,
  "faq_delete_deleted": true,
  "faq_absent_after_delete": true,
  "note": "FAQ 兜底按课程范围取 enabled FAQ（不做问题相似度匹配），故新问题也会返回已配置 FAQ 列表"
}
```

#### E2E-G AI 停机降级（推荐规则兜底 + 核心接口 + 恢复） — ✅ PASS

```json
{
  "ai_service_stopped": true,
  "recommendation_http": 200,
  "recommendation_code": 0,
  "recommendation_fallback": false,
  "recommendation_explain_available": true,
  "recommendation_item_count": 5,
  "recommendation_items": [
    {
      "courseId": 1,
      "reasonType": "RULE_HOT",
      "reason": "热门课程"
    },
    {
      "courseId": 11,
      "reasonType": "RULE_HOT",
      "reason": "热门课程"
    },
    {
      "courseId": 5,
      "reasonType": "RULE_HOT",
      "reason": "热门课程"
    },
    {
      "courseId": 12,
      "reasonType": "RULE_HOT",
      "reason": "热门课程"
    },
    {
      "courseId": 15,
      "reasonType": "RULE_HOT",
      "reason": "热门课程"
    }
  ],
  "recommendation_client_ms": 39,
  "courses_http": 200,
  "courses_code": 0,
  "courses_count": 5,
  "ai_service_restarted": true,
  "restart_seconds": 11,
  "recovery_http": 200,
  "recovery_fallback": false,
  "recovery_item_count": 5,
  "is_5xx": false,
  "trace_id": "828f59a801914722",
  "recovery_trace_id": "82bd709cf31d436f"
}
```

#### E2E-H 权限（STUDENT / 未登录访问质量台） — ✅ PASS

```json
{
  "student_identity": "register",
  "student_role": "STUDENT",
  "student_http_status": 403,
  "student_code": 2002,
  "student_trace_id": "5713f6e2b5b24f2b",
  "anonymous_http_status": 401,
  "anonymous_code": 2001,
  "anonymous_trace_id": "a477fb8aa6af4e75",
  "expected": "unauthenticated → 401/2001；authenticated STUDENT → 403/2002（按现有安全语义）",
  "trace_id": "5713f6e2b5b24f2b"
}
```

## 5. 专项证据

### 5.1 冷启动推荐（E2E-A）

- 身份：冷启动学生（register），userId=40，major=计算机科学与技术，interestTags=java,spring,微服务；GET `/api/v1/recommendations?scene=HOME&limit=5` → HTTP **200**，code=0，items=5。
- 交叉校验：已购课程 0 门（）、命中已购违规=0 条、下架违规=0 条、reasonType 非法=0 条；fallback=False，explainAvailable=False。

| courseId | title | reasonType | score | reason |
| --- | --- | --- | --- | --- |
| 1 | Java 后端实战：Spring Boot 3 与微服务 | RULE_TAG | 1 | 与你关注的标签「java、spring、微服务」匹配 |
| 2 | 数据结构与算法（校招强化） | RULE_HOT | 0.32 | 同专业热门课程（计算机科学与技术） |
| 11 | E2E 免费学习课 | RULE_HOT | 0.07 | 热门课程 |
| 14 | R2 免费课 213637 | RULE_HOT | 0.07 | 热门课程 |
| 5 | AI 应用开发：RAG 与向量检索 | RULE_HOT | 0.03 | 热门课程 |

### 5.2 行为/学习场景（E2E-B）与 LLM 解释异步缓存（E2E-C）

- E2E-B：teacher `scene=LEARNING` → HTTP **200**，items=5，reasonType 分布=RULE_HOT=5；排除已开通课程命中=0 条；fallback=False，explainAvailable=False。

| courseId | title | reasonType | score | reason |
| --- | --- | --- | --- | --- |
| 1 | Java 后端实战：Spring Boot 3 与微服务 | RULE_HOT | 0.2 | 热门课程 |
| 11 | E2E 免费学习课 | RULE_HOT | 0.07 | 热门课程 |
| 5 | AI 应用开发：RAG 与向量检索 | RULE_HOT | 0.03 | 热门课程 |
| 12 | M1.7 免费课 212216 | RULE_HOT | 0.03 | 热门课程 |
| 15 | R3 免费课 214941 | RULE_HOT | 0.03 | 热门课程 |
- E2E-C（LLM 解释异步缓存，G5 MAJ-01 修复语义）：首次 `GET /api/v1/recommendations?scene=COURSE_DETAIL&courseId=1&limit=5` HTTP **200**，客户端耗时 123ms（断言 <1000ms，主响应不等待 LLM），`explainAvailable=False`，`fallback=False`，items=5；第二次同参数请求（轮询 2 次后）HTTP **200**，客户端耗时 33ms，`explainAvailable=True`，`explainText`=非空（预览：按规则分降序排列，优先推荐热门课程中得分更高的E2E免费课和AI应用开发课。）；结论=**cache_hit**，非 5xx=True。

| 请求 | HTTP | 客户端耗时 | explainAvailable | fallback | itemCount | traceId |
| --- | --- | --- | --- | --- | --- | --- |
| 首次（缓存 miss，异步提交） | 200 | 123ms | False | False | 5 | `f3be549db5284f8c` |
| 二次（轮询 2 次后） | 200 | 33ms | True | False | 5 | `ec40ac1e607041e9` |
- 说明：首次请求立即返回规则结果并异步提交重排；后台重排在 1829 ms 完成后写入 Redis 解释缓存，第二次同参数请求命中缓存（`explainAvailable=true`/`explainText` 非空）。主响应不等待 LLM（G5 MAJ-01 修复）。

- 业务日志（同 traceId：首次响应已返回后，异步重排/缓存日志）：

```text
2026-12-04 22:53:07.738 DEBUG [f3be549db5284f8c] c.c.ai.client.InternalAiClientImpl - ai-service 调用成功 method=POST path=/internal/v1/recommend/rerank traceId=f3be549db5284f8c costMs=1855
2026-12-04 22:53:07.738 INFO [f3be549db5284f8c] c.c.r.service.RecommendReranker - recommend rerank applied traceId=f3be549db5284f8c scene=COURSE_DETAIL candidateCount=5 rankingSize=5 explainAvailable=true costMs=1856 circuitState=CLOSED
2026-12-04 22:53:07.738 INFO [f3be549db5284f8c] c.c.r.s.RecommendExplainAsyncService - recommend explain async cached traceId=f3be549db5284f8c scene=COURSE_DETAIL itemCount=5 written=true costMs=1858
```

- ai-service 日志（同 traceId，证明异步真实调用/降级）：

```text
2026-12-04T22:53:07.723+08:00 INFO [traceId:f3be549db5284f8c] 11132 --- [ai-service] [omcat-handler-5] c.c.ai.recommend.RecommendRerankService : recommend rerank completed traceId=f3be549db5284f8c scene=COURSE_DETAIL candidateCount=5 rankingSize=5 explainAvailable=true latencyMs=1829 circuitState=CLOSED
```

### 5.3 埋点幂等（E2E-D）

- eventId=`m3e2e-20261204-224924-4b0a2bcd`；单批 2 条（同 eventId，position=1/2）连发 2 次。

| 请求 | HTTP | code | ack | accepted | duplicated |
| --- | --- | --- | --- | --- | --- |
| #1 | 200 | 0 | True | 1 | 1 |
| #2（重发同批） | 200 | 0 | True | 0 | 2 |

- MySQL `recommend_events` 中该 eventId 行数=**1**（唯一索引收敛）；行内容（user_id / course_id / scene / event / position）= `4	1	HOME	CLICK	1`。
- 表总行数：清理前 0 → 用例后 1（仅 +1，幂等生效）。

请求 #1 / #2 响应原文：

```json
{"code":0,"message":"OK","data":{"ack":true,"accepted":1,"duplicated":1},"traceId":"c80576abaaef420c"}
{"code":0,"message":"OK","data":{"ack":true,"accepted":0,"duplicated":2},"traceId":"dab8e22413ff4015"}
```

### 5.4 质量台（E2E-E）

- 低置信问题（teacher，courseId=2）：HTTP **200**，fallback=True，fallbackType=NONE，confidence=0.44，citations=0，traceId=`5f3069953bcd4b9e`。

低置信候选问题尝试记录（真实模型相似度波动时自动换问题，确保触发兜底）：

| # | 候选问题 | HTTP | fallback | fallbackType | confidence | traceId |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 量子纠缠和这门课有什么关系（E2E 校验 20261204-224924） | 200 | False | NONE | 0.52 | `ff2f922133d44749` |
| 2 | 今天天气怎么样（E2E 校验 20261204-224924） | 200 | True | NONE | 0.44 | `5f3069953bcd4b9e` |

- admin `GET /api/v1/admin/ai/quality/low-confidence?page=1&pageSize=5` → HTTP **200**，total=25，records=5，含本次 traceId=True。

| id | traceId | userId | courseId | topSimilarity | fallbackType | createdAt |
| --- | --- | --- | --- | --- | --- | --- |
| 25 | `5f3069953bcd4b9e` | 4 | 2 | 0.4382 | NONE | 2026/12/4 22:53:12 |
- 低置信记录 queryHash=`7bcb438df84286a3e5472b176e423069ba49d6ed6c6dfdb30c8f0bdaac24ed7e`（sha256，非明文），queryPreview=「今天天气怎么样（E2E 校验 20261204-224924）」。
- admin `GET /api/v1/admin/ai/quality/metrics`（from..to）→ HTTP **200**；字段齐备（缺失字段=无）。

| chatTotal | fallbackCount | noCitationCount | dashscopeFailureCount | circuitOpenCount | p95LatencyMs |
| --- | --- | --- | --- | --- | --- |
| 2 | 15 | 0 | 0 | 0 | 2676 |

> metrics.note（口径）：P0 诚实口径（M3 Spec §8 / D-M3-06）：fallbackCount=low_confidence_queries 区间计数（仅低置信/检索失败兜底落库的 query，非全部兜底场景）；chatTotal=ai_chat_total 计数器（自进程启动累计，含参数校验失败，非区间）；noCitationCount 恒为 0（M2 已强制无引用→兜底，不落无引用回答）；dashscopeFailureCount=答疑 ChatModel 调用失败计数（异常/超时/熔断短路；自启动累计，embedding 检索失败不计入）；circuitOpenCount=当前 OPEN 状态熔断器数量（采样快照，非区间累计；含 da…

- ai-service 日志（同 traceId，显示兜底原因/质量数据落库路径）：

```text
2026-12-04T22:53:12.172+08:00 INFO [traceId:5f3069953bcd4b9e] 11132 --- [ai-service] [omcat-handler-7] com.campuslearn.ai.chat.ChatService : chat fallback traceId=5f3069953bcd4b9e queryHash=7bcb438df84286a3e5472b176e423069ba49d6ed6c6dfdb30c8f0bdaac24ed7e topK=5 threshold=0.5 topSimilarity=0.43817847598662907 fallbackType=NONE faqCount=0 cause=LOW_SIMILARITY circuitState=null latencyMs=229 error=null
```

### 5.5 FAQ 闭环（E2E-F）

- admin `POST /api/v1/admin/ai/faq`（question=低置信问题，courseId=2，enabled=true）→ HTTP **201**，code=0，faqId=9（此前课程 FAQ 数=0）。
- 新无关问题触发兜底：HTTP **200**，fallback=True，fallbackType=FAQ，faqs=1 条，命中本次新增 FAQ=True，traceId=`0539fe695ef44682`。
- admin FAQ 列表可见=True（total=1）；`DELETE /api/v1/admin/ai/faq/9` → HTTP **200**，deleted=True，删除后列表不存在=True。

> FAQ 兜底按课程范围取 enabled FAQ（不做问题相似度匹配），故新问题也会返回已配置 FAQ 列表

- ai-service 日志（同 traceId）：

```text
2026-12-04T22:53:12.901+08:00 INFO [traceId:0539fe695ef44682] 11132 --- [ai-service] [mcat-handler-12] com.campuslearn.ai.chat.ChatService : chat fallback traceId=0539fe695ef44682 queryHash=ecd29b03df3cee7cd2e36f8b58dd43407dc44ff2b7f121d02f619221aea99505 topK=5 threshold=0.5 topSimilarity=0.4508165389786096 fallbackType=FAQ faqCount=1 cause=LOW_SIMILARITY circuitState=null latencyMs=366 error=null
```

### 5.6 AI 停机降级（E2E-G）

- 停止 ai-service（端口 18081 已释放）→ teacher `GET /api/v1/recommendations?scene=LEARNING`：HTTP **200**（非 5xx）、items=5（规则结果，含 reasonType/reason）、`explainAvailable=True`、`fallback=False`（解释为异步缓存：AI 停机只影响解释可用性，不阻塞主响应/不空推荐）。
- ai-service 停机时 `GET /api/v1/courses`：HTTP **200**，code=0，课程 5 条（AI 故障不拖垮主站）。
- 恢复：重启 ai-service 耗时 11s，签名 health 就绪=True；恢复后推荐 HTTP **200**，fallback=False。

ai-service 停机时推荐响应原文（截断）：

```json
{"code":0,"message":"OK","data":{"items":[{"courseId":1,"title":"Java 后端实战：Spring Boot 3 与微服务","coverUrl":"https://java-ai-byp-2026-10-2.oss-cn-beijing.aliyuncs.com/26/12/01/1bdf63b2875744c493e30c401d041b7e.jpg","priceCent":9900,"reason":"热门课程","reasonType":"RULE_HOT","score":0.20},{"courseId":11,"title":"E2E 免费学习课","coverUrl":null,"priceCent":0,"reason":"热门课程","reasonType":"RULE_HOT","score":0.07},{"courseId":5,"title":"AI 应用开发：RAG 与向量检索","coverUrl":null,"priceCent":15900,"reason":"热门课程","reasonType":"RULE_HOT","score":0.03},{"courseId":12,"title":"M1.7 免费课 212216","coverUrl":null,"priceCent":0,"reason":"热门课程","reasonType":"RULE_HOT","score":0.03},{"courseId":15,"title":"R3 免费课 214941","coverUrl":null,"priceCent":0,"reason":"热门课程","reasonType":"RULE_HOT","score":0.03}],"explainText":"按规则分从高到低排序，优先推荐热门程度更高的课程。","explainAvailable":true,"fallback":false},"traceId":"828f59a801914722"}
```

### 5.7 权限（E2E-H）

| 身份 | 接口 | HTTP | code | 结论 |
| --- | --- | --- | --- | --- |
| STUDENT（register） | `GET /api/v1/admin/ai/quality/low-confidence` | 403 | 2002 | 拒绝访问（符合预期） |
| 未登录 | `GET /api/v1/admin/ai/quality/metrics` | 401 | 2001 | 拒绝访问（符合预期） |

> 安全语义：unauthenticated → 401/2001；authenticated STUDENT → 403/2002（按现有安全语义）

## 6. 数据清理与残留

| 项 | 处理 | 结果 |
| --- | --- | --- |
| 测试 FAQ | DELETE /api/v1/admin/ai/faq/9 | 已删除（并验证列表不存在） |
| 测试埋点事件 | MySQL DELETE event_id=m3e2e-20261204-224924-4b0a2bcd | 清理前行数=1，清理后行数=0 |
| 冷启动测试用户 | PATCH /api/v1/admin/users/40/status（FROZEN + confirm） | HTTP=200，status=FROZEN（无删除 API，按契约禁用；用户行保留为残留） |
| 会话 | POST /api/v1/auth/logout（teacher/admin/student） | [{"identity":"teacher","http_status":200},{"identity":"admin","http_status":200},{"identity":"cold-student","http_status":401}] |

> 说明：冷启动测试学生账号先被禁用（FROZEN）时其会话已被服务端吊销，随后 logout 返回 401/2001 属预期（非缺陷）。

**残留（如实登记）**：

- ai-service PG `low_confidence_queries`：本次低置信问题新增记录按设计**只增不删**（质量数据，不在本轮清理范围；本轮用例 E/F 各产生 1 条低置信兜底记录）。
- 冷启动测试用户：已禁用（FROZEN）但用户行保留（契约无删除用户 API）。
- Redis 低置信缓存：本次唯一测试问题写入 `ai:lowconf:*`，TTL 600s 后自动过期（不影响后续）。
- 业务 MySQL `recommend_events` 表由 Flyway V12 创建（**预期 schema 迁移**，非测试残留）；测试 event 行已删除。
- ai-service PG `faq_entries`：测试 FAQ 已删除（创建前 0 条 → 清理后 0 条）。
- 未触碰：8080 他人实例、用户未提交文件（`CampusLearn_AI_PRD.md`、`docs/resume/...`）、既有 seed 课程/语料。

## 7. 进程清理证据

- 业务端口 18080：已释放；ai-service 端口 18081：已释放；8080 监听（未被本脚本触碰）：True；保留进程：False
- 日志目录：`C:\Users\byp\AppData\Local\Temp\m3-e2e`（ai-service / business stdout+stderr、构建日志、本次执行日志、原始响应）

## 8. 未决项与风险

| 编号 | 事项 | 影响 | 处置建议 |
| --- | --- | --- | --- |
| R-1 | 解释为异步 + Redis 缓存（G5 MAJ-01 修复）：首次请求 explainAvailable=false（后台异步生成，不回填当次响应），AI 慢于异步预算/降级时后续仍为 false；真实 qwen-plus 重排约 1.5s、异步预算 3000ms 时通常第二次命中缓存 | E2E-C 验证「首次 <1s 不等待 + 二次缓存命中或降级均非 5xx」；主响应延迟与 AI 时延解耦（不再固定等 600ms） | 属 REC-03「LLM 不阻塞推荐主响应」设计；若需首次即返回解释须改同步语义（需契约/性能确认，不在本轮） |
| R-2 | 冷启动学生每次运行唯一注册，受「注册 10 次/小时/IP」限流 | 短时间内重复执行可能触发注册限流（脚本已做 admin 冷启动兜底并如实记录） | 正式复跑间隔 >6 分钟或调整 DEV 限流（仅本地） |
| R-3 | 质量指标为 P0 诚实口径（进程启动累计 / 近似 P95 / 当前熔断采样），非区间精确值 | 本 E2E 只验证接口可用与字段齐全，不校验精确数值 | 与 `Implements.md` v1.5.1 §9.2 note 一致；前端展示 note |
| R-4 | 本脚本直连 MySQL 核验/清理 recommend_events（仅测试 eventId 行），依赖本机 mysql CLI | 无业务代码影响 | 若 CI 无 mysql CLI，可改为通过管理端/测试库连接核验（登记） |
| R-5 | 8080 他人业务实例全程未触碰；本脚本仅 18080 | 无 | 保持 |
| R-6 | 低置信质量数据（ai-service PG）只增不删，本轮产生测试记录 | 质量台会保留本轮测试 query（hash/preview） | 属数据设计（审计/质量）；如需清理需新增运维脚本（不在本轮） |
| R-7 | FAQ 兜底按课程范围返回全部 enabled FAQ（不做问题相似度匹配） | 新问题兜底会返回运营配置的 FAQ 列表；本轮 faqs 命中新增 FAQ | 与 M2 §11.8.1 语义一致 |
| R-8 | 业务构建/启动使用当前工作区源码（含用户未提交 PRD/resume，不影响编译） | 构建结果随工作区变化 | 证据含 git 快照；正式门禁以 HEAD 为准 |

## 9. 复现命令

```powershell
. .\scripts\mvn-env.ps1
.\scripts\e2e-m3.ps1 -ReportPath .\docs\evidence\M3-e2e.md
# 仅调试（复用已构建 jar，正式证据不得使用）：.\scripts\e2e-m3.ps1 -SkipBuild
```

> 断言：E2E-A 需 items 非空且不含已购/下架；E2E-B 需 items 非空 + reasonType 合法 + 排除已开通；
> E2E-C 需首次 <1s 且 explainAvailable=false/fallback=false，二次请求同参数（轮询）允许缓存命中 explainAvailable=true 或降级 false，均非 5xx；E2E-D 需 accepted/duplicated 口径 + MySQL 仅 1 行；
> E2E-E 需低置信兜底 + 质量台列表非空 + 指标字段齐全；E2E-F 需 FAQ 201 + fallbackType=FAQ + faqs 非空 + 删除；
> E2E-G 需 AI 停机时推荐 200/items 非空/非 5xx + 课程 200（解释异步缓存语义）；E2E-H 需 STUDENT/匿名 401/403。

---
_本报告由 `scripts/e2e-m3.ps1` 自动生成；本次用例 8/8 PASS；原始响应 `C:\Users\byp\AppData\Local\Temp\m3-e2e\e2e-responses-20261204-224924.json`；执行日志 `C:\Users\byp\AppData\Local\Temp\m3-e2e\e2e-20261204-224924.log`。_
