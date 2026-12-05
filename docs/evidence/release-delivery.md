# M4 T4.1 交付包 + Release 文档（证据，2026-12-05）

> 任务：M4 硬化 T4.1「交付包 + release 文档」（M4 Spec v0.1 / Plan T4.1；决策 D-M4-01）。
> 本轮（G5 MAJ-04/05 处置）：补齐 **M4 第 4 个交付 zip**、更新打包脚本（M4 profile / 冻结保护 / `-VerifyOnly`）、
> 更新 `delivery/README.md` 与演示/答辩材料、新增本 M4 证据章节。
> 背景：G7 已批准 M1.8 / M2 / M3 发布（2026-12-05，快照 HEAD `ebbafa8`）；M4 G1 已批准；G4 PASS、G5 APPROVE WITH FINDINGS；
> **M4 G6/G7 尚未完成**（本 M4 包为 G7 前候选包）。
> 基线：M4 打包快照 HEAD `7e3587f269d97c257406bec98d5796d845502eb5`（`7e3587f`，`master`，G5 r2 修复轮），
> M4 实现窗口 `ebbafa8..8f9e1a8`（G4 代码基线；文档/打包修复在 8f9e1a8 之后）。
> 约束：**未 git commit**；本轮只写 `scripts/package-delivery.ps1`、`delivery/README.md`、`delivery/*.zip`（gitignored）、
> 本证据、`docs/demo/M4-demo-script.md`、`docs/demo/M4-defense-outline.md`；不改源码/契约/M4 Spec/用户文件；
> 未触碰用户未提交的 `CampusLearn_AI_PRD.md` 修改与 `docs/resume/` 删除状态。
> 执行环境：Windows 11 + PowerShell **7.5.5** + git **2.56.0.windows.2**；打包不跑 mvn/npm，测试数字取自 G4 在 `8f9e1a8` 的回执。

## 1. 结论摘要

| 项 | 结果 |
| --- | --- |
| 交付包脚本 | `scripts/package-delivery.ps1` 扩展：M4 profile（默认 `-Milestones M4`）、M1.8/M2/M3 冻结保护、`-VerifyOnly` 只读校验、`-Force` 覆盖保护、6 文件工作区白名单 |
| 交付包 | **4 个**：M1.8 / M2 / M3（冻结于 HEAD `ebbafa8`，SHA256 与历史发布证据一致，**未重打包**）+ **M4（HEAD `7e3587f`）** |
| M4 zip | `delivery/CampusLearn-AI-M4-20261205.zip`：**2,755,578 bytes（2.63 MB）** / **938 条目** / MANIFEST **936 行** / 压缩前 **6,928,873 bytes（约 6.54 MiB）** / SHA256 `1ef13858…55887` |
| 自校验 | 4 包全部 PASS：禁止项 **0**、密钥明文命中 **0**、MANIFEST 不一致 **0**（M4 扫描文本 936 个） |
| 独立复核 | 用与脚本无关的独立 PowerShell 片段重算 4 包 SHA256/条目/禁止项/MANIFEST/密钥：全 PASS；M1.8/M2/M3 SHA256 未变化 |
| 确定性 | M4 同一 HEAD / 同一 README 快照 / 同一 `-Date 20261205` 连续生成两轮，SHA256 **完全一致**（`1ef13858…55887`，两轮均 2,755,578 bytes） |
| 冻结保护 | 重打包 M1.8/M2/M3 被脚本拒绝（exit 1）；M4 同名包未加 `-Force` 被拒绝（exit 1） |
| release 文档 | `delivery/README.md` 更新：4 包清单（含 M4 SHA256/大小）、M4 基线（622/319/491 + Edge 5/5 + 契约 v1.5.2 + Flyway V1–V12）、M4 已知限制/G7 待签项、包内 README 占位说明与历史计数勘误 |
| 演示/答辩 | 新增 `docs/demo/M4-demo-script.md`（5–10 分钟分镜：登录→购买→学习→AI 引用/兜底→推荐→管理端→停 AI 降级→恢复）、`docs/demo/M4-defense-outline.md`（架构/幂等/事务/RAG/韧性/推荐/测试门禁/限制/P1） |
| 未提交 | ✅ 未执行任何 `git commit`；未触碰 8080/8081 用户进程；未打印任何密钥 |

## 2. 交付要求对照

| 要求 | 状态 | 证据 |
| --- | --- | --- |
| 脚本支持 M4 里程碑 | ✅ | §4（M4 profile：622/319/491 + Playwright Edge 5/5 + G6/G7 未完成状态） |
| M4 zip 基于当前 HEAD `7e3587f` 全量工作树 | ✅ | §5（HEAD 935 已跟踪文件 → 白名单 932 + 6 工作区交付文件） |
| 仍排除 `.env*`/target/node_modules/dist/logs/用户未提交 PRD 变更/resume 删除项 | ✅ | §6.2（禁止项=0）、§8 |
| 确定性 + BUILD-INFO/MANIFEST/SHA256 | ✅ | §5.5（两轮 SHA 一致）、§5.4（BUILD-INFO/MANIFEST 字段） |
| 不覆盖已发布 M1.8/M2/M3 zip（快照 ebbafa8 不变） | ✅ | §4.2（冻结保护拒绝重打包）、§6.1（SHA256 与历史值一致） |
| 生成 M4 zip 并记录 SHA256/大小/文件数 | ✅ | §3、§5 |
| 校验禁止项=0、MANIFEST 一致、密钥扫描 0 | ✅ | §6.2–§6.5（脚本自校验 + 独立复核） |
| 更新 `delivery/README.md`（4 包/基线/占位说明/限制与 G7 待签） | ✅ | §7.1 |
| 更新本证据（M4 zip/4 包对比/校验/HEAD 与测试基线） | ✅ | 本文件 |
| 新增演示脚本与答辩提纲 | ✅ | §7.2（`docs/demo/`） |
| 只写允许文件、不改源码/契约/用户文件、不 commit | ✅ | §9、§6.6（工作区快照） |

## 3. 交付包清单（2026-12-05，4 个）

| 里程碑 | 文件名（`delivery/`） | 快照 HEAD | 大小（bytes） | 显示 | SHA256 | zip 条目 | MANIFEST 行 | 压缩前 bytes |
| --- | --- | --- | ---: | --- | --- | ---: | ---: | ---: |
| M1.8 | `CampusLearn-AI-M1.8-20261205.zip` | `ebbafa8` | 2,548,350 | 2.43 MB | `6cb8dfae52eb7d953f56b467c06c3ba6d0b616a09c34fb266e2d14ac6fa6333f` | 911 | 910 | 6,378,319 |
| M2 | `CampusLearn-AI-M2-20261205.zip` | `ebbafa8` | 2,548,345 | 2.43 MB | `4a1da901c2069240cd017b1ca3c26f4678a485eafd372c9a1228c27147551470` | 911 | 910 | 6,378,315 |
| M3 | `CampusLearn-AI-M3-20261205.zip` | `ebbafa8` | 2,548,349 | 2.43 MB | `0e0c0d952388c992f82cfb7abd37ac4a2057b28b8bc3d3d4e4d2c6b4e382669a` | 911 | 910 | 6,378,315 |
| **M4** | `CampusLearn-AI-M4-20261205.zip` | **`7e3587f`** | **2,755,578** | **2.63 MB** | **`1ef13858c92b007f1ca193216b717a948be54d2f94bebc3f0021fc7d71355887`** | **937** | **936** | **6,928,873** |

- M1.8/M2/M3：**冻结发布包**，本轮仅只读校验（`-VerifyOnly`），**未重新生成**；SHA256/大小/条目数与本文件历史记录完全一致；
- M4：**G7 前候选包**。内容 = `git HEAD 7e3587f` 提交快照 + 6 个白名单工作区交付文件；
  每包内置 `BUILD-INFO.md` 与 `MANIFEST.sha256`（离线可校验，不依赖包内 README 清单表）；
- 历史留档包保持原样：`CampusLearn-AI-M1-20261201.zip`（740,204 bytes，`a93f816f…d2d1cc`）、
  `CampusLearn-AI-M1.7-20261201.zip`（907,602 bytes，`76732e56…298811`）。

### 3.1 四包对比

| 维度 | M1.8 / M2 / M3（冻结） | M4（本轮新增） |
| --- | --- | --- |
| 快照 HEAD | `ebbafa8`（M4 前发布基线，**不含 M4 硬化改动**） | `7e3587f`（含 M4 安全硬化/Playwright/压测演练/交付脚本与 G5 r2 文档修复） |
| 发布状态 | 2026-12-05 G7 已批准发布（同批） | G1 批准、G4 PASS、G5 findings，**G6/G7 未完成**（候选包） |
| BUILD-INFO 测试基线 | 业务 558 / ai 319 / 前端 491；E2E 8/8·5/5·51/51 | 业务 **622** / ai **319** / 前端 **63 files·491 tests**；Playwright **5/5（Edge）** |
| 内容差异 | 三包内容一致，仅 BUILD-INFO 里程碑标注不同 | 以 `git diff ebbafa8..8f9e1a8`（6 commits / 49 files）增量 + 工作区 6 个交付文件 |
| 包内 README 清单表 | 旧快照占位，且历史计数写作 910/908（实际 911/909，见 §6.6 勘误） | 占位（M4 行 `（打包后回填）`），外部 README 已回填权威值 |
| 文件条目 | 911（909 内容 + 2 元数据） | 937（936 内容 + 2 元数据；额外含 8 个 Playwright E2E 文件、6 个白名单工作区交付文件） |
| 可重打包 | 否（脚本拒绝，发布证据依赖 SHA256） | 是（需 `-Force`，重打会因 README 回填产生新 SHA256） |

## 4. 打包脚本 `scripts/package-delivery.ps1`（本轮扩展）

### 4.1 新增能力

| 能力 | 行为 |
| --- | --- |
| M4 里程碑 profile | `$MilestoneProfiles['M4']`：HEAD 取打包时 git HEAD（本次 `7e3587f`）、622/319/491/Edge 5/5、契约 v1.5.2、Flyway V1–V12+V1–V3、G6/G7 未完成状态；默认 `-Milestones M4` |
| 冻结包保护 | `M1.8/M2/M3` 标记 `Frozen=$true`：生成模式直接报错「已冻结发布，禁止重打包」；仅 `-VerifyOnly` 可读校验 |
| `-VerifyOnly` 只读模式 | 不写 staging、不生成/覆盖 zip；校验禁止项/MANIFEST/密钥/必需条目；冻结包额外比对发布证据的 SHA256/大小/条目数/MANIFEST 行数/压缩前大小 |
| `-Force` 覆盖保护 | M4 同名包已存在且未加 `-Force` 时拒绝覆盖；`-Force` 用于重新生成/确定性验证 |
| 工作区白名单扩展 | M4 追加：`docs/demo/M4-demo-script.md`、`docs/demo/M4-defense-outline.md`、`docs/evidence/M4-g4-verification.md`、`docs/reviews/M4-review.md`（缺失可选文件告警跳过；`delivery/README.md` 为硬性要求） |
| 白名单修正 | `frontend/e2e/*`（M4 Playwright 用例/配置）纳入交付；否则 M4 包会缺失关键路径 E2E 源码（首轮生成发现后修正） |
| 兼容性 | `-Milestones M1.8,M2,M3` 逗号串在 `pwsh -File` 下自动拆分为数组（避免单串误判） |
| BUILD-INFO 增强 | 按 profile 生成测试基线/发布门禁/环境红门禁；列出工作区追加文件；写明 M4 候选包与已知限制；说明包内 README 为占位快照 |

### 4.2 内容来源（M4）

1. **主体 = git HEAD 提交内容**：`git ls-tree -r -z --name-only HEAD` + `git archive --format=zip HEAD`；
   工作区其它未提交改动（用户 PRD 修改、`docs/resume/` 删除、并行 MAJ-01 修复中的
   `scripts/perf-smoke.ps1` / `scripts/drill-ai-outage.ps1` / `docs/evidence/M4-perf.md` 等）**不进入** M4 包（取 HEAD 版本）；
2. **追加 6 个白名单工作区交付文件**（本任务交付物，可能尚未提交）：`scripts/package-delivery.ps1`、
   `delivery/README.md`、`docs/demo/M4-demo-script.md`、`docs/demo/M4-defense-outline.md`、
   `docs/evidence/M4-g4-verification.md`、`docs/reviews/M4-review.md`；
3. **硬排除**：`.env*`、`.git/`、`target/`、`node_modules/`、`dist/`、`logs/`、`delivery/*.zip`、`docs/resume/`、
   `*.log`、`*.pid`、IDE/临时文件；
4. **每包生成**：`BUILD-INFO.md` + `MANIFEST.sha256`（按路径排序、`<sha256>  <相对路径>`、UTF-8 无 BOM、LF、不登记自身）；
5. **确定性**：条目按路径排序、条目时间统一 = HEAD 提交时间（2026-12-05T20:44:17+08:00）、固定压缩级别；
6. **安全**：staging 建在系统临时目录并 finally 清理；不执行 git commit、不修改源码。

### 4.3 生成后自校验（任一失败即报错）

1. zip 条目数 = 936 内容 + 2 元数据、压缩前总大小 = 期望、zip SHA256 输出；
2. 必需条目 `BUILD-INFO.md` / `MANIFEST.sha256` 存在；无绝对路径 / `..`；
3. 禁止项 = 0（`.env*`、target、node_modules、dist、logs、docs/resume、`.git`、delivery/*.zip、`*.log|*.pid`）；
4. MANIFEST 逐文件核对：格式错误 / 缺失 / 哈希不一致 / 未登记 = 0，行数 = 条目数−1；
5. 密钥明文抽查（扫描打包文本内容）：`sk-` 长串 / `AKIA…` / PEM 私钥块命中 = 0（只输出计数与文件名，不打印值）。

## 5. M4 zip 生成记录

### 5.1 命令

```powershell
# 最终生成（两轮，用于确定性验证；第 2 轮覆盖第 1 轮）
pwsh -NoProfile -File .\scripts\package-delivery.ps1 -Milestones M4 -Date 20261205 -Force
pwsh -NoProfile -File .\scripts\package-delivery.ps1 -Milestones M4 -Date 20261205 -Force

# 只读校验（不生成/不覆盖）
pwsh -NoProfile -File .\scripts\package-delivery.ps1 -VerifyOnly -Milestones M1.8,M2,M3,M4 -Date 20261205

# 保护验证（预期失败，exit 1）
pwsh -NoProfile -File .\scripts\package-delivery.ps1 -Milestones M1.8 -Date 20261205    # 冻结包拒绝重打包
pwsh -NoProfile -File .\scripts\package-delivery.ps1 -Milestones M4 -Date 20261205       # 同名包需 -Force
```

### 5.2 执行回显摘要

| 项 | 值 |
| --- | --- |
| 仓库根 | `C:\Users\byp\Desktop\CampusLearn AI` |
| HEAD | `7e3587f269d97c257406bec98d5796d845502eb5`（`7e3587f`，master；`fix: use current head in m4 delivery`，2026-12-05） |
| HEAD 已跟踪文件 | **933** |
| 白名单收录 / 剔除 | **930 / 3**（剔除：`docs/resume/CampusLearnAI-resume.md`、`frontend/.env.development`、`frontend/.env.production`） |
| 工作区追加文件 | 6 个（脚本 52.2 KB、delivery/README.md 24.3 KB、演示 23.9 KB、答辩 20.6 KB、G4 回执 32.1 KB、G5 审查 38.6 KB）；`scripts/package-delivery.ps1` 与 HEAD 同路径，按工作区版本覆盖 |
| staging 交付文件 | **936 个 / 6.42 MB**（压缩前总 6,928,873 bytes 含 2 元数据文件） |
| 契约（动态读取） | `Implements.md` v1.5.2 / `docs/openapi/v1.yaml` v1.5.2 |
| Flyway（动态读取） | 业务 V1–V12（12 个迁移）；ai-service V1–V3（3 个迁移） |
| M4 包结果 | 2,755,578 bytes / 938 条目 / MANIFEST 936 行 / 压缩前 6,928,873 bytes / SHA256 `1ef13858…55887` |
| 工作区快照（打包时） | 已跟踪改动 **5** 条 + 未跟踪 **3** 条：用户 PRD `M`、`docs/resume/` `D`、并行 MAJ-01 修复中的 `scripts/drill-ai-outage.ps1` `M`、`scripts/perf-smoke.ps1` `M`、`scripts/package-delivery.ps1` `M`；未跟踪 `docs/demo/`、`docs/evidence/M4-g4-verification.md`、`docs/reviews/M4-review.md`。除白名单交付文件外均未进入 M4 包 |

> 生成过程中发现并修正：①首轮白名单未含 `frontend/e2e/*`（Playwright 用例未入包，929 条目），修正后重新生成（938 条目）；
> ②打包后修正了演示脚本 §2.4 一处命令（未定义变量），按「恢复打包前 README 快照 → 重新生成两轮 → 再回填 README」流程重打并复核；
> 最终交付值以本节两轮一致的 `1ef13858…` 为准。

### 5.3 构建与测试基线（打包不执行构建，取自 G4 在 `8f9e1a8` 的回执）

| 项 | 结果 | 证据 |
| --- | --- | --- |
| 业务五条命令 | `clean compile` / `test` / `verify` / `clean package` 全 BUILD SUCCESS；**622 / 0 / 0 / 0**（连续 5 轮 622 全绿） | `docs/evidence/M4-g4-verification.md` §3 |
| ai-service | `clean verify` BUILD SUCCESS；**319 / 0 / 0 / 0**（54 类） | 同上 §4 |
| 前端 | `type-check` PASS；`npm test` **63 files / 491 tests PASS**；`build` PASS（dist 无 mock-pay） | 同上 §5 |
| Playwright E2E | **5/5 PASS（23.0s）**，系统 Edge `msedge` channel（chromium 环境阻塞已登记） | 同上 §6、`docs/evidence/M4-e2e.md` |
| 契约 / Flyway | 契约 v1.5.2；业务 Flyway V1–V12、ai-service V1–V3 | 打包脚本动态读取 |

### 5.4 包内 `BUILD-INFO.md`（M4，抽查）

- 打包内容基线：`git HEAD 7e3587f 全量工作树（含 M4 安全硬化/Playwright/压测演练/交付脚本与 G5 r2 修复）`；
- 测试基线：业务 622（连续 5 轮 622/0/0/0）、ai-service 319（54 类）、前端 63 files·491 tests、Playwright 5/5（Edge）；
- 接口契约 v1.5.2；Flyway V1–V12 / V1–V3；
- 发布门禁/G7 状态：`M4 G1 已批准；G4 PASS（WITH RISKS）；G5 APPROVE WITH FINDINGS；G6/G7 尚未完成——本包为 G7 前候选交付包，不代表已发布`；
- 内容来源：`git HEAD 7e3587f 提交快照 + 6 个白名单工作区交付文件`，并列出 6 个文件路径；
- 已知限制：MAJ-01 证据二进制、Redis/DB/DashScope 未实测、Testcontainers 未落地、Redis 3.2、Edge 替代、OSS 公共读、CSP/token P1、
  根 README/process 待更新等；并说明包内 `delivery/README.md` 清单表为占位快照。

### 5.5 确定性验证

同一 HEAD、同一 README 快照、同一 `-Date 20261205` 连续生成两轮（均 `-Force` 覆盖）：

| 轮次 | 生成时间 | 大小（bytes） | SHA256 | 条目 |
| --- | --- | ---: | --- | ---: |
| 第 1 轮 | 2026-12-05 21:11:20 | 2,755,578 | `1ef13858c92b007f1ca193216b717a948be54d2f94bebc3f0021fc7d71355887` | 937 |
| 第 2 轮 | 2026-12-05 21:11:34 | 2,755,578 | `1ef13858c92b007f1ca193216b717a948be54d2f94bebc3f0021fc7d71355887` | 937 |
| 一致性 | — | ✅ 相同 | ✅ 完全相同 | ✅ 相同 |

> 注：打包后 `delivery/README.md` 已回填 M4 行（SHA256/大小），因此**再次重打会产生新 SHA256**；
> 确定性结论仅适用于「同一 README 快照」的两次生成。如需重打，必须同步更新 `delivery/README.md` §2 与本证据 §3/§6。

## 6. 校验结果

### 6.1 4 包文件级（独立重算，不复用脚本逻辑）

| 里程碑 | 大小（bytes） | SHA256（`Get-FileHash`） | 条目 | 目录条目 | 压缩前 bytes | 与发布记录一致 |
| --- | ---: | --- | ---: | ---: | ---: | --- |
| M1.8 | 2,548,350 | `6cb8dfae52eb7d953f56b467c06c3ba6d0b616a09c34fb266e2d14ac6fa6333f` | 911 | 0 | 6,378,319 | ✅（冻结包未变化） |
| M2 | 2,548,345 | `4a1da901c2069240cd017b1ca3c26f4678a485eafd372c9a1228c27147551470` | 911 | 0 | 6,378,315 | ✅（冻结包未变化） |
| M3 | 2,548,349 | `0e0c0d952388c992f82cfb7abd37ac4a2057b28b8bc3d3d4e4d2c6b4e382669a` | 911 | 0 | 6,378,315 | ✅（冻结包未变化） |
| M4 | 2,755,578 | `1ef13858c92b007f1ca193216b717a948be54d2f94bebc3f0021fc7d71355887` | 937 | 0 | 6,928,873 | ✅（本证据 §3） |

### 6.2 禁止项检查（zip 内逐条目独立扫描）= 0

4 包逐条目扫描以下禁止项，命中 **0**：

| 禁止项 | M1.8 | M2 | M3 | M4 |
| --- | ---: | ---: | ---: | ---: |
| `.env` / `.env.*` | 0 | 0 | 0 | 0 |
| `target/`、`node_modules/`、`dist/`、`logs/` | 0 | 0 | 0 | 0 |
| `docs/resume/` | 0 | 0 | 0 | 0 |
| `.git/` | 0 | 0 | 0 | 0 |
| `delivery/*.zip` | 0 | 0 | 0 | 0 |
| `*.log` / `*.pid` | 0 | 0 | 0 | 0 |

### 6.3 `MANIFEST.sha256` 独立校验 = 0 不一致

用与打包脚本无关的独立 PowerShell 片段（读取 zip 条目 → 重算 SHA256 → 逐行比对 MANIFEST）复核：

| 里程碑 | MANIFEST 行数 | 缺失 | 哈希不一致 | 格式错误 | 未登记 |
| --- | ---: | ---: | ---: | ---: | ---: |
| M1.8 | 910 | 0 | 0 | 0 | 0 |
| M2 | 910 | 0 | 0 | 0 | 0 |
| M3 | 910 | 0 | 0 | 0 | 0 |
| M4 | 936 | 0 | 0 | 0 | 0 |

### 6.4 密钥明文抽查 = 0

| 项 | 结果 |
| --- | --- |
| M4 扫描文本条目数 | 935（938 条目 − 2 个 maven-wrapper.jar 二进制） |
| 命中模式 | `sk-` 长串（≥16 位）/ `AKIA…` AWS Key / PEM 私钥块 |
| 命中数 | **0**（只输出计数与文件名，未打印任何值） |
| 交叉验证 | `git grep` HEAD 全树同模式 0 命中；`.env.local` 不在 HEAD/4 包内 |

### 6.5 脚本 `-VerifyOnly` 回显（4 包）

```text
[OK] CampusLearn-AI-M1.8-20261205.zip：2.43 MB / 911 个文件 / SHA256 6cb8dfae…（冻结包，SHA/大小/条目数与发布证据一致）
[OK] CampusLearn-AI-M2-20261205.zip：2.43 MB / 911 个文件 / SHA256 4a1da901…（冻结包，SHA/大小/条目数与发布证据一致）
[OK] CampusLearn-AI-M3-20261205.zip：2.43 MB / 911 个文件 / SHA256 0e0c0d95…（冻结包，SHA/大小/条目数与发布证据一致）
[OK] CampusLearn-AI-M4-20261205.zip：2.63 MB / 938 个文件 / SHA256 1ef13858…（未发布候选包，仅结构完整性校验）
[OK] 只读校验通过：禁止项 = 0、密钥明文命中 = 0、MANIFEST 全量一致；冻结包 SHA256/大小/条目数与发布证据一致
```

保护验证（预期失败）：

```text
# 重打包 M1.8 → exit 1
以下里程碑已冻结发布（HEAD ebbafa8，2026-12-05 G7），禁止重打包（会改变已发布 SHA256）：M1.8；请使用 -VerifyOnly -Milestones M1.8 只读校验。
# 无 -Force 重生成 M4 → exit 1
[M4] 已存在同名交付包：CampusLearn-AI-M4-20261205.zip。重跑/确定性验证请显式加 -Force（将覆盖），避免误覆盖已交付文件。
```

### 6.6 M4 内容抽查（人工 + 独立脚本）

| 项 | 结果 |
| --- | --- |
| 必需条目 | `BUILD-INFO.md`、`MANIFEST.sha256`、`delivery/README.md` 均存在 |
| 演示/答辩材料 | `docs/demo/M4-demo-script.md`、`docs/demo/M4-defense-outline.md` 存在 |
| G4/G5 记录 | `docs/evidence/M4-g4-verification.md`、`docs/reviews/M4-review.md` 存在 |
| Playwright | `frontend/playwright.config.ts`、`frontend/e2e/{auth,courses,recommend,ai-chat,admin-ai}.spec.ts` 等 8 文件存在 |
| M4 证据 | `docs/evidence/self-M4-security.md`、`M4-perf.md`、`M4-drills.md`、`M4-e2e.md`、`M4-observability.md` 存在 |
| Flyway | 业务 V1–V12、ai-service V1–V3 连续 |
| 顶层条目分布 | `campuslearn-core` 443、`ai-service` 194、`frontend` 165、`docs` 109、`scripts` 10、`.mvn` 2、`delivery` 1、根文件 13 = **937** |
| 包内 `delivery/README.md` | 为打包前快照，§2 M4 行显示 `**（打包后回填）**`（占位），且其 §2 M1.8/M2/M3 行仍为历史数值；**权威值以包外 README 与本证据为准** |
| 包内 `BUILD-INFO.md` | 见 §5.4 抽查，含 M4 测试基线/契约/Flyway/G6-G7 未完成状态/工作区追加文件清单/已知限制 |
| 工作区追加文件 SHA256（与 MANIFEST 一致） | 见 §6.7 |

**包内 README 历史计数勘误（G5 MAJ-04 指出）**：M1.8/M2/M3 包内 README 快照写「910 个文件（908+2）」，
与实际 **911 条目（909+2，MANIFEST 910 行）**不符；本轮已在外部 `delivery/README.md` §10 与 `BUILD-INFO.md` 说明
「包内快照占位、不作权威值」，冻结包本身**未重打包**（保持发布 SHA256 不变）。

### 6.7 工作区白名单交付文件 SHA256（M4 包内/包外一致）

| 文件 | 大小（bytes） | SHA256 |
| --- | ---: | --- |
| `scripts/package-delivery.ps1` | 53,421 | `dea0c44c7701c25e8e4c2c60f899c08d8d9bc927b06dafa4247dc175993abb9c` |
| `delivery/README.md`（打包前快照） | 24,892 | `2488d293e5e32d908fad240f8abd6f2d83b9ef25eb5f0f05de4f069e8232d290` |
| `docs/demo/M4-demo-script.md` | 24,418 | `8c0d9c640a315b9729b67708df7352dc4bc60d65bda738a88d00ddcb06c19114` |
| `docs/demo/M4-defense-outline.md` | 21,144 | `102fff1167caefca7b0bc5ceeeeee166c9af0c4a4b9c8ed96c51633e98e4c3f3` |
| `docs/evidence/M4-g4-verification.md` | 32,870 | `2edc07235bcea431ffbfd90c0d27130d9dc596c215934e1244f4eb6f7119f920` |
| `docs/reviews/M4-review.md` | 39,555 | `9ef33efe27d17afbf6efb723ab6c5cb26d30d8653b2334597c51475402438567` |
| `BUILD-INFO.md`（生成） | — | `9767a28f3c2bc69e6116acf7dfb165f352c5b9c24ceb4bda6718895aa8c6faa7` |

> `delivery/README.md` 在打包后已回填 M4 行（当前包外文件 **25,877 bytes**，SHA256 `6c0e8925da811ecb9e7e36db868630b3172782738c4f23edc9cba2019a46937c`），
> 因此包外当前文件与包内快照（24,892 bytes / `2488d293…`）**不同**；包内 `MANIFEST.sha256` 校验的是打包时快照。M4 包未因回填而重打。

## 7. 文档更新

### 7.1 `delivery/README.md`（本轮重写/更新）

1. 版本基线：HEAD `7e3587f`、M1.8/M2/M3 快照 `ebbafa8`、M4 状态（G4/G5 完成、G6/G7 未完成）、
   业务 **622** / ai-service **319** / 前端 **63 files·491 tests** / Playwright Edge **5/5**、契约 **v1.5.2**、Flyway **V1–V12**（+ai V1–V3）；
2. 4 个交付包清单：M1.8/M2/M3（冻结 `ebbafa8`）+ M4（`7e3587f`），含 SHA256/大小/快照 HEAD；M4 条目数/压缩前大小/确定性说明；
3. 包内 README 清单表占位说明与历史计数勘误（不宣称包内清单表的准确条目数；权威值在包外 README + 本证据）；
4. 校验方法：新增 `-VerifyOnly`（4 包只读校验）→ zip SHA256 → MANIFEST 逐文件校验 → 启动自检；
5. 启动顺序更新（含 Playwright E2E、知识库 seed、备用端口/前端非默认端口 CORS 说明）；
6. 环境变量模板补充 M4 新增限流键：`RATE_LIMIT_RECOMMEND_LIST_PER_MINUTE`、`RATE_LIMIT_RECOMMEND_EVENTS_PER_MINUTE`、
   `RATE_LIMIT_RECOMMEND_WINDOW_SECONDS`、`RATE_LIMIT_ADMIN_AI_READ_PER_MINUTE`、`RATE_LIMIT_ADMIN_AI_WINDOW_SECONDS`（只列键名，不写值）；
7. 已知限制/G7 接受项更新：修正「前端无 Playwright 自动化」旧表述（现为 Edge 5/5 + chromium 阻塞），
   新增 MAJ-01/02/03 残余、M4 包候选状态、根 README/process 待更新等 15 项；
8. 文档索引补充 `docs/demo/` 与 M4 证据；§10 自引用说明重写（包内占位 + 确定性边界 + 历史计数勘误）。

### 7.2 演示与答辩材料（新建，T4.11 / AC-M4-11）

| 文件 | 内容 |
| --- | --- |
| `docs/demo/M4-demo-script.md` | **5–10 分钟演示脚本**：前置环境/两种端口方案/账号/自检清单；10 个分镜（开场交付基线 → 登录 → 课程/**购买 mock-pay** → **学习进度幂等** → **AI 答疑引用** → **低置信 FAQ 兜底** → **推荐** → **管理端质量台+FAQ** → **停止 ai-service 演示降级** → **恢复** → 收尾）；每步含 UI 路径 + 备用 PowerShell API 命令（不打印密钥）+ **13 张截图占位**（`docs/demo/screenshots/`）+ 故障预案 + 演示后清理 + 安全红线 |
| `docs/demo/M4-defense-outline.md` | **答辩提纲**：一句话定位；架构与边界（模块化单体 + 独立 ai-service、RED 红线表）；里程碑范围；关键设计（订单幂等/事务、学习进度幂等与画像 outbox、RAG 引用/兜底/韧性、Resilience4j 双层、推荐只重排解释、质量台运营闭环、安全硬化、前端/Playwright）；测试与门禁（622/319/491/5-5 + G1–G7）；性能与演练口径；已知限制与取舍；P1 路线；**10 条常见追问 Q&A**；证据索引与复现命令 |

> 演示脚本/答辩提纲已在 M4 包内（`docs/demo/`），与 `delivery/README.md` §5.3/§9 互相引用。

## 8. 未打包项（有意排除）

| 项 | 原因 |
| --- | --- |
| `docs/resume/CampusLearnAI-resume.md` | 用户个人简历；打包时为工作区未提交删除状态，按约定不打包（HEAD 版本亦按规则剔除） |
| `frontend/.env.development`、`frontend/.env.production` | `.env*` 排除规则；键名已写入 delivery/README.md §6，部署方自建 |
| 用户未提交的 `CampusLearn_AI_PRD.md` 修改 | 用户文件；包内为 HEAD 版本 |
| 并行 MAJ-01 修复中的工作区改动 | 打包时 `scripts/perf-smoke.ps1`、`scripts/drill-ai-outage.ps1`、`docs/evidence/M4-perf.md` 等工作区未提交改动**未进入 M4 包**（取 HEAD `8f9e1a8` 版本）；如需纳入须先提交并在 G6/G7 重新打包（新 SHA256） |
| `.env.local`、`.git/`、`target/`、`node_modules/`、`dist/`、`logs/`、`delivery/*.zip`、`*.log` | 密钥/构建产物/依赖/运行日志/输出目录自身 |
| 本证据 `docs/evidence/release-delivery.md` | 生成于打包之后且记录 zip SHA256（自引用）；不入包 |

## 9. 残留风险与 G7 待办

| # | 风险 | 影响 | 建议 |
| --- | --- | --- | --- |
| 1 | **自引用限制**：zip 含 `delivery/README.md`，而 README 记录 zip SHA256，二者无法完全自洽 | M4 包内 README 的 §2 M4 行为占位（`（打包后回填）`）；外部 README 已回填 938 条目/2,755,578 bytes/`1ef13858…` | 以包外 `delivery/README.md` §2 与本证据 §3/§6 为权威；如需包内也含最终值，只能“打包→回填→重打”并接受 SHA 变化，或发布包外 `sha256sums.txt` |
| 2 | **M4 包为 G7 前候选** | G6/G7 未完成；包后续可能因 MAJ-01/02/03 处置与根 README/process 提交而需要重打（新 SHA256） | G6 完成后、G7 签收前决定：接受当前快照或重打并同步更新 README/本证据 |
| 3 | **M4 包含未提交工作区交付文件** | 6 个白名单文件（脚本/README/演示/G4/G5）为工作区快照；若后续提交内容变化，包内快照与仓库不一致 | 提交时应保证与包内快照一致，或在 G7 重打；已记录各文件 SHA256（§6.7） |
| 4 | **并行修复未入包** | MAJ-01 修复中的 perf/drill 脚本与 `M4-perf.md` 工作区改动未提交，M4 包取 HEAD 版本 | G6 修复提交后评估是否重打 M4；当前包与 HEAD `8f9e1a8` 严格一致 |
| 5 | **冻结包包内 README 计数陈旧** | M1.8/M2/M3 包内 README 历史快照写 910/908（实际 911/909） | 冻结包不重打（保持发布 SHA256）；外部 README/本证据已说明勘误 |
| 6 | **根 README/process 未对齐 M4** | `README.md` 558 基线、交付包状态、Playwright 描述仍为旧口径（G5 MAJ-05 指出的部分） | 本轮写入范围不含根 README/process；G6/G7 收尾时提交更新（本轮已在 delivery README/本证据 §1/§7 明示） |
| 7 | **未做解压即启动端到端验证** | 本机无干净 Docker 环境，验证依赖本机中间件与 `.env.local` | 建议 G7 前在干净环境按 delivery/README.md §5 做 unpack-and-run 冒烟（或 G7 书面接受） |
| 8 | **G4/G5 记录随包冻结** | M4 包内含 G4/G5 记录；若 G6 产出处置/复审更新，包内为旧版本 | G7 决定接受当前版本或重打；G6 记录不阻塞交付包生成 |
| 9 | **确定性依赖环境** | 两轮一致性在本机 PS 7.5.5/.NET 下验证；不同 PowerShell/.NET 版本或时区可能产生不同 zip SHA256 | 复核包内容用 MANIFEST（§6.3）与 `-VerifyOnly`；不要假设跨环境字节级一致 |
| 10 | **未提交** | 脚本、delivery/README.md、演示/答辩、本证据均为工作区未提交状态（任务要求不 commit） | 由人工按提交规则入库（脚本+文档+证据，不含 zip） |

## 10. 复现

```powershell
# 依赖：PowerShell 7、git；无需构建/中间件（打包不跑 mvn/npm）
# 1) 生成 M4 包（本证据最终值；两次 -Force 验证确定性）
pwsh -NoProfile -File .\scripts\package-delivery.ps1 -Milestones M4 -Date 20261205 -Force

# 2) 只读校验 4 包（不生成/不覆盖）
pwsh -NoProfile -File .\scripts\package-delivery.ps1 -VerifyOnly -Milestones M1.8,M2,M3,M4 -Date 20261205

# 3) 校验 M4 SHA256（期望 1ef13858…55887；当且仅当 HEAD=7e3587f、README 快照/脚本/日期与本记录一致）
Get-FileHash -LiteralPath .\delivery\CampusLearn-AI-M4-20261205.zip -Algorithm SHA256

# 4) 包内 MANIFEST 校验：见 delivery/README.md §4.3
```

> 环境事实：`HEAD=7e3587f`、`-Date 20261205`、`delivery/README.md` 打包前快照 24,892 bytes、
> `scripts/package-delivery.ps1` SHA256 `dea0c44c…99abb9c`（打包时）。任一输入变化都会改变 zip SHA256。
> 只读校验不会修改任何 zip；生成模式对已存在 M4 包需 `-Force`，对冻结包 M1.8/M2/M3 一律拒绝。

---

## 附录 A：M1.8 / M2 / M3 发布基线记录（历史，冻结于 2026-12-05 20:25，未重打包）

- 生成命令（历史，勿重跑）：`pwsh -NoProfile -File .\scripts\package-delivery.ps1 -Milestones M1.8,M2,M3 -Date 20261205`
  → 3 包各 **911 条目 / 910 MANIFEST 行**；SHA256 见 §3（本轮独立复核仍一致）。
- 内容基线：HEAD `ebbafa8`（`docs: approve m4 and release m1.8/m2/m3`，2026-12-05T20:19:08+08:00）；
  业务 558 tests（M3 G6 实测）/ ai-service 319 tests / 前端 63 files·491 tests / E2E 8/8、5/5、51/51；
  契约 v1.5.2；Flyway V1–V12、V1–V3。
- 三包内容一致（除 `BUILD-INFO.md` 里程碑标注与 `MANIFEST.sha256` 外逐文件 SHA256 相同）；历史确定性：同命令连续两次 SHA256 一致。
- 当时工作区：24 条已跟踪改动 + 6 条未跟踪（M4 并行实施中）均未进入发布包；用户 PRD 修改与 `docs/resume/` 删除未被触碰。
- 已知瑕疵（G5 指出、本轮修复）：包内 `delivery/README.md` 为打包前快照，清单表为占位且写「910 个文件（908+2）」，
  与实际 911（909+2）不符；本轮在外部 README/BUILD-INFO/本证据说明，冻结包不重打。
- 历史包留档：`CampusLearn-AI-M1-20261201.zip`（740,204 bytes）、`CampusLearn-AI-M1.7-20261201.zip`（907,602 bytes），未重打包/未重新校验。

## 附录 B：本轮写入清单（未 commit）

| 文件 | 说明 |
| --- | --- |
| `scripts/package-delivery.ps1` | M4 profile / 冻结保护 / `-VerifyOnly` / `-Force` / 白名单扩展与 e2e 收录 / BUILD-INFO 增强 |
| `delivery/README.md` | 4 包清单 + M4 基线/限制/占位说明/历史勘误（gitignored，不入库） |
| `delivery/CampusLearn-AI-M4-20261205.zip` | 第 4 个交付包（gitignored，不入库） |
| `docs/evidence/release-delivery.md` | 本证据（M4 zip 生成/校验/四包对比/基线） |
| `docs/demo/M4-demo-script.md` | 演示脚本（T4.11） |
| `docs/demo/M4-defense-outline.md` | 答辩提纲（T4.11） |

> 未触碰：源码、测试、契约、M4 Spec/Plan、`AGENTS.md`、根 `README.md`、`docs/01-process.md`、用户文件
> （`CampusLearn_AI_PRD.md` M、`docs/resume/` D）；未运行任何 `git add/commit/checkout/reset`；未触碰 8080/8081 用户进程。
