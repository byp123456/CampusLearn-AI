# M4 性能压测报告（T4.6 / AC-M4-05）

> 依据：`docs/spec/M4-hardening.md` §5.3 / AC-M4-05、`AGENTS.md` §7、`CampusLearn_AI_PRD.md` §7（普通读 P95 < 300ms；AI 答疑按 PRD 口径如实记录）。
> 方式：`scripts/perf-smoke.ps1` **默认全量构建（业务 `clean package` 与 ai-service `clean package`，全测试、禁止 skip，本次运行重新构建）+ 真实启动 ai-service/业务单体 + 真实 HTTP 采样**；真实 MySQL 8 / PG(pgvector) / Redis / DashScope；不 mock、不伪造数据、不 git commit。
> G5 MAJ-01 修复：本报告一律记录 `git rev-parse HEAD`、构建起止时间、业务/ai-service 测试数、jar SHA256/大小与端口环境（§1）；默认路径重新构建并断言 jar 构建时间晚于本次运行开始，禁止旧缓存 jar 代表 HEAD。

## 1. 执行摘要

| 项 | 值 |
| --- | --- |
| 执行时间 | 2026-12-05 21:06:20 +08:00 → 2026-12-05 21:09:11 +08:00（总耗时 172s） |
| git HEAD | `8f9e1a84758113909c7bbf22738e49fa50724be3`（short `8f9e1a8`；HEAD 提交时间 2026-12-05T20:44:17+08:00） |
| 证据模式 | **FULL_BUILD（本次运行 clean package 全测试重新构建，无缓存 jar 复用）** |
| 工作区源码相对 HEAD | 业务/ai-service/pom 未提交改动 0 条（0 条=构建源码与 HEAD 一致；全部未提交改动 7 条） |
| 业务构建 | `.\mvnw.cmd -pl campuslearn-core clean package（全测试，禁止 skip）`；BUILD SUCCESS=True；耗时 67s；构建窗口 2026-12-05 21:06:23 +08:00 → 2026-12-05 21:07:31 +08:00 |
| 业务测试 | Tests run: 622，Failures: 0，Errors: 0，Skipped: 0 |
| ai-service 构建 | `cd ai-service; .\mvnw.cmd clean package（全测试，禁止 skip）`；BUILD SUCCESS=True；耗时 49s；构建窗口 2026-12-05 21:07:31 +08:00 → 2026-12-05 21:08:19 +08:00 |
| ai-service 测试 | Tests run: 319，Failures: 0，Errors: 0，Skipped: 0 |
| 业务 jar | `C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar`（60.4 MB，构建于 2026-12-05 21:07:31，sha256=`5a700903201dba42254020aeba61d42c0e9d4d2e80c8d9914f6657d4a4e310c7`） |
| ai-service jar | `C:\Users\byp\Desktop\CampusLearn AI\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar`（95.6 MB，构建于 2026-12-05 21:08:19，sha256=`9e34fb586220c99da964c92b59c14a6c7dcdee1c93b8eaeb3ca36d7a2a7746d8`） |
| 构建/HEAD 一致性 | 业务/ai-service jar 均为本次运行构建产物（fresh_build=True）；源码目录相对 HEAD 未改动=True；jar sha256 如上 |
| 服务端口 | ai-service **18081** + 业务单体 **18080**（local profile）；8080/8081 他人实例全程未触碰 |
| 启动耗时 | ai-service 9s；业务单体 9s |
| 采样配置 | 普通读每接口 30 次（串行）+ 轻并发 40 次 / 并发 4；AI 答疑 5 次；AI 降级 5 次 |
| 原始样本/日志 | `C:\Users\byp\AppData\Local\Temp\m4-perf\samples-20261205-210620.json`；日志目录 `C:\Users\byp\AppData\Local\Temp\m4-perf` |

## 2. 环境与数据量

| 项 | 值 |
| --- | --- |
| 机器 | Microsoft Windows 11 家庭中文版；12th Gen Intel(R) Core(TM) i7-12650H；内存 15.7 GB；本机同机 loopback 采样（未含网络/浏览器渲染） |
| Runtime | PowerShell 7.5.5；java version "21.0.12.1" 2026-08-18 LTS |
| JDK | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`（JDK21 版本锁定） |
| git 快照 | HEAD=`8f9e1a8`（full `8f9e1a84758113909c7bbf22738e49fa50724be3`，提交时间 2026-12-05T20:44:17+08:00）；未提交改动 7 条；业务/ai-service/pom 源码改动 0 条（只读；未 commit） |
| MySQL 业务数据量 | users=22；courses=11（上架 10）；orders=12；learning_enrollments=15；learning_chapter_progress=22 |
| PG RAG 数据量 | rag_documents=6；rag_chunks=63；faq_entries=0；low_confidence_queries=26 |
| 中间件 | MySQL 3306 / Redis 6379 / PG(pgvector) 5432 均在执行前监听（.NET TcpClient 探测） |
| 8080/8081 | 执行前 8080=LISTENING、8081=LISTENING（他人实例，本脚本全程未触碰） |

## 3. 普通读接口结果（目标：P95 < 300ms）

口径：客户端（同机 loopback）从发请求到读完响应体的耗时；nearest-rank 分位（P95 = 升序第 ⌈0.95·n⌉ 个样本）；错误样本（非 200/异常）计入错误率、不计入分位。

| 阶段 | 接口 | 认证 | 样本数 | 并发 | 错误率 | min | **P50** | **P95** | max | 均值 | 墙钟耗时 | 目标 | 结论 |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| R1 | 课程列表 GET /api/v1/courses | 公开 | 30 | 1 | 0% | 10.0 | **15.0** | **21.0** | 25.0 | 15.3 | 477ms | < 300 ms | PASS |
| R2 | 课程详情 GET /api/v1/courses/{id} | 公开 | 30 | 1 | 0% | 3.0 | **4.0** | **15.0** | 16.0 | 5.4 | 179ms | < 300 ms | PASS |
| R3 | 我的学习 GET /api/v1/learning/courses | 登录(teacher_dev) | 30 | 1 | 0% | 8.0 | **10.0** | **17.0** | 19.0 | 11.0 | 345ms | < 300 ms | PASS |
| R4 | 推荐 GET /api/v1/recommendations?scene=HOME | 登录(teacher_dev) | 30 | 1 | 0% | 11.0 | **14.0** | **20.0** | 32.0 | 14.9 | 464ms | < 300 ms | PASS |
| R5 | 轻并发 GET /api/v1/courses（并发 4） | 公开 | 40 | 4 | 0% | 10.0 | **15.0** | **41.0** | 42.0 | 19.2 | 199ms | < 300 ms | PASS |
| R6 | AI 停机期间核心读 GET /api/v1/courses | 公开 | 10 | 1 | 0% | 5.0 | **6.0** | **9.0** | 9.0 | 6.4 | 69ms | < 300 ms | PASS |

**目标对比（AC-M4-05）**：6/6 个普通读阶段 P95 < 300ms 且错误率 0% → **PASS**。
普通读最差 P95 = 41.0 ms（R5 / 轻并发 GET /api/v1/courses（并发 4））。


## 4. AI 答疑实测（真实 DashScope；有限采样，控制费用）

采样问题：`二叉树的层序遍历如何实现？如果需要按层处理，应该怎样改造队列循环？`（courseId=2，teacher_dev 已开通）；每样本为业务 POST /api/v1/ai/chat 非流式完整链路（业务 → ai-service → 检索 → DashScope）。

| # | HTTP | code | 客户端耗时 | fallback | fallbackType | citations | confidence | 答案长度 | traceId |
| ---: | ---: | ---: | ---: | --- | --- | ---: | ---: | ---: | --- |
| 1 | 200 | 0 | 5451 ms | False | NONE | 1 | 0.66 | 303 | `720dd0ee4c15423e` |
| 2 | 200 | 0 | 4559 ms | False | NONE | 1 | 0.66 | 253 | `defb5dbe92f64e08` |
| 3 | 200 | 0 | 4525 ms | False | NONE | 1 | 0.66 | 253 | `dd08f5f111b04a30` |
| 4 | 200 | 0 | 5274 ms | False | NONE | 1 | 0.66 | 292 | `5d28b03b941541a9` |
| 5 | 200 | 0 | 5307 ms | False | NONE | 1 | 0.66 | 303 | `12f106d731164587` |

**AI 答疑汇总**：n=5，成功 5，P50=5274.0 ms，P95=5451.0 ms（nearest-rank）；兜底 0 次，有引用 5 次。

AI 口径说明（如实记录，不粉饰）：

- PRD §7 原型目标为「AI 答疑首 token < 3s」，但 M2 阶段 SSE 流式列为 P1 未实现，当前为非流式一次性返回；因此本节时延是「完整答案生成 + 检索 + 传输」的端到端耗时，不能与首 token 目标直接比较（M2 评测 P50≈7.3s / P95≈11.4s，同样口径）。
- 单次耗时主要来自 DashScope qwen-plus 生成（非本机业务代码）；业务侧对 ai-service 的 read 超时 25s、ai-service 对 DashScope read 超时 20s 是分层保护，不是性能目标。
- 兜底/低置信路径（FAQ/AI_BUSY）在业务侧立即返回，时延远低于正常生成路径，见第 5 节。

## 5. AI 降级链路采样（停 ai-service；AC-M4-06）

操作：`Stop-Process` 停止本次启动的 ai-service（PID 由脚本记录）→ 等待端口关闭 → 对业务 `POST /api/v1/ai/chat` 采样。

| # | HTTP | code | 客户端耗时 | fallback | fallbackType | citations | 期望（200+AI_BUSY） | traceId |
| ---: | ---: | ---: | ---: | --- | --- | ---: | --- | --- |
| 1 | 200 | 0 | 31 ms | True | AI_BUSY | 0 | True | `82f113f55dac45e3` |
| 2 | 200 | 0 | 13 ms | True | AI_BUSY | 0 | True | `9bbcd49251ff4c8c` |
| 3 | 200 | 0 | 11 ms | True | AI_BUSY | 0 | True | `911a60be93f7450d` |
| 4 | 200 | 0 | 9 ms | True | AI_BUSY | 0 | True | `8e120a2372734115` |
| 5 | 200 | 0 | 12 ms | True | AI_BUSY | 0 | True | `f446fa383ff64f74` |

**降级结论**：5/5 样本满足「HTTP 200 + fallback=true + fallbackType=AI_BUSY + citations=0」，P95=31.0 ms；业务未抛 5xx（AC-M2-08 / AC-M4-06）。
**主站核心 API 不受 AI 故障影响**：GET /api/v1/courses 在 ai-service 停机期间 n=10，错误率 0%，P50=6.0 ms，P95=9.0 ms → PASS。

## 6. 结论、限制与残留风险

1. **性能目标（AC-M4-05）**：普通读 6/6 阶段 P95 < 300ms，通过。
2. **采样口径限制**：单机 loopback、客户端侧计时、原型数据量（见 §2）；不覆盖网络抖动、浏览器渲染、多机分布式与长时间稳定性（未做 soak/持续压测）。
3. **并发规模限制**：轻并发仅 4 并发 × 40 请求，用于暴露明显锁/池化问题，不代表生产容量；Hikari 连接池 maximum-pool-size=10、Tomcat 默认线程池均为本机共享。
4. **AI 成本限制**：真实 DashScope 采样仅 5 次（避免费用）；结论只能说明量级，不构成统计显著的质量评测（质量评测见 `docs/evidence/M2-eval-report.md`）。
5. **Redis/DB 降级场景**不在本脚本范围（避免破坏环境，且**未实测**）：AI 降级与 Redis/DB/DashScope 故障语义见 `scripts/drill-ai-outage.ps1` / `docs/evidence/M4-drills.md` 的 runbook（runbook-only，不得视为已验证）。
6. **8080/8081 保护**：本次仅在 18080/18081 启动；脚本按 PID 停止自己启动的进程，不触碰他人实例。
7. **证据基线**：本次由工作区源码全量构建（业务 2026-12-05 21:06:23 +08:00 → 2026-12-05 21:07:31 +08:00；ai-service 2026-12-05 21:07:31 +08:00 → 2026-12-05 21:08:19 +08:00），构建时业务/ai-service 测试汇总见 §1，jar sha256 见 §1；源码目录相对 HEAD `8f9e1a8` 未改动=True。

## 7. 清理与证据位置

- 业务端口 18080 已释放=True；ai-service 端口 18081 已释放=True。
- 8080 执行后监听=True、8081 执行后监听=True（他人实例，未被本脚本停止）。
- 原始样本：`C:\Users\byp\AppData\Local\Temp\m4-perf\samples-20261205-210620.json`
- 运行日志：`C:\Users\byp\AppData\Local\Temp\m4-perf\perf-20261205-210620.log`
- 构建日志：业务 `C:\Users\byp\AppData\Local\Temp\m4-perf\build-business-20261205-210620.log`；ai-service `C:\Users\byp\AppData\Local\Temp\m4-perf\build-ai-service-20261205-210620.log`
- 服务日志：业务 `C:\Users\byp\AppData\Local\Temp\m4-perf\business-20261205-210620.out.log` / ai-service `C:\Users\byp\AppData\Local\Temp\m4-perf\ai-service-20261205-210620.out.log`

## 8. 复现命令

```powershell
# 正式证据（默认全量构建 + 全测试；8080/8081 不触碰）
.\scripts\perf-smoke.ps1

# 自定义端口/采样规模/报告路径
.\scripts\perf-smoke.ps1 -BizPort 18080 -AiPort 18081 -Samples 20 -Concurrency 4 -ConcurrentRequests 40 -AiSamples 5 -ReportPath docs/evidence/M4-perf.md

# 仅调试：复用已构建 jar（正式证据不得使用，必须在报告中注明）
.\scripts\perf-smoke.ps1 -SkipBuild
```

