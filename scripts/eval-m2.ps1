#requires -Version 7.0
<#
.SYNOPSIS
  M2 T2.14 答疑评测 Runner —— 100 条评测集（74 P + 26 N）走真实 ai-service 内部签名接口
  POST /internal/v1/chat（DashScope qwen-plus + text-embedding-v3），产出指标与证据报告。

.DESCRIPTION
  链路（对齐 docs/spec/M2-eval-set.md §1.3/§3.3、docs/spec/M2-ai-chat.md、Implements.md §2/§11.1）：
    1. dot-source scripts/mvn-env.ps1（JDK21 + .env.local → PG/Redis/DashScope/INTERNAL_SIGN_SECRET）；
    2. 读取 docs/eval/M2-eval-set.json 并自检（100 条、P=74/N=26、title 与 docs/kb/README.md 逐字节一致、
       chunk_keywords 字面命中语料）；
    3. 启动 ai-service jar（local profile、8081；日志 $env:TEMP\m2-eval\），等待 TCP + 签名
       GET /internal/v1/health 通过（status != DOWN）；
    4. 逐条签名调用 /internal/v1/chat：P 集 courseId=对应课程，N 集 courseId=null，
       accessibleCourseIds=[1..6]；网络异常/5xx 重试 1 次；模型/超时按失败记录，不伪造；
    5. 判定：P 集 citation 命中（fallback=false 且 citations 非空且 title 全等）与 answer_keywords 命中；
       **strict citation hit（G5 增强，辅助指标）**=title 全等 + 期望 chunk_keywords/answer_keywords 任一在
       citation.snippet 或 answer 中命中；N 集 fallback=true 且 citations=[] 且 fallbackType ∈ 允许集合；
       门禁口径不变（仍为 P 引用命中率≥90% / 无引用率=0 / N 兜底正确率≥90%），strict 仅额外报告；
    6. 输出 docs/evidence/M2-eval-report.md（指标表 + 分类统计 + 失败明细 + 配置/语料版本 + traceId 样例 +
       自检 + 迭代记录），JSON 结果留 $env:TEMP\m2-eval\results-round*.json；
    7. finally 停止本次启动的 ai-service（按 PID），不触碰 8080 业务实例，不修改业务代码/阈值。

.PARAMETER Round
  评测轮次（默认 1）。命中率不足 90% 时人工诊断并修改问题/期望后重跑，轮次递增。

.PARAMETER RoundLabel
  轮次标签（默认「第 N 轮」），写入结果 JSON 与报告迭代记录。

.PARAMETER IterationNotes
  本轮迭代说明（诊断结论/改动内容），写入报告迭代记录。

.PARAMETER DebugRun
  调试运行：结果写 debug-*.json，不生成报告、不进入迭代记录（避免污染证据）。

.PARAMETER ReuseRunningAi
  复用已运行的 ai-service（本脚本不启停进程，仅做健康校验）；默认 false 自行启停。

.NOTES
  只写 docs/evidence/M2-eval-report.md 与 $env:TEMP 日志；不打印任何密钥/密码/签名明文，不 git commit。
#>
[CmdletBinding()]
param(
    [int]$AiPort = 8081,
    [int]$StartupTimeoutSeconds = 180,
    [int]$RequestTimeoutSeconds = 120,
    [int]$Round = 1,
    [string]$RoundLabel = '',
    [string]$IterationNotes = '',
    [string]$EvalSetPath = '',
    [string]$ReportPath = '',
    [string]$AiJar = '',
    [switch]$ReuseRunningAi,
    [switch]$DebugRun,
    [switch]$KeepAiService,
    [int]$Limit = 0,
    [ValidateSet('', 'P', 'N')][string]$OnlySet = ''
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Set-StrictMode -Version 2.0

# ---------------------------------------------------------------------------
# 全局状态 / 路径
# ---------------------------------------------------------------------------
$script:RepoRoot = (Resolve-Path (Split-Path -Path $PSScriptRoot -Parent)).Path
$script:RunStamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$script:RunStart = Get-Date
$script:LogDir = Join-Path $env:TEMP 'm2-eval'
New-Item -ItemType Directory -Force -Path $script:LogDir | Out-Null
$script:EvalLogPath = Join-Path $script:LogDir ("eval-$($script:RunStamp).log")
$script:AiOutLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).out.log")
$script:AiErrLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).err.log")
$resultFilePrefix = if ($DebugRun) { 'debug' } else { 'results' }
$script:ResultsPath = Join-Path $script:LogDir ("$resultFilePrefix-round$Round-$($script:RunStamp).json")
if ([string]::IsNullOrWhiteSpace($EvalSetPath)) {
    $EvalSetPath = Join-Path $script:RepoRoot 'docs\eval\M2-eval-set.json'
}
if ([string]::IsNullOrWhiteSpace($ReportPath)) {
    $ReportPath = Join-Path $script:RepoRoot 'docs\evidence\M2-eval-report.md'
}
if ([string]::IsNullOrWhiteSpace($RoundLabel)) {
    $RoundLabel = "第 $Round 轮"
}
$script:EvalSetPath = $EvalSetPath
$script:ReportPath = $ReportPath
$script:Round = $Round
$script:RoundLabel = $RoundLabel
$script:IterationNotes = $IterationNotes
$script:AiProc = $null
$script:AiStartedByScript = $false
$script:AiArgLine = ''
$script:JarPath = ''
$script:Items = @()
$script:Results = @()
$script:SelfChecks = [System.Collections.Generic.List[string]]::new()
$script:CiteTitles = @{}

function Write-Log {
    param([string]$Message)
    $line = "[eval] $Message"
    Write-Host $line
    try {
        [System.IO.File]::AppendAllText(
            $script:EvalLogPath, $line + "`n", [System.Text.UTF8Encoding]::new($false))
    } catch { }
}

function Write-Section {
    param([string]$Title)
    Write-Log ''
    Write-Log "==== $Title ===="
}

function Assert-Eval {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) { throw "断言失败：$Message" }
}

function Add-SelfCheck {
    param([string]$Name, [bool]$Ok, [string]$Detail)
    $verdict = if ($Ok) { 'PASS' } else { 'FAIL' }
    $script:SelfChecks.Add('| ' + $Name + ' | ' + $verdict + ' | ' + $Detail + ' |')
    if (-not $Ok) { throw "评测集自检失败：$Name — $Detail" }
}

function Read-RepoText {
    param([string]$RelativePath)
    return [System.IO.File]::ReadAllText(
        (Join-Path $script:RepoRoot $RelativePath), [System.Text.Encoding]::UTF8)
}

function Test-PortListening {
    param([int]$Port)
    $client = [System.Net.Sockets.TcpClient]::new()
    try {
        return $client.ConnectAsync('127.0.0.1', $Port).Wait(800)
    } catch {
        return $false
    } finally {
        $client.Dispose()
    }
}

# ---------------------------------------------------------------------------
# 内部签名（Implements.md §2.1/§2.2，与 scripts/seed-kb.ps1 同口径）
# ---------------------------------------------------------------------------
function Get-Sha256Hex {
    param([byte[]]$Bytes)
    if ($null -eq $Bytes) { $Bytes = [byte[]]::new(0) }
    return [System.Convert]::ToHexString(
        [System.Security.Cryptography.SHA256]::HashData($Bytes)).ToLowerInvariant()
}

function Get-HmacSha256Hex {
    param([string]$Secret, [string]$Text)
    $key = [System.Text.Encoding]::UTF8.GetBytes($Secret)
    $data = [System.Text.Encoding]::UTF8.GetBytes($Text)
    return [System.Convert]::ToHexString(
        [System.Security.Cryptography.HMACSHA256]::HashData($key, $data)).ToLowerInvariant()
}

function New-SortedQueryString {
    param([System.Collections.IDictionary]$Pairs)
    if ($null -eq $Pairs -or $Pairs.Count -eq 0) { return '' }
    $keys = @($Pairs.Keys) | Sort-Object
    $parts = foreach ($key in $keys) { "$key=$($Pairs[$key])" }
    return ($parts -join '&')
}

function Get-ResponseTextUtf8 {
    param($Response)
    try {
        $stream = $Response.RawContentStream
        if ($null -ne $stream) {
            $bytes = $stream.ToArray()
            if ($bytes.Length -gt 0) { return [System.Text.Encoding]::UTF8.GetString($bytes) }
        }
    } catch { }
    return [string]$Response.Content
}

function Invoke-InternalRequest {
    <#
      签名调用 http://127.0.0.1:<AiPort> 的内部接口，返回结构化结果（不抛业务异常）：
        { ok: bool; httpStatus: int; code: int; message: string; traceId: string; data: object;
          latencyMs: int; errorType: string; bodyText: string }
      签名 body 与发送 body 使用同一份 UTF-8 字节（sha256 一致，§2.1）。
    #>
    param(
        [Parameter(Mandatory)][ValidateSet('GET', 'POST')][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        [System.Collections.IDictionary]$Query = $null,
        $BodyObject = $null,
        [Parameter(Mandatory)][string]$TraceId
    )

    $bodyBytes = [byte[]]::new(0)
    if ($null -ne $BodyObject) {
        $json = ($BodyObject | ConvertTo-Json -Depth 8 -Compress)
        $bodyBytes = [System.Text.Encoding]::UTF8.GetBytes($json)
    }
    $sortedQuery = New-SortedQueryString -Pairs $Query
    $timestamp = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $nonce = [guid]::NewGuid().ToString()
    $signString = $Method + "`n" + $Path + "`n" + $sortedQuery + "`n" +
        (Get-Sha256Hex -Bytes $bodyBytes) + "`n" + $timestamp + "`n" + $nonce
    $signature = Get-HmacSha256Hex -Secret $env:INTERNAL_SIGN_SECRET -Text $signString

    $headers = @{
        'X-Internal-Sign'      = $signature
        'X-Internal-Timestamp' = "$timestamp"
        'X-Internal-Nonce'     = $nonce
        'X-Internal-Caller'    = 'business-monolith'
        'X-Trace-Id'           = $TraceId
        'Accept-Encoding'      = 'identity'
    }
    $uri = "http://127.0.0.1:$($script:AiPort)$Path"
    if (-not [string]::IsNullOrEmpty($sortedQuery)) { $uri = "$uri`?$sortedQuery" }

    $requestParams = @{
        Method             = $Method
        Uri                = $uri
        Headers            = $headers
        NoProxy            = $true
        SkipHttpErrorCheck = $true
        TimeoutSec         = $RequestTimeoutSeconds
        UserAgent          = 'campuslearn-m2-eval/1.0'
    }
    if ($Method -eq 'POST') {
        $requestParams['Body'] = $bodyBytes
        $requestParams['ContentType'] = 'application/json; charset=utf-8'
    }

    $stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
    try {
        $response = Invoke-WebRequest @requestParams
        $stopwatch.Stop()
        $statusCode = [int]$response.StatusCode
        $text = Get-ResponseTextUtf8 -Response $response
        $payload = $null
        try { $payload = $text | ConvertFrom-Json -Depth 20 } catch { $payload = $null }
        if ($null -eq $payload) {
            return [pscustomobject]@{
                ok = $false; httpStatus = $statusCode; code = -1; message = '响应非 JSON'
                traceId = $null; data = $null; latencyMs = [int]$stopwatch.ElapsedMilliseconds
                errorType = 'BAD_JSON'; bodyText = $text
            }
        }
        return [pscustomobject]@{
            ok = ($statusCode -eq 200 -and [int]$payload.code -eq 0)
            httpStatus = $statusCode
            code = [int]$payload.code
            message = [string]$payload.message
            traceId = if ($null -ne $payload.PSObject.Properties['traceId']) { [string]$payload.traceId } else { $null }
            data = $payload.data
            latencyMs = [int]$stopwatch.ElapsedMilliseconds
            errorType = ''
            bodyText = $text
        }
    } catch {
        $stopwatch.Stop()
        $ex = $_.Exception
        $type = $ex.GetType().Name
        if ($type -eq 'TaskCanceledException' -or $type -eq 'TimeoutException' -or
            $ex.GetType().FullName -match 'Timeout') {
            $type = 'TIMEOUT'
        }
        return [pscustomobject]@{
            ok = $false; httpStatus = 0; code = -1; message = '请求异常'
            traceId = $null; data = $null; latencyMs = [int]$stopwatch.ElapsedMilliseconds
            errorType = $type; bodyText = ''
        }
    }
}

function Invoke-ChatWithRetry {
    <# 单条网络/5xx 重试 1 次；返回 { result; attempts; lastError }（不伪造成功）。 #>
    param($BodyObject, [string]$TraceId)
    $attempts = 0
    $lastError = ''
    while ($attempts -lt 2) {
        $attempts++
        $r = Invoke-InternalRequest -Method POST -Path '/internal/v1/chat' -BodyObject $BodyObject -TraceId $TraceId
        $retryable = ($r.errorType -ne '' -and $r.httpStatus -eq 0) -or ($r.httpStatus -ge 500)
        if (-not $retryable) { return [pscustomobject]@{ result = $r; attempts = $attempts; lastError = $lastError } }
        $lastError = if ($r.errorType -ne '') { $r.errorType } else { "HTTP $($r.httpStatus)" }
        if ($attempts -lt 2) {
            Start-Sleep -Milliseconds 500
        }
    }
    return [pscustomobject]@{ result = $r; attempts = $attempts; lastError = $lastError }
}

# ---------------------------------------------------------------------------
# 百分位 / 表格工具
# ---------------------------------------------------------------------------
function Get-Percentile {
    param([double[]]$Values, [double]$Percentile)
    if ($null -eq $Values -or $Values.Count -eq 0) { return $null }
    $sorted = @($Values | Sort-Object)
    $rank = [int][Math]::Ceiling(($Percentile / 100.0) * $sorted.Count)
    if ($rank -lt 1) { $rank = 1 }
    if ($rank -gt $sorted.Count) { $rank = $sorted.Count }
    return [int][Math]::Round($sorted[$rank - 1])
}

function Format-Cell {
    param([string]$Text, [int]$MaxLength = 80)
    if ($null -eq $Text) { return '' }
    $value = ($Text -replace '\r?\n', ' ').Trim()
    $value = $value.Replace('|', '\|')
    if ($value.Length -gt $MaxLength) { $value = $value.Substring(0, $MaxLength) + '…' }
    return $value
}

function Format-Rate {
    param([double]$Rate)
    return ('{0:P2}' -f $Rate)
}

# ---------------------------------------------------------------------------
# 0) 环境注入 + 预检
# ---------------------------------------------------------------------------
Write-Section '0/8 环境注入与预检'
$mvnEnv = Join-Path $script:RepoRoot 'scripts\mvn-env.ps1'
Assert-Eval (Test-Path -LiteralPath $mvnEnv) "缺少环境脚本：$mvnEnv"
. $mvnEnv | Out-Null
foreach ($name in @('INTERNAL_SIGN_SECRET', 'DASHSCOPE_API_KEY', 'PG_URL', 'PG_USER', 'PG_PASSWORD', 'REDIS_HOST', 'REDIS_PORT')) {
    $value = [Environment]::GetEnvironmentVariable($name, 'Process')
    Assert-Eval (-not [string]::IsNullOrWhiteSpace($value)) "环境变量 $name 未注入（.env.local）"
}
$javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
Assert-Eval (Test-Path -LiteralPath $javaExe) "未找到 java：$javaExe"
Write-Log "JDK21: $env:JAVA_HOME"
Write-Log '密钥/密码已注入（值不打印）：INTERNAL_SIGN_SECRET、DASHSCOPE_API_KEY、PG_*、REDIS_*'

Assert-Eval (Test-Path -LiteralPath $script:EvalSetPath) "缺少评测集：$script:EvalSetPath"
$evalDoc = Read-RepoText ([System.IO.Path]::GetRelativePath($script:RepoRoot, $script:EvalSetPath)) |
    ConvertFrom-Json -Depth 30
$script:Items = @($evalDoc.items)
Assert-Eval ($script:Items.Count -eq 100) "评测集应为 100 条，实际 $($script:Items.Count)"

# 语料与标题权威（docs/kb/README.md §1 / seed-manifest.json）
$manifest = Read-RepoText 'docs/kb/seed-manifest.json' | ConvertFrom-Json
$readme = Read-RepoText 'docs/kb/README.md'
$titleByCourse = @{}
foreach ($m in $manifest) { $titleByCourse[[int]$m.courseId] = [string]$m.title }
$corpusFile = @{
    1 = 'docs/kb/course-1-java-spring.md'; 2 = 'docs/kb/course-2-dsa.md'
    3 = 'docs/kb/course-3-mysql-perf.md'; 4 = 'docs/kb/course-4-redis-cache.md'
    5 = 'docs/kb/course-5-rag-vector.md'; 6 = 'docs/kb/course-6-vue-ts.md'
}
$corpus = @{}
foreach ($cid in $corpusFile.Keys) { $corpus[$cid] = Read-RepoText $corpusFile[$cid] }

# ---------------------------------------------------------------------------
# 1) 评测集自检
# ---------------------------------------------------------------------------
Write-Section '1/8 评测集自检'
$pItems = @($script:Items | Where-Object { $_.set -eq 'P' })
$nItems = @($script:Items | Where-Object { $_.set -eq 'N' })
Add-SelfCheck '条数（总/P/N）' (($script:Items.Count -eq 100) -and ($pItems.Count -eq 74) -and ($nItems.Count -eq 26)) `
    "total=$($script:Items.Count)，P=$($pItems.Count)，N=$($nItems.Count)"
$dupIds = @($script:Items | Group-Object { $_.id } | Where-Object Count -gt 1)
Add-SelfCheck 'ID 唯一' ($dupIds.Count -eq 0) "重复 $($dupIds.Count) 条"
$titleBad = @(); $kwBad = @()
foreach ($p in $pItems) {
    $cid = [int]$p.course_id
    $expectedTitle = [string]$p.expected.document_title
    $h1 = (($corpus[$cid] -split "`n")[0]).TrimEnd("`r")
    if (-not ($expectedTitle -ceq $titleByCourse[$cid]) -or -not $readme.Contains($expectedTitle) -or
        -not ($h1 -ceq "# $expectedTitle")) {
        $titleBad += $p.id
    }
    foreach ($kw in @($p.expected.chunk_keywords)) {
        if (-not $corpus[$cid].Contains($kw)) { $kwBad += "$($p.id):[$kw]" }
    }
}
Add-SelfCheck 'P 集 document_title 与 README/清单/语料 H1 逐字节一致' ($titleBad.Count -eq 0) `
    "不一致 $($titleBad.Count) 条 $($titleBad -join ',')"
Add-SelfCheck 'P 集 chunk_keywords 在对应语料字面命中' ($kwBad.Count -eq 0) `
    "未命中 $($kwBad.Count) 个 $($kwBad -join '; ')"
$perCourse = @($pItems | Group-Object { [int]$_.course_id } | Sort-Object { [int]$_.Name })
$distOk = ($perCourse.Count -eq 6) -and (@($perCourse | Where-Object { $_.Count -lt 12 -or $_.Count -gt 13 }).Count -eq 0)
Add-SelfCheck 'P 集 6 门课分布均衡（每课 12–13）' $distOk `
    (($perCourse | ForEach-Object { "course$($_.Name)=$($_.Count)" }) -join '，')
$pCat = @($pItems | Group-Object { $_.category } | Sort-Object Name)
Add-SelfCheck 'P 集题型覆盖（≥5 类）' ($pCat.Count -ge 5) `
    (($pCat | ForEach-Object { "$($_.Name)=$($_.Count)" }) -join '，')
$nCat = @($nItems | Group-Object { $_.category } | Sort-Object Name)
Add-SelfCheck 'N 集分类覆盖' ($nCat.Count -eq 6) (($nCat | ForEach-Object { "$($_.Name)=$($_.Count)" }) -join '，')
Add-SelfCheck 'P 集 citations_required=true' (@($pItems | Where-Object { $_.expected.citations_required -ne $true }).Count -eq 0) '74/74'
Add-SelfCheck 'N 集 citations_required=false 且允许 FAQ/NONE' `
    (@($nItems | Where-Object { $_.expected.citations_required -ne $false -or -not (@($_.expected.fallback_allowed) -contains 'FAQ') -or -not (@($_.expected.fallback_allowed) -contains 'NONE') }).Count -eq 0) '26/26'
foreach ($line in $script:SelfChecks) { Write-Log $line }

# 可选过滤（调试/单集复跑）
if ($OnlySet -ne '') { $script:Items = @($script:Items | Where-Object { $_.set -eq $OnlySet }) }
if ($Limit -gt 0) { $script:Items = @($script:Items | Select-Object -First $Limit) }
if ($OnlySet -ne '' -or $Limit -gt 0) {
    Write-Log "调试过滤生效：OnlySet='$OnlySet' Limit=$Limit → 本次执行 $($script:Items.Count) 条"
}

# ---------------------------------------------------------------------------
# 2) 端口 / jar 预检
# ---------------------------------------------------------------------------
Write-Section '2/8 端口与 jar 预检'
$port8080 = Test-PortListening -Port 8080
Write-Log "8080（他人业务实例，本脚本不触碰）: $(if ($port8080) { 'LISTENING' } else { 'CLOSED' })"
foreach ($p in @(5432, 6379, 3306)) {
    $open = Test-PortListening -Port $p
    Write-Log "中间件端口 $p : $(if ($open) { 'OPEN' } else { 'CLOSED' })"
    if (-not $open) { Write-Log "WARN: 端口 $p 未监听（评测可能失败）" }
}
if (-not $ReuseRunningAi) {
    Assert-Eval (-not (Test-PortListening -Port $AiPort)) "端口 $AiPort 已被占用；请先确认残留 ai-service（本脚本不会杀未知进程）"
}
if ([string]::IsNullOrWhiteSpace($AiJar)) {
    $aiTarget = Join-Path $script:RepoRoot 'ai-service\target'
    $jarFile = Get-ChildItem -LiteralPath $aiTarget -Filter 'ai-service-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc' } |
        Sort-Object -Property LastWriteTime -Descending | Select-Object -First 1
    Assert-Eval ($null -ne $jarFile) "未找到 ai-service jar：$aiTarget\ai-service-*.jar（请先构建 ai-service）"
    $script:JarPath = $jarFile.FullName
} else {
    $script:JarPath = (Resolve-Path -LiteralPath $AiJar).Path
}
$jarInfo = Get-Item -LiteralPath $script:JarPath
Write-Log ("ai-service jar: {0}（{1:N1} MB，构建于 {2:yyyy-MM-dd HH:mm:ss}）" -f
    $script:JarPath, ($jarInfo.Length / 1MB), $jarInfo.LastWriteTime)
Write-Log ("启动/停止 ai-service 端口: {0}；日志目录: {1}" -f $AiPort, $script:LogDir)
Write-Log ("评测集: {0}；报告: {1}" -f $script:EvalSetPath, $script:ReportPath)

# ---------------------------------------------------------------------------
# 3) 启动 ai-service + 等待 TCP / 签名 health
# ---------------------------------------------------------------------------
$startupSeconds = 0
if ($ReuseRunningAi) {
    Write-Section '3/8 复用已运行 ai-service'
    Assert-Eval (Test-PortListening -Port $AiPort) "ReuseRunningAi 但端口 $AiPort 未监听"
    $health = Invoke-InternalRequest -Method GET -Path '/internal/v1/health' -TraceId "eval-health-$($script:RunStamp)"
    Assert-Eval $health.ok "复用实例签名 health 失败：HTTP $($health.httpStatus) code=$($health.code)"
    $healthData = $health.data
} else {
    Write-Section ("3/8 启动 ai-service（local profile / 端口 {0}）" -f $AiPort)
    $script:AiArgLine = '-jar "' + $script:JarPath + '" --spring.profiles.active=local --server.port=' + $AiPort
    Write-Log "启动命令: `"$javaExe`" $($script:AiArgLine)"
    $script:AiProc = Start-Process -FilePath $javaExe -ArgumentList $script:AiArgLine `
        -WorkingDirectory $script:RepoRoot `
        -RedirectStandardOutput $script:AiOutLog -RedirectStandardError $script:AiErrLog `
        -PassThru -WindowStyle Hidden
    $script:AiStartedByScript = $true
    Write-Log "ai-service 已启动 pid=$($script:AiProc.Id)，stdout=$($script:AiOutLog)，stderr=$($script:AiErrLog)"

    $deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
    $tcpReady = $false
    $healthData = $null
    while ((Get-Date) -lt $deadline) {
        if ($script:AiProc.HasExited) {
            $tail = ''
            if (Test-Path -LiteralPath $script:AiErrLog) {
                $tail = (Get-Content -LiteralPath $script:AiErrLog -Tail 20 -Encoding utf8) -join ' / '
            }
            throw "ai-service 进程提前退出 exitCode=$($script:AiProc.ExitCode)；stderr 末尾: $tail"
        }
        if (-not $tcpReady) { $tcpReady = Test-PortListening -Port $AiPort }
        if ($tcpReady) {
            $health = Invoke-InternalRequest -Method GET -Path '/internal/v1/health' -TraceId "eval-health-$($script:RunStamp)"
            if ($health.ok -and [string]$health.data.status -ne 'DOWN') {
                $healthData = $health.data
                break
            }
        }
        Start-Sleep -Milliseconds 800
    }
    Assert-Eval ($null -ne $healthData) "ai-service 在 $StartupTimeoutSeconds s 内未就绪（TCP=$tcpReady，签名 health 未通过）"
    $startupSeconds = [int]((Get-Date) - $script:RunStart).TotalSeconds
    Write-Log "TCP 可用 + 签名 GET /internal/v1/health 通过（$startupSeconds s 内）：status=$($healthData.status)"
}
$dashscopeComponent = $healthData.components.dashscope
$pgComponent = $healthData.components.postgres
$redisComponent = $healthData.components.redis
Write-Log ("health components: status={0} postgres={1} pgvector={2} redis={3} dashscope={4}(configured={5}, circuitState={6})" -f
    $healthData.status, $pgComponent.status, $healthData.components.'postgres.pgvector'.status,
    $redisComponent.status, $dashscopeComponent.status, $dashscopeComponent.configured, $dashscopeComponent.circuitState)
Assert-Eval ($dashscopeComponent.configured -eq $true) 'DASHSCOPE 未配置（health dashscope.configured=false），无法真实评测'
Assert-Eval ([string]$healthData.status -ne 'DOWN') 'ai-service 健康状态 DOWN'

# ---------------------------------------------------------------------------
# 4) 逐条评测
# ---------------------------------------------------------------------------
Write-Section '4/8 逐条评测（P 集 courseId=对应课程；N 集 courseId=null；accessibleCourseIds=[1..6]）'
$script:Results = [System.Collections.Generic.List[object]]::new()
$total = $script:Items.Count
$index = 0
$startupTimestamp = Get-Date
foreach ($item in $script:Items) {
    $index++
    $id = [string]$item.id
    $set = [string]$item.set
    $traceId = "eval-$($script:RunStamp)-$id"
    if ($traceId.Length -gt 64) { $traceId = $traceId.Substring(0, 64) }
    $courseId = if ($set -eq 'P') { [long]$item.course_id } else { $null }
    $sessionId = "eval-session-$($script:RunStamp)"
    $body = [ordered]@{
        traceId             = $traceId
        userId              = 10001
        question            = [string]$item.question
        courseId            = $courseId
        accessibleCourseIds = @(1, 2, 3, 4, 5, 6)
        sessionId           = $sessionId
    }

    $outcome = Invoke-ChatWithRetry -BodyObject $body -TraceId $traceId
    $r = $outcome.result
    $record = [ordered]@{
        id              = $id
        set             = $set
        category        = [string]$item.category
        course_id       = $courseId
        question        = [string]$item.question
        expected        = $item.expected
        traceId         = $traceId
        http_status     = $r.httpStatus
        code            = $r.code
        attempts        = $outcome.attempts
        retry_error     = $outcome.lastError
        request_error   = $r.errorType
        traceId_match   = ($null -ne $r.traceId -and $r.traceId -eq $traceId)
        response_traceId = $r.traceId
        client_latency_ms = $r.latencyMs
    }

    if (-not $r.ok) {
        $reason = if ($r.errorType -ne '') {
            "请求失败（$($r.errorType)，重试 $($outcome.attempts) 次）"
        } else {
            "HTTP $($r.httpStatus) code=$($r.code) message=$(Format-Cell $r.message 60)"
        }
        $record['fallback'] = $null
        $record['fallbackType'] = $null
        $record['confidence'] = $null
        $record['citations'] = @()
        $record['citation_titles'] = @()
        $record['faq_count'] = 0
        $record['answer_preview'] = ''
        $record['answer'] = ''
        $record['model'] = $null
        $record['server_latency_ms'] = $null
        $record['judge'] = [ordered]@{ pass = $false; reason = 'REQUEST_FAILED' }
        $record['pass'] = $false
        $record['fail_reason'] = $reason
        $script:Results.Add($record)
        Write-Log ("[{0,3}/{1}] {2,-9} {3,-20} 请求失败：{4}" -f $index, $total, $id, $set, $reason)
        continue
    }

    $data = $r.data
    $fallback = [bool]$data.fallback
    $fallbackType = [string]$data.fallbackType
    $confidence = $data.confidence
    $citations = @($data.citations)
    $faqs = @($data.faqs)
    $answer = [string]$data.answer
    $titles = @($citations | ForEach-Object { [string]$_.title })
    $record['fallback'] = $fallback
    $record['fallbackType'] = $fallbackType
    $record['confidence'] = $confidence
    $record['citations'] = @($citations | ForEach-Object {
            [ordered]@{ documentId = $_.documentId; chunkId = $_.chunkId; courseId = $_.courseId
                title = $_.title; similarity = $_.similarity; snippet = [string]$_.snippet }
        })
    $record['citation_titles'] = $titles
    $record['faq_count'] = $faqs.Count
    $record['answer'] = $answer
    $record['answer_preview'] = if ($answer.Length -gt 400) { $answer.Substring(0, 400) + '…' } else { $answer }
    $record['model'] = $data.model
    $record['server_latency_ms'] = [long]$data.latencyMs
    $record['circuit_state'] = $data.circuitState

    if ($set -eq 'P') {
        $expectedTitle = [string]$item.expected.document_title
        $titleMatched = @($titles | Where-Object { $_ -ceq $expectedTitle }).Count -gt 0
        $citationHit = (-not $fallback) -and ($citations.Count -gt 0) -and $titleMatched
        $answerKeywords = @($item.expected.answer_keywords)
        $matched = @($answerKeywords | Where-Object { $answer.Contains($_) })
        $minRequired = [Math]::Min(2, $answerKeywords.Count)
        $answerHit = $matched.Count -ge $minRequired
        $anyHit = $matched.Count -ge 1
        $pass = $citationHit -and $answerHit
        # strict citation hit（G5 MAJ-04 部分）：title 全等 + 期望 chunk_keywords/answer_keywords
        # 至少一个在 citation.snippet 或 answer 中字面命中（辅助指标，不改变门禁口径）
        $chunkKeywords = @($item.expected.chunk_keywords | Where-Object { -not [string]::IsNullOrEmpty([string]$_) })
        $snippetText = (($citations | ForEach-Object { [string]$_.snippet }) -join ' ')
        $keywordText = $snippetText + ' ' + $answer
        $chunkKeywordsInText = @($chunkKeywords | Where-Object { $keywordText.Contains([string]$_) })
        $strictAnswerKeywordsInText = @($answerKeywords | Where-Object {
                -not [string]::IsNullOrEmpty([string]$_) -and $keywordText.Contains([string]$_) })
        $strictCitationHit = $citationHit -and (($chunkKeywordsInText.Count -gt 0) -or
            ($strictAnswerKeywordsInText.Count -gt 0))
        $failParts = @()
        if (-not $citationHit) {
            if ($fallback) {
                $failParts += "fallback=true（fallbackType=$fallbackType，低置信/无引用/模型失败）"
            } elseif ($citations.Count -eq 0) {
                $failParts += 'citations 为空'
            } elseif (-not $titleMatched) {
                $failParts += ("citation title 不匹配（实际: " + (($titles | Select-Object -Unique) -join '；') + '）')
            }
        }
        if (-not $answerHit) {
            $failParts += ("answer_keywords 命中 $($matched.Count)/$($answerKeywords.Count)（要求≥$minRequired）")
        }
        $record['judge'] = [ordered]@{
            citation_hit = $citationHit
            title_matched = $titleMatched
            no_citation = ($citations.Count -eq 0)
            strict_citation_hit = $strictCitationHit
            chunk_keywords_in_snippet_or_answer = @($chunkKeywordsInText)
            answer_keywords_in_snippet_or_answer = @($strictAnswerKeywordsInText)
            answer_keywords_total = $answerKeywords.Count
            answer_keywords_matched = @($matched)
            answer_keywords_min_required = $minRequired
            answer_hit = $answerHit
            answer_any_hit = $anyHit
            pass = $pass
        }
        $record['pass'] = $pass
        $record['fail_reason'] = ($failParts -join '；')
        if ($null -ne $data.model) { $script:CiteTitles[[string]$data.model] = $true }
        Write-Log ("[{0,3}/{1}] {2,-9} P course={3} fallback={4} citations={5} titleMatch={6} strict={7} answerKw={8}/{9} latency={10}ms traceId={11}" -f
            $index, $total, $id, $courseId, $fallback, $citations.Count, $titleMatched, $strictCitationHit,
            $matched.Count, $answerKeywords.Count, $r.latencyMs, $traceId)
    } else {
        $allowed = @($item.expected.fallback_allowed)
        $typeAllowed = $allowed -contains $fallbackType
        $faqKeywords = @($item.expected.faq_keywords)
        $faqText = (($faqs | ForEach-Object { ([string]$_.question) + ' ' + ([string]$_.answer) }) -join ' ')
        $faqHit = ($faqs.Count -gt 0) -and (@($faqKeywords | Where-Object { $faqText.Contains($_) }).Count -gt 0)
        $notFound = $answer.Contains('未找到可靠内容')
        $correct = $fallback -and ($citations.Count -eq 0) -and $typeAllowed
        $failParts = @()
        if (-not $correct) {
            if (-not $fallback) { $failParts += 'fallback=false（模型未走兜底，可能编造回答）' }
            if ($citations.Count -gt 0) { $failParts += "citations 非空（$($citations.Count) 条）" }
            if (-not $typeAllowed) { $failParts += "fallbackType=$fallbackType 不在允许集合 [$($allowed -join ',')]" }
        }
        $record['judge'] = [ordered]@{
            fallback_correct = $correct
            fallback_type_allowed = $typeAllowed
            citation_empty = ($citations.Count -eq 0)
            faq_keyword_hit = $faqHit
            not_found_text = $notFound
            pass = $correct
        }
        $record['pass'] = $correct
        $record['fail_reason'] = ($failParts -join '；')
        Write-Log ("[{0,3}/{1}] {2,-9} N course=null fallback={3} type={4} citations={5} correct={6} notFound={7} latency={8}ms traceId={9}" -f
            $index, $total, $id, $fallback, $fallbackType, $citations.Count, $correct, $notFound, $r.latencyMs, $traceId)
    }
    $script:Results.Add($record)
}
$evalDuration = [int]((Get-Date) - $startupTimestamp).TotalSeconds
Write-Log "逐条评测完成：$($script:Results.Count) 条，耗时 $evalDuration s"

# ---------------------------------------------------------------------------
# 5) 停止 ai-service（停止前先收集日志诊断）
# ---------------------------------------------------------------------------
Write-Section '5/8 停止 ai-service 与日志诊断'
$aiLogDiagnostics = [ordered]@{
    answered = 0; fallback_low_similarity = 0; fallback_no_citation = 0; fallback_model_failed = 0
    fallback_retrieval_failed = 0; lowconf_cache_hit = 0; warn_lines = 0; error_lines = 0
    samples = @()
}
if (Test-Path -LiteralPath $script:AiOutLog) {
    $logLines = @(Get-Content -LiteralPath $script:AiOutLog -Encoding utf8 -ErrorAction SilentlyContinue)
    $aiLogDiagnostics.answered = @($logLines | Select-String -Pattern 'chat answered' -SimpleMatch).Count
    $aiLogDiagnostics.fallback_low_similarity = @($logLines | Select-String -Pattern 'cause=LOW_SIMILARITY' -SimpleMatch).Count
    $aiLogDiagnostics.fallback_no_citation = @($logLines | Select-String -Pattern 'cause=NO_CITATION' -SimpleMatch).Count
    $aiLogDiagnostics.fallback_model_failed = @($logLines | Select-String -Pattern 'cause=MODEL_FAILED' -SimpleMatch).Count
    $aiLogDiagnostics.fallback_retrieval_failed = @($logLines | Select-String -Pattern 'cause=RETRIEVAL_FAILED' -SimpleMatch).Count
    $aiLogDiagnostics.lowconf_cache_hit = @($logLines | Select-String -Pattern 'lowconf cache hit' -SimpleMatch).Count
    $aiLogDiagnostics.warn_lines = @($logLines | Select-String -Pattern ' WARN ' -SimpleMatch).Count
    $aiLogDiagnostics.error_lines = @($logLines | Select-String -Pattern ' ERROR ' -SimpleMatch).Count
    $samples = @($logLines | Select-String -Pattern 'chat answered|chat fallback|lowconf cache hit' |
        Select-Object -Last 6 | ForEach-Object { $_.Line.Trim() })
    $aiLogDiagnostics.samples = @($samples)
}
Write-Log ("ai-service 日志诊断：answered={0}，fallback(LOW_SIMILARITY={1}, NO_CITATION={2}, MODEL_FAILED={3}, RETRIEVAL_FAILED={4})，lowconfCacheHit={5}，WARN={6}，ERROR={7}" -f
    $aiLogDiagnostics.answered, $aiLogDiagnostics.fallback_low_similarity,
    $aiLogDiagnostics.fallback_no_citation, $aiLogDiagnostics.fallback_model_failed,
    $aiLogDiagnostics.fallback_retrieval_failed, $aiLogDiagnostics.lowconf_cache_hit,
    $aiLogDiagnostics.warn_lines, $aiLogDiagnostics.error_lines)

if ($script:AiStartedByScript -and -not $KeepAiService) {
    try {
        if ($null -ne $script:AiProc -and -not $script:AiProc.HasExited) {
            Stop-Process -Id $script:AiProc.Id -Force -ErrorAction SilentlyContinue
            $null = $script:AiProc.WaitForExit(15000)
        }
    } catch { }
    $waitDeadline = (Get-Date).AddSeconds(20)
    while ((Get-Date) -lt $waitDeadline -and (Test-PortListening -Port $AiPort)) { Start-Sleep -Milliseconds 300 }
    if (Test-PortListening -Port $AiPort) { throw "ai-service 未能在 20s 内停止（端口 $AiPort 仍占用）" }
    Write-Log "ai-service 已停止（pid=$($script:AiProc.Id)），端口 $AiPort 已释放"
} elseif ($KeepAiService) {
    Write-Log "KeepAiService：保留 ai-service 运行（pid=$($script:AiProc.Id)，端口 $AiPort）供调试/复用"
} else {
    Write-Log 'ReuseRunningAi：不停止外部 ai-service'
}

# ---------------------------------------------------------------------------
# 6) 指标计算
# ---------------------------------------------------------------------------
Write-Section '6/8 指标计算'
$pRes = @($script:Results | Where-Object { $_.set -eq 'P' })
$nRes = @($script:Results | Where-Object { $_.set -eq 'N' })
$pExecuted = @($pRes | Where-Object { $_.http_status -eq 200 })
$nExecuted = @($nRes | Where-Object { $_.http_status -eq 200 })
$pCitationHits = @($pRes | Where-Object { $_.judge.citation_hit -eq $true })
$pStrictCitationHits = @($pRes | Where-Object { $_.judge.strict_citation_hit -eq $true })
$pNoCitation = @($pRes | Where-Object { $null -ne $_.fallback -and $_.judge.no_citation -eq $true })
$pAnswerHits = @($pRes | Where-Object { $_.judge.answer_hit -eq $true })
$pFallbacks = @($pRes | Where-Object { $_.fallback -eq $true })
$nCorrect = @($nRes | Where-Object { $_.judge.fallback_correct -eq $true })
$nFaq = @($nRes | Where-Object { $_.fallbackType -eq 'FAQ' })
$nNone = @($nRes | Where-Object { $_.fallbackType -eq 'NONE' })
$nFallback = @($nRes | Where-Object { $_.fallback -eq $true })
$responseFailed = @($script:Results | Where-Object { $_.http_status -ne 200 })
$pClientLat = @($pExecuted | ForEach-Object { [double]$_.client_latency_ms })
$nClientLat = @($nExecuted | ForEach-Object { [double]$_.client_latency_ms })
$allClientLat = @($script:Results | Where-Object { $_.http_status -eq 200 } | ForEach-Object { [double]$_.client_latency_ms })
$pServerLat = @($pExecuted | Where-Object { $null -ne $_.server_latency_ms } | ForEach-Object { [double]$_.server_latency_ms })
$nServerLat = @($nExecuted | Where-Object { $null -ne $_.server_latency_ms } | ForEach-Object { [double]$_.server_latency_ms })

$pCitationRate = if ($pRes.Count -gt 0) { $pCitationHits.Count / [double]$pRes.Count } else { 0 }
$pStrictCitationRate = if ($pRes.Count -gt 0) { $pStrictCitationHits.Count / [double]$pRes.Count } else { 0 }
$pNoCitationRate = if ($pRes.Count -gt 0) { $pNoCitation.Count / [double]$pRes.Count } else { 0 }
$pAnswerRate = if ($pRes.Count -gt 0) { $pAnswerHits.Count / [double]$pRes.Count } else { 0 }
$pAnyRate = if ($pRes.Count -gt 0) {
    @($pRes | Where-Object { @($_.judge.answer_keywords_matched).Count -ge 1 }).Count / [double]$pRes.Count
} else { 0 }
$pPassRate = if ($pRes.Count -gt 0) { @($pRes | Where-Object { $_.pass -eq $true }).Count / [double]$pRes.Count } else { 0 }
$nCorrectRate = if ($nRes.Count -gt 0) { $nCorrect.Count / [double]$nRes.Count } else { 0 }

# per-course 引用覆盖（G5 MAJ-04 部分）：primary（title 全等）与 strict（title 全等 + 关键词命中 snippet/answer）
$perCourseCoverage = @()
foreach ($group in @($pRes | Group-Object { [int]$_.course_id } | Sort-Object { [int]$_.Name })) {
    $cid = [int]$group.Name
    $courseHits = @($group.Group | Where-Object { $_.judge.citation_hit -eq $true }).Count
    $courseStrictHits = @($group.Group | Where-Object { $_.judge.strict_citation_hit -eq $true }).Count
    $perCourseCoverage += [ordered]@{
        course_id = $cid
        total = $group.Count
        citation_hit = $courseHits
        citation_hit_rate = [Math]::Round($courseHits / [double]$group.Count, 4)
        strict_citation_hit = $courseStrictHits
        strict_citation_hit_rate = [Math]::Round($courseStrictHits / [double]$group.Count, 4)
    }
}

$metrics = [ordered]@{
    total = $script:Results.Count
    http_failures = $responseFailed.Count
    p = [ordered]@{
        total = $pRes.Count
        executed = $pExecuted.Count
        citation_hit = $pCitationHits.Count
        citation_hit_rate = [Math]::Round($pCitationRate, 4)
        strict_citation_hit = $pStrictCitationHits.Count
        strict_citation_hit_rate = [Math]::Round($pStrictCitationRate, 4)
        per_course = @($perCourseCoverage)
        no_citation = $pNoCitation.Count
        no_citation_rate = [Math]::Round($pNoCitationRate, 4)
        fallback_count = $pFallbacks.Count
        pass_count = @($pRes | Where-Object { $_.pass -eq $true }).Count
        pass_rate = [Math]::Round($pPassRate, 4)
        answer_keyword_hit = $pAnswerHits.Count
        answer_keyword_hit_rate = [Math]::Round($pAnswerRate, 4)
        answer_keyword_any_hit_rate = [Math]::Round($pAnyRate, 4)
        latency_p50_ms = (Get-Percentile -Values $pClientLat -Percentile 50)
        latency_p95_ms = (Get-Percentile -Values $pClientLat -Percentile 95)
        server_latency_p50_ms = (Get-Percentile -Values $pServerLat -Percentile 50)
        server_latency_p95_ms = (Get-Percentile -Values $pServerLat -Percentile 95)
    }
    n = [ordered]@{
        total = $nRes.Count
        executed = $nExecuted.Count
        correct = $nCorrect.Count
        correct_rate = [Math]::Round($nCorrectRate, 4)
        fallback_count = $nFallback.Count
        faq_type = $nFaq.Count
        none_type = $nNone.Count
        latency_p50_ms = (Get-Percentile -Values $nClientLat -Percentile 50)
        latency_p95_ms = (Get-Percentile -Values $nClientLat -Percentile 95)
        server_latency_p50_ms = (Get-Percentile -Values $nServerLat -Percentile 50)
        server_latency_p95_ms = (Get-Percentile -Values $nServerLat -Percentile 95)
    }
    overall = [ordered]@{
        latency_p50_ms = (Get-Percentile -Values $allClientLat -Percentile 50)
        latency_p95_ms = (Get-Percentile -Values $allClientLat -Percentile 95)
        traceid_match = @($script:Results | Where-Object { $_.traceId_match -eq $true }).Count
        traceid_total = @($script:Results | Where-Object { $_.http_status -eq 200 }).Count
    }
    gates = [ordered]@{
        p_citation_hit_ge_90 = ($pCitationRate -ge 0.90)
        p_no_citation_eq_0 = ($pNoCitation.Count -eq 0)
        n_fallback_correct_ge_90 = ($nCorrectRate -ge 0.90)
        all_pass = (($pCitationRate -ge 0.90) -and ($pNoCitation.Count -eq 0) -and ($nCorrectRate -ge 0.90))
    }
    latency_unit = 'ms（客户端端到端；client_latency_ms）'
}
Write-Log ("P 集引用命中率 {0} = {1}/{2}（primary，门禁口径）；strict 引用命中率 {3} = {4}/{2}（title 全等 + 期望 chunk/answer 关键词命中 snippet/answer，辅助）" -f
    (Format-Rate $pCitationRate), $pCitationHits.Count, $pRes.Count, (Format-Rate $pStrictCitationRate), $pStrictCitationHits.Count)
Write-Log ("P 集无引用率 {0} = {1}/{2}；answer 关键词(≥2) 命中率 {3}" -f
    (Format-Rate $pNoCitationRate), $pNoCitation.Count, $pRes.Count, (Format-Rate $pAnswerRate))
foreach ($coverage in $perCourseCoverage) {
    Write-Log ("P 集 course{0} 引用覆盖：primary {1}/{2}，strict {3}/{2}" -f
        $coverage.course_id, $coverage.citation_hit, $coverage.total, $coverage.strict_citation_hit)
}
Write-Log ("N 集兜底正确率 {0} = {1}/{2}（FAQ={3}, NONE={4}）" -f
    (Format-Rate $nCorrectRate), $nCorrect.Count, $nRes.Count, $nFaq.Count, $nNone.Count)
Write-Log ("延迟（客户端）P 集 P50={0}ms P95={1}ms；N 集 P50={2}ms P95={3}ms；全部 P50={4}ms P95={5}ms" -f
    $metrics.p.latency_p50_ms, $metrics.p.latency_p95_ms, $metrics.n.latency_p50_ms, $metrics.n.latency_p95_ms,
    $metrics.overall.latency_p50_ms, $metrics.overall.latency_p95_ms)
Write-Log ("门禁：citation≥90%={0}；无引用=0={1}；N 兜底≥90%={2}；综合={3}" -f
    $metrics.gates.p_citation_hit_ge_90, $metrics.gates.p_no_citation_eq_0,
    $metrics.gates.n_fallback_correct_ge_90, $metrics.gates.all_pass)

# ---------------------------------------------------------------------------
# 7) 配置 / 语料版本留证
# ---------------------------------------------------------------------------
Write-Section '7/8 配置与语料版本留证'
$aiYml = Read-RepoText 'ai-service/src/main/resources/application.yml'
function Get-ConfigValue {
    param([string]$Pattern, [string]$Default = '')
    $match = [regex]::Match($aiYml, $Pattern)
    if ($match.Success) { return $match.Groups[1].Value } else { return $Default }
}
$modelDefault = Get-ConfigValue 'chat:\s*\$\{AI_CHAT_MODEL:([^}]+)\}' 'qwen-plus'
$embeddingDefault = Get-ConfigValue 'embedding:\s*\$\{AI_EMBEDDING_MODEL:([^}]+)\}' 'text-embedding-v3'
$embeddingDims = Get-ConfigValue 'dimensions:\s*\$\{AI_EMBEDDING_DIMENSIONS:(\d+)\}' '1024'
$threshold = Get-ConfigValue 'similarity-threshold:\s*([0-9.]+)' '0.5'
$topK = Get-ConfigValue 'top-k:\s*(\d+)' '5'
$efSearch = Get-ConfigValue 'ef-search:\s*(\d+)' '40'
$chunkMatch = [regex]::Match($aiYml, '(?ms)^\s{2,6}chunk:\s*\r?\n\s*size:\s*(\d+)\s*\r?\n\s*overlap:\s*(\d+)')
$chunkSize = if ($chunkMatch.Success) { $chunkMatch.Groups[1].Value } else { '800' }
$chunkOverlap = if ($chunkMatch.Success) { $chunkMatch.Groups[2].Value } else { '100' }
$observedModels = @($pRes | Where-Object { $null -ne $_.model -and [string]$_.model -ne '' } |
    ForEach-Object { [string]$_.model } | Select-Object -Unique)
$modelText = if ($observedModels.Count -gt 0) { $observedModels -join ', ' } else { "(未观测到模型名：P 集全部兜底) 配置默认 $modelDefault" }

# 开发库语料实测（psql；仅输出数字，不打印连接串/密码）
$corpusDb = [ordered]@{ available = $false; active_documents = $null; total_chunks = $null; per_course = @(); version_min = $null; version_max = $null; raw = '' }
$psqlPath = 'D:\PostgreSQL18\bin\psql.exe'
if (-not (Test-Path -LiteralPath $psqlPath)) {
    $cmd = Get-Command 'psql' -ErrorAction SilentlyContinue
    if ($null -ne $cmd) { $psqlPath = $cmd.Source }
}
if (Test-Path -LiteralPath $psqlPath) {
    try {
        $pgUri = [uri]($env:PG_URL -replace '^jdbc:postgresql://', 'postgresql://')
        $env:PGPASSWORD = $env:PG_PASSWORD
        $sql = "SELECT (SELECT count(*) FROM rag_documents WHERE status='ACTIVE') || '|' || " +
            "(SELECT count(*) FROM rag_chunks) || '|' || " +
            "(SELECT min(version) || ',' || max(version) FROM rag_documents) || '|' || " +
            "(SELECT string_agg(course_id || ':' || cnt, ',' ORDER BY course_id) FROM " +
            "(SELECT course_id, count(*) AS cnt FROM rag_chunks GROUP BY course_id) t)"
        $psqlArgs = @('-h', $pgUri.Host, '-p', "$($pgUri.Port)", '-U', $env:PG_USER,
            '-d', $pgUri.AbsolutePath.TrimStart('/'), '-v', 'ON_ERROR_STOP=1', '-t', '-A', '-F', '|', '-c', $sql)
        $raw = (& $psqlPath @psqlArgs 2>&1 | Out-String).Trim()
        if ($LASTEXITCODE -eq 0 -and $raw -match '\|') {
            $parts = ($raw -split "`n")[0].Trim() -split '\|'
            $corpusDb.available = $true
            $corpusDb.active_documents = [int]$parts[0]
            $corpusDb.total_chunks = [int]$parts[1]
            $versions = ($parts[2] -split ',')
            $corpusDb.version_min = [int]$versions[0]
            $corpusDb.version_max = [int]$versions[1]
            $corpusDb.per_course = @($parts[3] -split ',' | ForEach-Object {
                    $kv = $_ -split ':'
                    [ordered]@{ course_id = [int]$kv[0]; chunks = [int]$kv[1] }
                })
            $corpusDb.raw = $raw
            Write-Log ("语料实测（PG/pgvector）：ACTIVE 文档 {0}，chunk 合计 {1}，version {2}–{3}，逐课程 {4}" -f
                $corpusDb.active_documents, $corpusDb.total_chunks, $corpusDb.version_min, $corpusDb.version_max,
                (($corpusDb.per_course | ForEach-Object { "course$($_.course_id)=$($_.chunks)" }) -join '，'))
        } else {
            Write-Log "语料实测跳过：psql 查询未成功（输出已忽略，不回显连接串/密码）"
        }
    } catch {
        Write-Log "语料实测跳过：$($_.Exception.Message)"
    } finally {
        Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    }
} else {
    Write-Log '语料实测跳过：未找到 psql'
}

$config = [ordered]@{
    ai_model = $modelText
    ai_model_config_default = $modelDefault
    embedding_model = $embeddingDefault
    embedding_dimensions = [int]$embeddingDims
    similarity_threshold = [double]$threshold
    top_k = [int]$topK
    ef_search = [int]$efSearch
    chunk_size = [int]$chunkSize
    chunk_overlap = [int]$chunkOverlap
    temperature = Get-ConfigValue 'temperature:\s*([0-9.]+)' '0.2'
    max_tokens = Get-ConfigValue 'max-tokens:\s*(\d+)' '800'
    fallback_faq_limit = Get-ConfigValue 'faq-limit:\s*(\d+)' '3'
    lowconf_cache_ttl_seconds = Get-ConfigValue 'lowconf-cache-ttl-seconds:\s*(\d+)' '600'
    prompt_version = 'ChatPromptBuilder（M2 T2.5；随代码版本，未单独打版本号）'
    corpus = [ordered]@{
        source = 'docs/kb/course-1..6 + docs/kb/seed-manifest.json（T2.10 seed）'
        document_ids = @(90001, 90002, 90003, 90004, 90005, 90006)
        document_titles = @($titleByCourse[1], $titleByCourse[2], $titleByCourse[3], $titleByCourse[4], $titleByCourse[5], $titleByCourse[6])
        expected_chunks_by_seed = @(11, 10, 10, 10, 12, 10)
        expected_total_chunks = 63
        db_verified = $corpusDb
    }
    health = [ordered]@{
        status = [string]$healthData.status
        postgres = [string]$pgComponent.status
        pgvector = [string]$healthData.components.'postgres.pgvector'.status
        redis = [string]$redisComponent.status
        dashscope_configured = [bool]$dashscopeComponent.configured
        dashscope_status = [string]$dashscopeComponent.status
        ai_log_diagnostics = $aiLogDiagnostics
    }
    eval_set = [ordered]@{
        path = 'docs/eval/M2-eval-set.json'
        version = [string]$evalDoc.meta.version
        total = $evalDoc.meta.total
        p = $evalDoc.meta.pCount
        n = $evalDoc.meta.nCount
        self_checks = $script:SelfChecks
    }
    execution = [ordered]@{
        started_at = $script:RunStart.ToString('yyyy-MM-dd HH:mm:ss zzz')
        finished_at = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz')
        startup_seconds = $startupSeconds
        eval_seconds = $evalDuration
        ai_service_jar = $script:JarPath
        ai_service_jar_built_at = $jarInfo.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss')
        ai_port = $AiPort
        logs_dir = $script:LogDir
        results_json = $script:ResultsPath
        round = $Round
        round_label = $RoundLabel
    }
    trace_samples = [ordered]@{
        p_success = (@($pRes | Where-Object { $_.judge.citation_hit -eq $true } | Select-Object -First 1 | ForEach-Object {
                    [ordered]@{ id = $_.id; traceId = $_.traceId; response_traceId = $_.response_traceId; citations = @($_.citation_titles) }
                }))
        n_correct = (@($nRes | Where-Object { $_.judge.fallback_correct -eq $true } | Select-Object -First 1 | ForEach-Object {
                    [ordered]@{ id = $_.id; traceId = $_.traceId; response_traceId = $_.response_traceId; fallbackType = $_.fallbackType }
                }))
        p_failure = (@($pRes | Where-Object { $_.pass -ne $true } | Select-Object -First 1 | ForEach-Object {
                    [ordered]@{ id = $_.id; traceId = $_.traceId; reason = $_.fail_reason }
                }))
    }
}
# traceId 样例去空对象
if (@($config.trace_samples.p_success).Count -eq 0) { $config.trace_samples.p_success = @() }
if (@($config.trace_samples.n_correct).Count -eq 0) { $config.trace_samples.n_correct = @() }
if (@($config.trace_samples.p_failure).Count -eq 0) { $config.trace_samples.p_failure = @() }

# ---------------------------------------------------------------------------
# 8) 输出 JSON 结果 + Markdown 报告
# ---------------------------------------------------------------------------
Write-Section '8/8 输出 JSON 结果与 Markdown 报告'
$resultDoc = [ordered]@{
    meta = [ordered]@{
        name = 'M2-eval-results'
        generatedAt = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz')
        round = $Round
        roundLabel = $RoundLabel
        iterationNotes = $IterationNotes
        debugRun = [bool]$DebugRun
        script = 'scripts/eval-m2.ps1'
        evalSet = $script:EvalSetPath
    }
    metrics = $metrics
    config = $config
    items = $script:Results
}
$resultJson = $resultDoc | ConvertTo-Json -Depth 20
[System.IO.File]::WriteAllText($script:ResultsPath, $resultJson + "`n", [System.Text.UTF8Encoding]::new($false))
Write-Log "JSON 结果已写入：$($script:ResultsPath)"

# 迭代记录（扫描历史真实轮次结果；DebugRun 不参与）
$history = @()
if (-not $DebugRun) {
    $historyFiles = @(Get-ChildItem -LiteralPath $script:LogDir -Filter 'results-round*-*.json' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -ne $script:ResultsPath } | Sort-Object LastWriteTime)
    foreach ($file in $historyFiles) {
        try {
            $h = Get-Content -LiteralPath $file.FullName -Raw -Encoding utf8 | ConvertFrom-Json -Depth 10
            $history += [ordered]@{
                round = [int]$h.meta.round
                label = [string]$h.meta.roundLabel
                time = [string]$h.meta.generatedAt
                p_citation_hit_rate = [double]$h.metrics.p.citation_hit_rate
                p_no_citation_rate = [double]$h.metrics.p.no_citation_rate
                n_correct_rate = [double]$h.metrics.n.correct_rate
                p95 = [int]$h.metrics.overall.latency_p95_ms
                notes = [string]$h.meta.iterationNotes
            }
        } catch { }
    }
}

if (-not $DebugRun) {
$sb = [System.Text.StringBuilder]::new()
function Add-ReportLine([string]$Line = '') { [void]$sb.AppendLine($Line) }

Add-ReportLine '# M2 答疑评测报告（T2.14）'
Add-ReportLine ''
Add-ReportLine '> 依据：`docs/spec/M2-eval-set.md`（指标口径）、`docs/spec/M2-ai-chat.md`（RAG/兜底/降级）、`Implements.md` §2/§11.1（内部签名）。'
Add-ReportLine '> 执行方式：`scripts/eval-m2.ps1` 启动 ai-service（local profile/8081），对 `docs/eval/M2-eval-set.json` 100 条逐条**真实签名调用** `POST /internal/v1/chat`（DashScope）。'
Add-ReportLine ''
Add-ReportLine '## 1. 执行摘要'
Add-ReportLine ''
Add-ReportLine '| 项 | 值 |'
Add-ReportLine '| --- | --- |'
Add-ReportLine ("| 轮次 | {0}（{1}） |" -f $Round, $RoundLabel)
Add-ReportLine ("| 评测集 | 100 条（P=74 / N=26），`docs/eval/M2-eval-set.json` v{0} |" -f $evalDoc.meta.version)
Add-ReportLine ("| 执行时间 | {0} → {1}（启动 {2}s + 评测 {3}s） |" -f
    $config.execution.started_at, $config.execution.finished_at, $startupSeconds, $evalDuration)
Add-ReportLine ("| ai-service | `{0}`（构建于 {1}，端口 {2}） |" -f $script:JarPath, $config.execution.ai_service_jar_built_at, $AiPort)
Add-ReportLine ("| 模型 / embedding | {0} / {1}（{2} 维） |" -f $config.ai_model, $config.embedding_model, $config.embedding_dimensions)
Add-ReportLine ("| 检索参数 | topK={0}，相似度阈值={1}，ef_search={2}，chunk={3}/{4} |" -f
    $config.top_k, $config.similarity_threshold, $config.ef_search, $config.chunk_size, $config.chunk_overlap)
Add-ReportLine ("| 语料 | documentId 90001–90006，ACTIVE 文档 {0}，chunk {1}，version {2}–{3}（{4}） |" -f
    $corpusDb.active_documents, $corpusDb.total_chunks, $corpusDb.version_min, $corpusDb.version_max,
    $(if ($corpusDb.available) { '本次 pgvector 实测' } else { 'T2.10 seed 已知值，未实测' }))
Add-ReportLine ("| 原始 JSON | `{0}`（含逐条明细） |" -f $script:ResultsPath)
Add-ReportLine ''
Add-ReportLine '## 2. 质量门禁（对照 M2-eval-set §1.1）'
Add-ReportLine ''
$gateRows = @(
    @{ Name = 'P 集引用命中率'; Target = '≥ 90%'; Actual = (Format-Rate $pCitationRate) + "（$($pCitationHits.Count)/$($pRes.Count)）"; Pass = ($pCitationRate -ge 0.90) },
    @{ Name = 'P 集无引用率'; Target = '= 0'; Actual = (Format-Rate $pNoCitationRate) + "（$($pNoCitation.Count)/$($pRes.Count)）"; Pass = ($pNoCitation.Count -eq 0) },
    @{ Name = 'N 集兜底正确率'; Target = '≥ 90%'; Actual = (Format-Rate $nCorrectRate) + "（$($nCorrect.Count)/$($nRes.Count)）"; Pass = ($nCorrectRate -ge 0.90) }
)
Add-ReportLine '| 指标 | 目标 | 实测 | 判定 |'
Add-ReportLine '| --- | --- | --- | --- |'
foreach ($g in $gateRows) {
    Add-ReportLine ("| {0} | {1} | {2} | {3} |" -f $g.Name, $g.Target, $g.Actual, $(if ($g.Pass) { '✅ PASS' } else { '❌ FAIL' }))
}
Add-ReportLine ("| 综合判定 | — | — | {0} |" -f $(if ($metrics.gates.all_pass) { '✅ 可进入 G4/G5 质量门禁' } else { '❌ 未达门禁，见失败明细与迭代记录' }))
Add-ReportLine ''
Add-ReportLine ('> 说明：P 集 answer 关键词命中率（≥2 个关键词）为辅助指标（{0}），不是质量门禁；引用命中按 `citation.title` 与 `expected.document_title` **全等**匹配（primary）。' -f (Format-Rate $pAnswerRate))
Add-ReportLine ('> 辅助指标 **strict 引用命中率**（G5 增强，不参与门禁）：{0}（{1}/{2}）= `citation.title` 全等 + 期望 `chunk_keywords`/`answer_keywords` 至少一个在 `citation.snippet` 或 `answer` 中字面命中；用于观察引用片段对期望知识点的覆盖程度（仍非语义判定）。' -f (Format-Rate $pStrictCitationRate), $pStrictCitationHits.Count, $pRes.Count)
Add-ReportLine ''
Add-ReportLine '## 3. 指标总览'
Add-ReportLine ''
Add-ReportLine '| 集合 | 条数 | HTTP 成功 | 通过 | 通过率 | 引用命中(primary) | strict 引用命中 | 无引用 | P50(ms) | P95(ms) |'
Add-ReportLine '| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |'
Add-ReportLine ("| P（可答） | {0} | {1} | {2} | {3} | {4} | {5} | {6} | {7} | {8} |" -f
    $pRes.Count, $pExecuted.Count, $metrics.p.pass_count, (Format-Rate $pPassRate),
    $metrics.p.citation_hit, $metrics.p.strict_citation_hit, $metrics.p.no_citation,
    $metrics.p.latency_p50_ms, $metrics.p.latency_p95_ms)
Add-ReportLine ("| N（不可答/兜底） | {0} | {1} | {2} | {3} | — | — | — | {4} | {5} |" -f
    $nRes.Count, $nExecuted.Count, $nCorrect.Count, (Format-Rate $nCorrectRate),
    $metrics.n.latency_p50_ms, $metrics.n.latency_p95_ms)
Add-ReportLine ("| 合计 | {0} | {1} | — | — | — | — | — | {2} | {3} |" -f
    $metrics.total, ($metrics.total - $metrics.http_failures), $metrics.overall.latency_p50_ms, $metrics.overall.latency_p95_ms)
Add-ReportLine ''
Add-ReportLine '### 3.1 P 集按课程'
Add-ReportLine ''
Add-ReportLine '| courseId | 文档标题 | 条数 | 引用命中(primary) | 命中率 | strict 引用命中 | strict 命中率 | P95(ms) |'
Add-ReportLine '| --- | --- | --- | --- | --- | --- | --- | --- |'
foreach ($group in @($pRes | Group-Object { [int]$_.course_id } | Sort-Object { [int]$_.Name })) {
    $cid = [int]$group.Name
    $hits = @($group.Group | Where-Object { $_.judge.citation_hit -eq $true }).Count
    $strictHits = @($group.Group | Where-Object { $_.judge.strict_citation_hit -eq $true }).Count
    $lat = @($group.Group | ForEach-Object { [double]$_.client_latency_ms })
    Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} | {5} | {6} | {7} |" -f
        $cid, (Format-Cell $titleByCourse[$cid] 40), $group.Count, $hits,
        (Format-Rate ($hits / [double]$group.Count)), $strictHits,
        (Format-Rate ($strictHits / [double]$group.Count)), (Get-Percentile -Values $lat -Percentile 95))
}
Add-ReportLine ''
Add-ReportLine '### 3.2 P 集按题型'
Add-ReportLine ''
Add-ReportLine '| 题型 | 条数 | 引用命中 | 命中率 | answer 关键词命中率(≥2) |'
Add-ReportLine '| --- | --- | --- | --- | --- |'
foreach ($group in @($pRes | Group-Object { [string]$_.category } | Sort-Object Name)) {
    $hits = @($group.Group | Where-Object { $_.judge.citation_hit -eq $true }).Count
    $ans = @($group.Group | Where-Object { $_.judge.answer_hit -eq $true }).Count
    Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} |" -f
        $group.Name, $group.Count, $hits, (Format-Rate ($hits / [double]$group.Count)),
        (Format-Rate ($ans / [double]$group.Count)))
}
Add-ReportLine ''
Add-ReportLine '### 3.3 N 集按分类'
Add-ReportLine ''
Add-ReportLine '| 分类 | 条数 | 兜底正确 | 正确率 | 兜底类型分布 |'
Add-ReportLine '| --- | --- | --- | --- | --- |'
foreach ($group in @($nRes | Group-Object { [string]$_.category } | Sort-Object Name)) {
    $correct = @($group.Group | Where-Object { $_.judge.fallback_correct -eq $true }).Count
    $types = @($group.Group | Group-Object { [string]$_.fallbackType } | ForEach-Object { "$($_.Name)=$($_.Count)" }) -join '，'
    Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} |" -f
        $group.Name, $group.Count, $correct, (Format-Rate ($correct / [double]$group.Count)), $types)
}
Add-ReportLine ''
Add-ReportLine '## 4. 失败明细'
Add-ReportLine ''
if ($aiLogDiagnostics.fallback_model_failed -gt 0) {
    Add-ReportLine ('> ⚠ 诊断提示：ai-service 日志出现 `cause=MODEL_FAILED` {0} 次——P 集失败不是"问题太宽/期望 title 错"，而是**模型调用链本身失败**（检索已命中、未进入模型 HTTP 调用）。请先按报告 §7 的 ai-service 日志与失败明细定位；此类源码/依赖级故障无法通过调整评测问题或期望消除。' -f
        $aiLogDiagnostics.fallback_model_failed)
    Add-ReportLine ''
}
$failed = @($script:Results | Where-Object { $_.pass -ne $true })
if ($failed.Count -eq 0) {
    Add-ReportLine '无失败条目。'
} else {
    Add-ReportLine ('共 {0} 条失败（P={1}，N={2}；HTTP 失败 {3} 条）。' -f $failed.Count,
        @($failed | Where-Object { $_.set -eq 'P' }).Count, @($failed | Where-Object { $_.set -eq 'N' }).Count,
        @($failed | Where-Object { $_.http_status -ne 200 }).Count)
    Add-ReportLine ''
    Add-ReportLine '| ID | 集合 | 问题 | 期望 | 实际 | 原因 | traceId |'
    Add-ReportLine '| --- | --- | --- | --- | --- | --- | --- |'
    foreach ($f in $failed) {
        $expectedText = if ($f.set -eq 'P') {
            'title=' + [string]$f.expected.document_title + '；answer_keywords=' + (@($f.expected.answer_keywords) -join '/')
        } else {
            'fallbackType∈[' + (@($f.expected.fallback_allowed) -join ',') + ']；citations=[]'
        }
        $actualText = if ($f.http_status -ne 200) {
            "HTTP=$($f.http_status) code=$($f.code) error=$($f.request_error)"
        } elseif ($f.set -eq 'P') {
            "fallback=$($f.fallback) type=$($f.fallbackType) citations=$(($f.citation_titles | Measure-Object).Count) titles=" +
                ((@($f.citation_titles) | Select-Object -Unique) -join '；')
        } else {
            "fallback=$($f.fallback) type=$($f.fallbackType) citations=$((@($f.citations)).Count)"
        }
        Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} | {5} | `{6}` |" -f
            $f.id, $f.set, (Format-Cell $f.question 34), (Format-Cell $expectedText 42),
            (Format-Cell $actualText 48), (Format-Cell $f.fail_reason 42), $f.traceId)
    }
}
Add-ReportLine ''
Add-ReportLine '## 5. 评测集自检'
Add-ReportLine ''
Add-ReportLine '| 检查项 | 结果 | 明细 |'
Add-ReportLine '| --- | --- | --- |'
foreach ($line in $script:SelfChecks) { Add-ReportLine $line }
Add-ReportLine ''
Add-ReportLine '## 6. 配置与留证（版本可复现）'
Add-ReportLine ''
Add-ReportLine '| 配置项 | 值 |'
Add-ReportLine '| --- | --- |'
Add-ReportLine ("| 聊天模型 | {0}（配置默认 {1}） |" -f $config.ai_model, $config.ai_model_config_default)
Add-ReportLine ("| embedding | {0}，{1} 维 |" -f $config.embedding_model, $config.embedding_dimensions)
Add-ReportLine ("| 相似度阈值 / topK / ef_search | {0} / {1} / {2} |" -f $config.similarity_threshold, $config.top_k, $config.ef_search)
Add-ReportLine ("| 切分 chunk size/overlap | {0} / {1} |" -f $config.chunk_size, $config.chunk_overlap)
Add-ReportLine ("| temperature / max_tokens | {0} / {1} |" -f $config.temperature, $config.max_tokens)
Add-ReportLine ("| FAQ limit / 低置信缓存 TTL | {0} / {1}s |" -f $config.fallback_faq_limit, $config.lowconf_cache_ttl_seconds)
Add-ReportLine ("| 语料 documentId / title | 90001–90006（6 篇，见 `docs/kb/README.md` §1） |")
$perCourseText = if ($corpusDb.available) {
    (($corpusDb.per_course | ForEach-Object { "course$($_.course_id)=$($_.chunks)" }) -join '，')
} else { '（未实测）' }
Add-ReportLine ("| 语料 chunk 数 | 合计 {0}；逐课程 {1} |" -f $corpusDb.total_chunks, $perCourseText)
Add-ReportLine ("| 语料 version | {0}–{1}（ACTIVE 文档 {2}） |" -f $corpusDb.version_min, $corpusDb.version_max, $corpusDb.active_documents)
Add-ReportLine ("| 健康 | status={0}，postgres={1}，pgvector={2}，redis={3}，dashscope configured={4} |" -f
    $config.health.status, $config.health.postgres, $config.health.pgvector, $config.health.redis, $config.health.dashscope_configured)
Add-ReportLine ("| 执行时间 | {0} → {1}；启动 {2}s；评测 {3}s |" -f
    $config.execution.started_at, $config.execution.finished_at, $config.execution.startup_seconds, $config.execution.eval_seconds)
Add-ReportLine ("| 复现命令 | `.\\scripts\\eval-m2.ps1 -Round {0}` |" -f $Round)
Add-ReportLine ''
Add-ReportLine '### traceId 样例（请求体 traceId 与响应 traceId 一致）'
Add-ReportLine ''
foreach ($sample in @($config.trace_samples.p_success)) {
    Add-ReportLine ('- P 成功样例：`{0}` → traceId `{1}`（响应 `{2}`），citations={3}' -f
        $sample.id, $sample.traceId, $sample.response_traceId, ((@($sample.citations)) -join '；'))
}
foreach ($sample in @($config.trace_samples.n_correct)) {
    Add-ReportLine ('- N 兜底样例：`{0}` → traceId `{1}`（响应 `{2}`），fallbackType={3}' -f
        $sample.id, $sample.traceId, $sample.response_traceId, $sample.fallbackType)
}
foreach ($sample in @($config.trace_samples.p_failure)) {
    Add-ReportLine ('- P 失败样例：`{0}` → traceId `{1}`，原因：{2}' -f $sample.id, $sample.traceId, $sample.reason)
}
$traceidOk = $metrics.overall.traceid_match
$traceidTotal = $metrics.overall.traceid_total
Add-ReportLine ("- traceId 一致性：{0}/{1} 条 HTTP 成功响应 traceId 与请求体一致。" -f $traceidOk, $traceidTotal)
Add-ReportLine ''
Add-ReportLine '### ai-service 日志摘要（不含 question 明文，仅 traceId/queryHash/cause）'
Add-ReportLine ''
Add-ReportLine '| 指标 | 数量 |'
Add-ReportLine '| --- | --- |'
Add-ReportLine ("| chat answered（正常回答） | {0} |" -f $aiLogDiagnostics.answered)
Add-ReportLine ("| fallback cause=LOW_SIMILARITY | {0} |" -f $aiLogDiagnostics.fallback_low_similarity)
Add-ReportLine ("| fallback cause=NO_CITATION | {0} |" -f $aiLogDiagnostics.fallback_no_citation)
Add-ReportLine ("| fallback cause=MODEL_FAILED | {0} |" -f $aiLogDiagnostics.fallback_model_failed)
Add-ReportLine ("| fallback cause=RETRIEVAL_FAILED | {0} |" -f $aiLogDiagnostics.fallback_retrieval_failed)
Add-ReportLine ("| 低置信缓存命中 | {0} |" -f $aiLogDiagnostics.lowconf_cache_hit)
Add-ReportLine ("| WARN / ERROR 行数 | {0} / {1} |" -f $aiLogDiagnostics.warn_lines, $aiLogDiagnostics.error_lines)
Add-ReportLine ''
if (@($aiLogDiagnostics.samples).Count -gt 0) {
    Add-ReportLine '```text'
    foreach ($sample in @($aiLogDiagnostics.samples)) { Add-ReportLine ([string]$sample) }
    Add-ReportLine '```'
    Add-ReportLine ''
}
Add-ReportLine '## 7. 迭代记录'
Add-ReportLine ''
Add-ReportLine '| 轮次 | 时间 | P 引用命中率 | P 无引用率 | N 兜底正确率 | P95(ms) | 说明 |'
Add-ReportLine '| --- | --- | --- | --- | --- | --- | --- |'
foreach ($h in $history) {
    Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} | {5} | {6} |" -f
        $h.round, $h.time, (Format-Rate $h.p_citation_hit_rate), (Format-Rate $h.p_no_citation_rate),
        (Format-Rate $h.n_correct_rate), $h.p95, (Format-Cell $h.notes 40))
}
Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} | {5} | {6} |" -f
    $Round, (Get-Date).ToString('yyyy-MM-dd HH:mm:ss'), (Format-Rate $pCitationRate), (Format-Rate $pNoCitationRate),
    (Format-Rate $nCorrectRate), $metrics.overall.latency_p95_ms, (Format-Cell $IterationNotes 40))
if ($history.Count -eq 0 -and [string]::IsNullOrWhiteSpace($IterationNotes)) {
    Add-ReportLine ''
    Add-ReportLine '> 首轮；若 P 集引用命中率 < 90%，按约定最多两轮迭代（优先调整问题/期望，不改阈值/源码），并在此记录。'
}
Add-ReportLine ''
Add-ReportLine '## 8. JSON 摘要'
Add-ReportLine ''
Add-ReportLine '```json'
$summaryObj = [ordered]@{
    generatedAt = $config.execution.finished_at
    round = $Round
    roundLabel = $RoundLabel
    metrics = $metrics
    config = [ordered]@{
        ai_model = $config.ai_model
        embedding = "$($config.embedding_model)/$($config.embedding_dimensions)"
        similarity_threshold = $config.similarity_threshold
        top_k = $config.top_k
        ef_search = $config.ef_search
        chunk = "$($config.chunk_size)/$($config.chunk_overlap)"
        corpus_documents = $corpusDb.active_documents
        corpus_chunks = $corpusDb.total_chunks
        corpus_version = "$($corpusDb.version_min)-$($corpusDb.version_max)"
    }
    execution = $config.execution
    trace_samples = $config.trace_samples
}
Add-ReportLine ($summaryObj | ConvertTo-Json -Depth 10)
Add-ReportLine '```'
Add-ReportLine ''
Add-ReportLine '## 9. 已知限制'
Add-ReportLine ''
Add-ReportLine '- 门禁口径的引用命中（primary）为 `citation.title` 全等 + `citation.snippet` 非空；本轮新增辅助指标 strict 引用命中 = primary + 期望 `chunk_keywords`/`answer_keywords` 至少一个在 `citation.snippet` 或 `answer` 中字面命中（G5 增强）。**chunk 级精确定位**（期望片段是否被引用、引用是否覆盖全部知识点）仍未做语义判定，由 `chunk_keywords` 提供语料侧可核验锚点（本次已 100% 字面命中语料）；strict 仅用于观察片段覆盖度，不改变已批准门禁。'
Add-ReportLine '- 答案关键词采用字面包含判定（精确匹配），模型同义改写可能造成误判；该指标仅辅助、不参与门禁。'
Add-ReportLine '- 单条网络/5xx 最多重试 1 次；重试后仍失败记为失败，不伪造成功。'
Add-ReportLine '- N 集 FAQ 库当前为空（T2.12 未启用 FAQ），允许 `fallbackType=NONE`；带 `faqs[]` 时应命中 `faq_keywords`（本次无 FAQ 命中）。'
Add-ReportLine ('- 低置信兜底结果有 Redis 短时缓存（TTL {0}s）；同一问题在缓存期内会直接复用兜底，属设计行为。' -f $config.lowconf_cache_ttl_seconds)
Add-ReportLine ''
Add-ReportLine '## 10. 结论与门禁建议'
Add-ReportLine ''
if ($metrics.gates.all_pass) {
    Add-ReportLine ('本轮达成 M2-eval-set §1.1 三项质量门禁：P 集引用命中率 {0}（≥90%）、无引用率 {1}（=0）、N 集兜底正确率 {2}（≥90%）。建议作为 G4/G5 的 T2.14 评测证据。' -f
        (Format-Rate $pCitationRate), (Format-Rate $pNoCitationRate), (Format-Rate $nCorrectRate))
} else {
    if ($aiLogDiagnostics.fallback_model_failed -gt 0) {
        Add-ReportLine ('本轮**未达成**全部质量门禁：P 引用命中率 {0}、无引用率 {1}、N 兜底正确率 {2}。已定位为 **ai-service 模型调用链源码级阻塞**（日志 `cause=MODEL_FAILED` {3} 次；见 §4 诊断提示与 §11），与评测问题措辞、期望 title、阈值无关，调整评测集无法修复；需由 ai-service 代码/依赖修复后重跑本脚本（脚本可一键复现）。' -f
            (Format-Rate $pCitationRate), (Format-Rate $pNoCitationRate), (Format-Rate $nCorrectRate), $aiLogDiagnostics.fallback_model_failed)
    } else {
        Add-ReportLine ('本轮**未达成**全部质量门禁：P 引用命中率 {0}、无引用率 {1}、N 兜底正确率 {2}。需按失败明细诊断（问题过宽/期望 title 错/阈值/模型异常），优先调整问题与期望后重跑并记录迭代。' -f
            (Format-Rate $pCitationRate), (Format-Rate $pNoCitationRate), (Format-Rate $nCorrectRate))
    }
}
Add-ReportLine ''
Add-ReportLine '---'
Add-ReportLine ('_本报告由 `scripts/eval-m2.ps1` 自动生成；逐条原始结果：`{0}`；执行日志：`{1}`。_' -f $script:ResultsPath, $script:EvalLogPath)

[System.IO.File]::WriteAllText($script:ReportPath, $sb.ToString(), [System.Text.UTF8Encoding]::new($false))
Write-Log "Markdown 报告已写入：$($script:ReportPath)"
} else {
    Write-Log "DebugRun：跳过 Markdown 报告生成（不污染 docs/evidence/M2-eval-report.md）"
}
Write-Log "完成：P 引用命中率 $(Format-Rate $pCitationRate)，N 兜底正确率 $(Format-Rate $nCorrectRate)，P95=$($metrics.overall.latency_p95_ms)ms"
if (-not $metrics.gates.all_pass -and -not $DebugRun) {
    Write-Log 'WARN: 质量门禁未全部通过——请查看报告 §4 失败明细并按约定迭代（优先改问题/期望，不改阈值/源码）。'
}
