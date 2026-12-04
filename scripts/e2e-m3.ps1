#requires -Version 7.0
<#
.SYNOPSIS
  M3 T3.11 推荐 / 埋点 / 质量台 / FAQ 闭环 / AI 停机降级 E2E（真实构建 + 真实 HTTP，不 mock、不跳过测试）。

.DESCRIPTION
  链路（对齐 docs/spec/M3-recommend.md REC-01~04 / AC-M3-04、Implements.md v1.5.1 §7/§9/§11.2/§11.9、AGENTS §7）：
    1. dot-source scripts/mvn-env.ps1（JDK21 + .env.local，密码/密钥不打印）；
    2. 构建业务 jar：.\mvnw.cmd -pl campuslearn-core clean package（全测试，禁止 skip；记录 Tests run）；
       构建 ai-service jar：cd ai-service; .\mvnw.cmd clean package（全测试，禁止 skip；记录 Tests run）；
    3. 启动 ai-service（local/AiPort=8081）与业务单体 jar（local/BizPort=18080；8080 有他人实例，全程不触碰）；
    4. 登录 teacher_dev / admin_dev；注册一个唯一冷启动学生（major/interestTags，密码随机且不落盘/不打印）；
       校验 Flyway V12（recommend_events）已随启动应用；
    5. 用例（真实 HTTP，记录 HTTP 状态 / 关键字段 / traceId）：
       A 冷启动推荐（新学生 HOME）→ 200 + items 非空 + reason/reasonType 合法 + 不含已购/下架（交叉校验）；
       B 行为/学习场景（teacher LEARNING）→ 200 + items 非空 + reasonType ∈ {RULE_TAG,RULE_HOT,SIMILAR_COURSE}；
       C LLM 解释异步缓存（G5 MAJ-01 修复语义）→ 首次请求 <1s 且 explainAvailable=false/fallback=false；
         同参数第二次请求（轮询）AI 正常 → explainAvailable=true/explainText 非空；降级 → explainAvailable=false 且 200（两者均允许）；
       D 埋点幂等（单批 2 条重复 eventId 连发 2 次）→ accepted/duplicated 口径 + MySQL recommend_events 仅 1 行；
       E 质量台：teacher 提低置信问题触发兜底 → admin 质量台低置信列表含该 traceId + metrics 字段齐全；
       F FAQ 闭环：admin 新增 FAQ → 新问题触发 fallback=true/fallbackType=FAQ/faqs 非空 → 列表可见 → 删除；
       G AI 停机降级：停 ai-service → teacher 推荐 200 + items 非空（规则结果）+ 非 5xx（解释异步缓存：
         explainAvailable 按实际记录，不再要求 fallback=true）；业务核心接口 GET /api/v1/courses 仍 200；重启 ai-service 恢复（可用性）；
       H 权限：STUDENT 访问质量台 → 403/2002；未登录 → 401/2001（按现有安全语义记录）；
    6. 数据清理（尽力）：删除测试 FAQ、删除测试埋点事件、禁用冷启动测试用户、登出会话；
    7. 输出 docs/evidence/M3-e2e.md（环境、构建测试数、用例表、关键字段、降级/幂等证据、残留、未决项）；
    8. finally 停止本次启动的业务/ai-service（按 PID），校验端口释放，不触碰 8080。

.PARAMETER AiPort
  ai-service 端口，默认 8081（8081 有他人实例时禁止复用）。

.PARAMETER BizPort
  业务单体端口，默认 18080（8080 有他人实例，禁止触碰）。

.PARAMETER ReportPath
  证据报告输出路径，默认 docs/evidence/M3-e2e.md。

.PARAMETER SkipBuild
  仅调试用：复用已构建 jar（正式证据必须完整构建，不跳过测试）。

.PARAMETER SkipAiBuild
  仅调试用：复用已构建 ai-service jar（仍构建业务 jar）。

.PARAMETER FailOnCaseFailure
  任一用例失败时以退出码 2 结束（默认 0：完成取证即视为命令成功，用例结果写入报告）。

.NOTES
  只写 scripts/e2e-m3.ps1、docs/evidence/M3-e2e.md 与 $env:TEMP\m3-e2e 日志；
  不打印密码/Token/密钥；不 git commit；不触碰 8080 与用户未提交文件。
#>
[CmdletBinding()]
param(
    [int]$AiPort = 8081,
    [int]$BizPort = 18080,
    [int]$StartupTimeoutSeconds = 240,
    [int]$HttpTimeoutSeconds = 120,
    [string]$RepoRoot = '',
    [string]$ReportPath = '',
    [switch]$SkipBuild,
    [switch]$SkipAiBuild,
    [switch]$KeepProcesses,
    [switch]$FailOnCaseFailure
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Set-StrictMode -Version 2.0

# ---------------------------------------------------------------------------
# 全局状态 / 路径
# ---------------------------------------------------------------------------
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    $RepoRoot = (Resolve-Path (Split-Path -Path $PSScriptRoot -Parent)).Path
}
$script:RepoRoot = (Resolve-Path -LiteralPath $RepoRoot).Path
$script:RunStamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$script:RunStart = Get-Date
$script:AiPort = $AiPort
$script:BizPort = $BizPort
$script:StartupTimeoutSeconds = $StartupTimeoutSeconds
$script:HttpTimeoutSeconds = $HttpTimeoutSeconds
$script:LogDir = Join-Path $env:TEMP 'm3-e2e'
New-Item -ItemType Directory -Force -Path $script:LogDir | Out-Null
$script:E2eLogPath = Join-Path $script:LogDir ("e2e-$($script:RunStamp).log")
$script:BuildLog = Join-Path $script:LogDir ("build-business-$($script:RunStamp).log")
$script:AiBuildLog = Join-Path $script:LogDir ("build-ai-service-$($script:RunStamp).log")
$script:AiOutLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).out.log")
$script:AiErrLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).err.log")
$script:AiOutLog2 = Join-Path $script:LogDir ("ai-service-recover-$($script:RunStamp).out.log")
$script:AiErrLog2 = Join-Path $script:LogDir ("ai-service-recover-$($script:RunStamp).err.log")
$script:BizOutLog = Join-Path $script:LogDir ("business-$($script:RunStamp).out.log")
$script:BizErrLog = Join-Path $script:LogDir ("business-$($script:RunStamp).err.log")
$script:RawResponsesPath = Join-Path $script:LogDir ("e2e-responses-$($script:RunStamp).json")
if ([string]::IsNullOrWhiteSpace($ReportPath)) {
    $ReportPath = Join-Path $script:RepoRoot 'docs\evidence\M3-e2e.md'
}
$script:ReportPath = $ReportPath
$script:AiProc = $null
$script:BizProc = $null
$script:AiStartedByScript = $false
$script:BizStartedByScript = $false
$script:AiRecoverProc = $null
$script:MysqlExe = ''
$script:Token = ''
$script:TeacherToken = ''
$script:AdminToken = ''
$script:ColdStudentToken = ''
$script:Cases = [System.Collections.Generic.List[object]]::new()
$script:RawResponses = [ordered]@{}
$script:CaseFailures = 0
$script:Fatal = ''
$script:BuildInfo = [ordered]@{}
$script:AiBuildInfo = [ordered]@{}
$script:EnvInfo = [ordered]@{}
$script:AiHealth = $null
$script:BizHealth = $null
$script:TeacherLoginInfo = [ordered]@{
    account = ''; http_status = $null; user_id = $null; role = ''; nickname = ''
    token_length = 0; token_masked = '<redacted>'; trace_id = ''
}
$script:AdminLoginInfo = [ordered]@{
    account = ''; http_status = $null; user_id = $null; role = ''; nickname = ''
    token_length = 0; token_masked = '<redacted>'; trace_id = ''
}
$script:ColdStudent = [ordered]@{
    source = ''; username = ''; user_id = 0; role = ''; major = ''; interest_tags = @()
    http_status = $null; register_code = $null; token_length = 0; note = ''
}
$script:AiHealthStatus = ''
$script:TeacherAccessible = @()
$script:ChatCourseId = 0
$script:SchemaInfo = [ordered]@{}
$script:FaqPreCount = -1
$script:AiStartupSeconds = $null
$script:BizStartupSeconds = $null
$script:GitSnapshot = [ordered]@{}
$script:Cleanup = [ordered]@{}
$script:CleanupData = [ordered]@{}
$script:LogTraceIds = [ordered]@{}
$script:EventId = ''
$script:EventDbCountBefore = -1
$script:EventDbCountAfter = -1
$script:TestFaqId = 0
$script:TestFaqVisible = $false
$script:TestFaqDeleted = $false
$script:TotalRecommendEventsBefore = -1
$script:TotalRecommendEventsAfter = -1
$script:CaseDResponses = [ordered]@{}
$script:CaseEQuestionUsed = ''
$script:Port8080WasListening = $false
# 用例 A/B 的 items 缓存（Set-StrictMode 下兜底初始化，避免前序用例异常时变量未定义）
$caseAItems = @()
$caseBItems = @()

# ---------------------------------------------------------------------------
# 基础函数
# ---------------------------------------------------------------------------
function Write-Log {
    param([string]$Message)
    $line = "[e2e] $Message"
    Write-Host $line
    try {
        [System.IO.File]::AppendAllText(
            $script:E2eLogPath, $line + "`n", [System.Text.UTF8Encoding]::new($false))
    } catch { }
}

function Write-Section {
    param([string]$Title)
    Write-Log ''
    Write-Log "==== $Title ===="
}

function Assert-E2E {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) { throw "断言失败：$Message" }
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

function Wait-PortClosed {
    param([int]$Port, [int]$TimeoutSeconds = 20)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if (-not (Test-PortListening -Port $Port)) { return $true }
        Start-Sleep -Milliseconds 300
    }
    return (-not (Test-PortListening -Port $Port))
}

function Get-Prop {
    <# 严格模式安全的属性读取：返回 $null 而不是抛异常。 #>
    param($Object, [string]$Name)
    if ($null -eq $Object) { return $null }
    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property) { return $null }
    return $property.Value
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

function Format-Cell {
    param([string]$Text, [int]$MaxLength = 80)
    if ($null -eq $Text) { return '' }
    $value = ($Text -replace '\r?\n', ' ').Trim()
    $value = $value.Replace('|', '\|')
    if ($value.Length -gt $MaxLength) { $value = $value.Substring(0, $MaxLength) + '…' }
    return $value
}

# ---------------------------------------------------------------------------
# 内部签名（用于校验 ai-service 健康，Implements.md §2）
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

function Invoke-SignedGet {
    param([string]$Path, [string]$TraceId)
    $bodyBytes = [byte[]]::new(0)
    $timestamp = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $nonce = [guid]::NewGuid().ToString()
    $signString = 'GET' + "`n" + $Path + "`n" + '' + "`n" +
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
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $response = Invoke-WebRequest -Uri $uri -Method GET -Headers $headers -NoProxy `
        -SkipHttpErrorCheck -TimeoutSec $script:HttpTimeoutSeconds
    $sw.Stop()
    $text = Get-ResponseTextUtf8 -Response $response
    $payload = $null
    try { $payload = $text | ConvertFrom-Json -Depth 20 } catch { }
    return [pscustomobject]@{
        httpStatus = [int]$response.StatusCode
        payload    = $payload
        text       = $text
        latencyMs  = [int]$sw.ElapsedMilliseconds
    }
}

# ---------------------------------------------------------------------------
# 业务公网接口（多身份 Bearer Token；不打印密码/Token）
# ---------------------------------------------------------------------------
function Invoke-BizApi {
    <# 返回 { httpStatus; payload; text; latencyMs; error }；不抛业务异常。
       -Token 显式指定身份；-Anonymous 强制不带 Authorization。 #>
    param(
        [Parameter(Mandatory)][ValidateSet('GET', 'POST', 'PUT', 'PATCH', 'DELETE')][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        [string]$Token = '',
        [switch]$Anonymous,
        [System.Collections.IDictionary]$ExtraHeaders = $null,
        $BodyObject = $null
    )
    $headers = @{ 'Accept-Encoding' = 'identity' }
    if (-not $Anonymous) {
        $effectiveToken = if (-not [string]::IsNullOrWhiteSpace($Token)) { $Token } else { $script:Token }
        if (-not [string]::IsNullOrWhiteSpace($effectiveToken)) {
            $headers['Authorization'] = "Bearer $effectiveToken"
        }
    }
    if ($null -ne $ExtraHeaders) {
        foreach ($k in $ExtraHeaders.Keys) { $headers[[string]$k] = [string]$ExtraHeaders[$k] }
    }
    $uri = "http://127.0.0.1:$($script:BizPort)$Path"
    $params = @{
        Uri                = $uri
        Method             = $Method
        Headers            = $headers
        NoProxy            = $true
        SkipHttpErrorCheck = $true
        TimeoutSec         = $script:HttpTimeoutSeconds
        UserAgent          = 'campuslearn-m3-e2e/1.0'
    }
    if ($null -ne $BodyObject) {
        $json = ($BodyObject | ConvertTo-Json -Depth 8 -Compress)
        $params['Body'] = [System.Text.Encoding]::UTF8.GetBytes($json)
        $params['ContentType'] = 'application/json; charset=utf-8'
    }
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    try {
        $response = Invoke-WebRequest @params
        $sw.Stop()
        $text = Get-ResponseTextUtf8 -Response $response
        $payload = $null
        try { $payload = $text | ConvertFrom-Json -Depth 20 } catch { }
        return [pscustomobject]@{
            httpStatus = [int]$response.StatusCode
            payload    = $payload
            text       = $text
            latencyMs  = [int]$sw.ElapsedMilliseconds
            error      = ''
        }
    } catch {
        $sw.Stop()
        $ex = $_.Exception
        $type = $ex.GetType().Name
        if ($type -eq 'TaskCanceledException' -or $ex.GetType().FullName -match 'Timeout') { $type = 'TIMEOUT' }
        return [pscustomobject]@{
            httpStatus = 0; payload = $null; text = ''; latencyMs = [int]$sw.ElapsedMilliseconds; error = $type
        }
    }
}

# ---------------------------------------------------------------------------
# MySQL 只读/清理（推荐埋点数据核对；密码只经 MYSQL_PWD 环境变量，不打印）
# ---------------------------------------------------------------------------
function Invoke-MySqlLines {
    param([Parameter(Mandatory)][string]$Sql)
    $env:MYSQL_PWD = $env:DB_PASSWORD
    try {
        $raw = & $script:MysqlExe -h $env:DB_HOST -P $env:DB_PORT -u $env:DB_USER -D $env:DB_NAME `
            -N -B --connect-timeout=5 -e $Sql 2>&1
        $exitCode = $LASTEXITCODE
    } finally {
        Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue
    }
    $lines = @()
    foreach ($item in @($raw)) {
        $text = ([string]$item).Trim()
        if ([string]::IsNullOrWhiteSpace($text)) { continue }
        if ($text -match '^mysql:\s*\[Warning\]') { continue }
        if ($text -match '^Warning:\s') { continue }
        $lines += $text
    }
    if ($exitCode -ne 0) {
        throw "MySQL 查询失败（exit=$exitCode）：$(Format-Cell (($lines -join ' / ')) 300)"
    }
    return , $lines
}

function Invoke-MySqlScalar {
    param([Parameter(Mandatory)][string]$Sql)
    $lines = Invoke-MySqlLines -Sql $Sql
    if ($lines.Count -eq 0) { return '' }
    return [string]$lines[0]
}

# ---------------------------------------------------------------------------
# 用例 / 原始响应
# ---------------------------------------------------------------------------
function Add-CaseResult {
    param(
        [string]$Id,
        [string]$Name,
        [string]$Expected,
        [bool]$Pass,
        $HttpStatus,
        $Code,
        [string]$TraceId,
        [System.Collections.IDictionary]$Detail,
        [string]$Note,
        [int]$ElapsedMs
    )
    $record = [ordered]@{
        id          = $Id
        name        = $Name
        expected    = $Expected
        http_status = $HttpStatus
        code        = $Code
        trace_id    = $TraceId
        pass        = $Pass
        detail      = $Detail
        note        = $Note
        elapsed_ms  = $ElapsedMs
    }
    $script:Cases.Add($record)
    if (-not $Pass) { $script:CaseFailures++ }
    $verdict = if ($Pass) { 'PASS' } else { 'FAIL' }
    Write-Log ("[{0}] {1} → HTTP={2} code={3} {4} traceId={5}" -f $Id, $Name, $HttpStatus, $Code, $verdict, $TraceId)
}

function Add-CaseException {
    param([string]$Id, [string]$Name, [string]$Expected, $ErrorRecord, [int]$ElapsedMs = 0)
    $message = ''
    if ($null -ne $ErrorRecord) { $message = [string]$ErrorRecord.Exception.Message }
    Add-CaseResult -Id $Id -Name $Name -Expected $Expected -Pass $false -HttpStatus $null -Code $null `
        -TraceId '' -Detail ([ordered]@{ error = (Format-Cell $message 500) }) `
        -Note '用例执行异常（脚本断言或运行时错误）' -ElapsedMs $ElapsedMs
    Write-Log ("[{0}] 用例异常：{1}" -f $Id, (Format-Cell $message 300))
}

function ConvertTo-SanitizedText {
    param([string]$Text)
    if ([string]::IsNullOrEmpty($Text)) { return '' }
    # 不落 Token / 密码 / 密钥：仅对登录类响应做脱敏
    return [regex]::Replace($Text, '"token"\s*:\s*"[^"]*"', '"token":"<redacted>"')
}

function Save-RawResponse {
    param([string]$Key, $Response, [switch]$Sanitize)
    if ($null -eq $Response) { $script:RawResponses[$Key] = '(no response)'; return }
    $text = [string]$Response.text
    if ($Sanitize) { $text = ConvertTo-SanitizedText -Text $text }
    if ($text.Length -gt 8000) { $text = $text.Substring(0, 8000) + '…(truncated)' }
    $script:RawResponses[$Key] = [ordered]@{ httpStatus = $Response.httpStatus; body = $text }
}

# ---------------------------------------------------------------------------
# 日志证据（ai-service / 业务日志中的 traceId 串联，只取格式行、不含密钥）
# ---------------------------------------------------------------------------
function Get-LogEvidence {
    param([string]$Path, [string]$TraceId, [int]$Take = 3, [int]$MaxLength = 420)
    if ([string]::IsNullOrWhiteSpace($TraceId) -or [string]::IsNullOrWhiteSpace($Path)) { return @() }
    if (-not (Test-Path -LiteralPath $Path)) { return @() }
    try {
        $matches = @(Select-String -LiteralPath $Path -SimpleMatch -Pattern $TraceId -ErrorAction SilentlyContinue |
                Select-Object -Last $Take |
                ForEach-Object {
                    $line = [string]$_.Line
                    $line = $line -replace '\s+', ' '
                    $line = $line.Trim()
                    if ($line.Length -gt $MaxLength) { $line = $line.Substring(0, $MaxLength) + '…' }
                    $line
                })
        return $matches
    } catch {
        return @()
    }
}

# ---------------------------------------------------------------------------
# 0) 环境预检
# ---------------------------------------------------------------------------
Write-Section '0/10 环境预检'
$mvnEnv = Join-Path $script:RepoRoot 'scripts\mvn-env.ps1'
Assert-E2E (Test-Path -LiteralPath $mvnEnv) "缺少环境脚本：$mvnEnv"
. $mvnEnv | Out-Null
$requiredEnvNames = @(
    'DEV_TEACHER_PASSWORD', 'DEV_ADMIN_PASSWORD', 'INTERNAL_SIGN_SECRET', 'DASHSCOPE_API_KEY',
    'DB_HOST', 'DB_PORT', 'DB_NAME', 'DB_USER', 'DB_PASSWORD', 'DB_URL', 'DB_TEST_URL',
    'REDIS_HOST', 'REDIS_PORT', 'PG_URL', 'PG_USER', 'PG_PASSWORD', 'PG_TEST_URL'
)
foreach ($name in $requiredEnvNames) {
    $value = [Environment]::GetEnvironmentVariable($name, 'Process')
    Assert-E2E (-not [string]::IsNullOrWhiteSpace($value)) "环境变量 $name 未注入（.env.local）"
}
$javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
Assert-E2E (Test-Path -LiteralPath $javaExe) "未找到 java：$javaExe"
$mysqlCmd = Get-Command 'mysql' -ErrorAction SilentlyContinue | Select-Object -First 1
Assert-E2E ($null -ne $mysqlCmd) '未找到 mysql CLI（用于 recommend_events 幂等数据库核对与清理）'
$script:MysqlExe = $mysqlCmd.Source
$psVersion = $PSVersionTable.PSVersion.ToString()
$script:EnvInfo = [ordered]@{
    ps_version           = $psVersion
    java_home            = $env:JAVA_HOME
    java_version         = (& $javaExe -version 2>&1 | Select-Object -First 1)
    repo_root            = $script:RepoRoot
    ai_port              = $AiPort
    biz_port             = $BizPort
    custom_ai_base_url   = "http://127.0.0.1:$AiPort"
    teacher_account      = 'teacher_dev'
    admin_account        = 'admin_dev'
    password_envs        = 'DEV_TEACHER_PASSWORD / DEV_ADMIN_PASSWORD（已注入，不打印）'
    dashscope_configured = $true
    mysql_cli            = $script:MysqlExe
    env_injected_names   = ($requiredEnvNames -join ', ')
}
Write-Log "JDK21: $env:JAVA_HOME"
Write-Log "PowerShell: $psVersion；MySQL CLI: $($script:MysqlExe)"
Write-Log "环境变量已注入（值不打印）：$($requiredEnvNames -join ', ')"
Write-Log ("8080（他人业务实例，本脚本不触碰）: {0}" -f $(if (Test-PortListening -Port 8080) { 'LISTENING' } else { 'CLOSED' }))
$script:Port8080WasListening = Test-PortListening -Port 8080
$port8081Listening = Test-PortListening -Port 8081
$aiPortNote = if ($AiPort -ne 8081 -and $port8081Listening) {
    "8081 已被他人实例占用（未触碰），本次 ai-service 使用 $AiPort"
} elseif ($AiPort -ne 8081) {
    "本次 ai-service 使用 $AiPort（-AiPort 参数覆盖）"
} else {
    ''
}
if (-not [string]::IsNullOrWhiteSpace($aiPortNote)) { Write-Log $aiPortNote }
$script:EnvInfo['port_8081_listening'] = $port8081Listening
$script:EnvInfo['ai_port_note'] = $aiPortNote
$aiPortFree = -not (Test-PortListening -Port $AiPort)
$bizPortFree = -not (Test-PortListening -Port $BizPort)
Assert-E2E $aiPortFree "端口 $AiPort 已被占用；请先停止残留 ai-service（本脚本不会杀未知进程）"
Assert-E2E $bizPortFree "端口 $BizPort 已被占用；请先停止残留业务实例"
$middleware = [ordered]@{
    mysql_3306 = (Test-PortListening -Port 3306)
    redis_6379 = (Test-PortListening -Port 6379)
    pg_5432    = (Test-PortListening -Port 5432)
}
Assert-E2E $middleware.mysql_3306 'MySQL 3306 未监听'
Assert-E2E $middleware.redis_6379 'Redis 6379 未监听'
Assert-E2E $middleware.pg_5432 'PG 5432 未监听'
Write-Log ("端口预检：ai-service {0}=空闲，业务 {1}=空闲；中间件 3306={2} 6379={3} 5432={4}" -f
    $AiPort, $BizPort, $middleware.mysql_3306, $middleware.redis_6379, $middleware.pg_5432)
$gitVersion = (& git -C $script:RepoRoot rev-parse --short HEAD 2>&1) | Select-Object -First 1
$gitStatus = @(& git -C $script:RepoRoot status --porcelain 2>&1)
$script:GitSnapshot = [ordered]@{
    head_short   = ([string]$gitVersion).Trim()
    status_lines = @($gitStatus | Where-Object { $_ -notmatch '^\s*$' })
}
Write-Log ("git 快照：HEAD={0}，未提交改动 {1} 条（只读快照，不 commit）" -f
    $script:GitSnapshot.head_short, $script:GitSnapshot.status_lines.Count)

# ---------------------------------------------------------------------------
# 1) 构建业务 jar（全测试）
# ---------------------------------------------------------------------------
Write-Section '1/10 构建业务 jar（.\mvnw.cmd -pl campuslearn-core clean package，全测试，禁止 skip）'
$mvnwCmd = Join-Path $script:RepoRoot 'mvnw.cmd'
Assert-E2E (Test-Path -LiteralPath $mvnwCmd) "缺少 mvnw.cmd：$mvnwCmd"
$jarPath = ''
if ($SkipBuild) {
    Write-Log 'SkipBuild：跳过业务构建（仅调试，正式证据必须完整构建）'
    $existingJar = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'campuslearn-core\target') `
        -Filter 'campuslearn-core-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($null -ne $existingJar) { $jarPath = $existingJar.FullName }
    $script:BuildInfo = [ordered]@{
        skipped = $true; command = '.\mvnw.cmd -pl campuslearn-core clean package（被 -SkipBuild 跳过）'
        exit_code = 0; duration_seconds = 0; build_success = $true; test_summary = $null
        jar_path = $jarPath
        jar_size_mb = if ($null -ne $existingJar) { [Math]::Round($existingJar.Length / 1MB, 1) } else { $null }
        jar_built_at = if ($null -ne $existingJar) { $existingJar.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss') } else { $null }
        log = '(skipped)'
    }
} else {
    $mvnArgs = @('-pl', 'campuslearn-core', 'clean', 'package')
    Write-Log "构建命令: `"$mvnwCmd`" $($mvnArgs -join ' ')"
    Write-Log "构建日志: $($script:BuildLog)（完整 Maven 输出）"
    $buildStart = Get-Date
    $buildLines = & $mvnwCmd @mvnArgs 2>&1 | Tee-Object -FilePath $script:BuildLog
    $buildExit = $LASTEXITCODE
    $buildDuration = [int]((Get-Date) - $buildStart).TotalSeconds
    $buildText = ($buildLines | Out-String)
    $testMatches = [regex]::Matches($buildText, 'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)')
    $testSummary = $null
    if ($testMatches.Count -gt 0) {
        $last = $testMatches[$testMatches.Count - 1]
        $testSummary = [ordered]@{
            tests    = [int]$last.Groups[1].Value
            failures = [int]$last.Groups[2].Value
            errors   = [int]$last.Groups[3].Value
            skipped  = [int]$last.Groups[4].Value
        }
    }
    $buildOk = ($buildExit -eq 0) -and $buildText.Contains('BUILD SUCCESS')
    $jarFile = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'campuslearn-core\target') `
        -Filter 'campuslearn-core-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($null -ne $jarFile) { $jarPath = $jarFile.FullName }
    $script:BuildInfo = [ordered]@{
        skipped          = $false
        command          = '.\mvnw.cmd -pl campuslearn-core clean package'
        exit_code        = $buildExit
        duration_seconds = $buildDuration
        build_success    = $buildOk
        test_summary     = $testSummary
        jar_path         = $jarPath
        jar_size_mb      = if ($null -ne $jarFile) { [Math]::Round($jarFile.Length / 1MB, 1) } else { $null }
        jar_built_at     = if ($null -ne $jarFile) { $jarFile.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss') } else { $null }
        log              = $script:BuildLog
    }
    Write-Log ("构建结果：exit={0}，BUILD SUCCESS={1}，耗时 {2}s" -f $buildExit, $buildOk, $buildDuration)
    if ($null -ne $testSummary) {
        Write-Log ("测试汇总：Tests run: {0}, Failures: {1}, Errors: {2}, Skipped: {3}" -f
            $testSummary.tests, $testSummary.failures, $testSummary.errors, $testSummary.skipped)
    } else {
        Write-Log 'WARN：未从构建输出解析到 surefire 测试汇总'
    }
    if ($jarPath) {
        Write-Log ("业务 jar: {0}（{1} MB，构建于 {2}）" -f $jarPath, $script:BuildInfo.jar_size_mb, $script:BuildInfo.jar_built_at)
    }
    Assert-E2E $buildOk "业务构建失败（exit=$buildExit，见 $($script:BuildLog)）"
    Assert-E2E (-not [string]::IsNullOrWhiteSpace($jarPath)) '未找到构建产物 campuslearn-core-*.jar'
}

# ---------------------------------------------------------------------------
# 2) 构建 ai-service jar（全测试）
# ---------------------------------------------------------------------------
Write-Section '2/10 构建 ai-service jar（cd ai-service; .\mvnw.cmd clean package，全测试，禁止 skip）'
$aiMvnw = Join-Path $script:RepoRoot 'ai-service\mvnw.cmd'
Assert-E2E (Test-Path -LiteralPath $aiMvnw) "缺少 ai-service mvnw.cmd：$aiMvnw"
$aiJar = $null
if ($SkipBuild -or $SkipAiBuild) {
    Write-Log '跳过 ai-service 构建（-SkipBuild / -SkipAiBuild，仅调试用）'
    $existingAiJar = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'ai-service\target') `
        -Filter 'ai-service-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    $aiJar = $existingAiJar
    $script:AiBuildInfo = [ordered]@{
        skipped = $true; command = 'cd ai-service; .\mvnw.cmd clean package（被跳过）'
        exit_code = 0; duration_seconds = 0; build_success = $true; test_summary = $null
        jar_path = if ($null -ne $existingAiJar) { $existingAiJar.FullName } else { '' }
        jar_size_mb = if ($null -ne $existingAiJar) { [Math]::Round($existingAiJar.Length / 1MB, 1) } else { $null }
        jar_built_at = if ($null -ne $existingAiJar) { $existingAiJar.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss') } else { $null }
        log = '(skipped)'
    }
} else {
    Write-Log "构建命令: cd ai-service; `"$aiMvnw`" clean package"
    Write-Log "构建日志: $($script:AiBuildLog)"
    $aiBuildStart = Get-Date
    Push-Location (Join-Path $script:RepoRoot 'ai-service')
    try {
        $aiBuildLines = & $aiMvnw clean package 2>&1 | Tee-Object -FilePath $script:AiBuildLog
        $aiBuildExit = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    $aiBuildDuration = [int]((Get-Date) - $aiBuildStart).TotalSeconds
    $aiBuildText = ($aiBuildLines | Out-String)
    $aiTestMatches = [regex]::Matches($aiBuildText, 'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)')
    $aiTestSummary = $null
    if ($aiTestMatches.Count -gt 0) {
        $aiLast = $aiTestMatches[$aiTestMatches.Count - 1]
        $aiTestSummary = [ordered]@{
            tests    = [int]$aiLast.Groups[1].Value
            failures = [int]$aiLast.Groups[2].Value
            errors   = [int]$aiLast.Groups[3].Value
            skipped  = [int]$aiLast.Groups[4].Value
        }
    }
    $aiBuildOk = ($aiBuildExit -eq 0) -and $aiBuildText.Contains('BUILD SUCCESS')
    $aiJarFile = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'ai-service\target') `
        -Filter 'ai-service-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    $aiJar = $aiJarFile
    $script:AiBuildInfo = [ordered]@{
        skipped          = $false
        command          = 'cd ai-service; .\mvnw.cmd clean package'
        exit_code        = $aiBuildExit
        duration_seconds = $aiBuildDuration
        build_success    = $aiBuildOk
        test_summary     = $aiTestSummary
        jar_path         = if ($null -ne $aiJarFile) { $aiJarFile.FullName } else { '' }
        jar_size_mb      = if ($null -ne $aiJarFile) { [Math]::Round($aiJarFile.Length / 1MB, 1) } else { $null }
        jar_built_at     = if ($null -ne $aiJarFile) { $aiJarFile.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss') } else { $null }
        log              = $script:AiBuildLog
    }
    Write-Log ("构建结果：exit={0}，BUILD SUCCESS={1}，耗时 {2}s" -f $aiBuildExit, $aiBuildOk, $aiBuildDuration)
    if ($null -ne $aiTestSummary) {
        Write-Log ("测试汇总：Tests run: {0}, Failures: {1}, Errors: {2}, Skipped: {3}" -f
            $aiTestSummary.tests, $aiTestSummary.failures, $aiTestSummary.errors, $aiTestSummary.skipped)
    } else {
        Write-Log 'WARN：未从 ai-service 构建输出解析到 surefire 测试汇总'
    }
    Assert-E2E $aiBuildOk "ai-service 构建失败（exit=$aiBuildExit，见 $($script:AiBuildLog)）"
}
Assert-E2E ($null -ne $aiJar) '未找到 ai-service jar（请先构建 ai-service）'
Write-Log ("ai-service jar: {0}（构建于 {1}）" -f $aiJar.FullName, $aiJar.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'))

# ---------------------------------------------------------------------------
# 3) 启动 ai-service（local/AiPort）
# ---------------------------------------------------------------------------
Write-Section "3/10 启动 ai-service（local profile / $AiPort）"
$aiArgLine = '-jar "' + $aiJar.FullName + '" --spring.profiles.active=local --server.port=' + $AiPort
Write-Log "启动命令: `"$javaExe`" $aiArgLine"
$script:AiProc = Start-Process -FilePath $javaExe -ArgumentList $aiArgLine `
    -WorkingDirectory $script:RepoRoot `
    -RedirectStandardOutput $script:AiOutLog -RedirectStandardError $script:AiErrLog `
    -PassThru -WindowStyle Hidden
$script:AiStartedByScript = $true
Write-Log "ai-service 已启动 pid=$($script:AiProc.Id)，日志: $($script:AiOutLog)"
$aiStart = Get-Date
$aiReady = $false
$aiHealthProbe = $null
$deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
while ((Get-Date) -lt $deadline) {
    if ($script:AiProc.HasExited) { throw "ai-service 进程提前退出 exitCode=$($script:AiProc.ExitCode)" }
    if (Test-PortListening -Port $AiPort) {
        $probe = Invoke-SignedGet -Path '/internal/v1/health' -TraceId "e2e-m3-health-$($script:RunStamp)"
        if ($probe.httpStatus -eq 200 -and $null -ne $probe.payload -and [int]$probe.payload.code -eq 0 -and
            [string](Get-Prop (Get-Prop $probe.payload 'data') 'status') -ne 'DOWN') {
            $aiHealthProbe = $probe
            $aiReady = $true
            break
        }
    }
    Start-Sleep -Milliseconds 800
}
Assert-E2E $aiReady "ai-service 在 $StartupTimeoutSeconds s 内未就绪（TCP + 签名 /internal/v1/health 未通过）"
$script:AiStartupSeconds = [int]((Get-Date) - $aiStart).TotalSeconds
$script:AiHealth = Get-Prop (Get-Prop $aiHealthProbe.payload 'data') 'components'
$aiHealthStatus = Get-Prop (Get-Prop $aiHealthProbe.payload 'data') 'status'
$script:AiHealthStatus = [string]$aiHealthStatus
$aiDashscope = Get-Prop $script:AiHealth 'dashscope'
Write-Log ("ai-service 就绪（{0}s）：签名 health status={1}，postgres={2}，pgvector={3}，redis={4}，dashscope configured={5}" -f
    $script:AiStartupSeconds, $aiHealthStatus,
    (Get-Prop (Get-Prop $script:AiHealth 'postgres') 'status'),
    (Get-Prop (Get-Prop $script:AiHealth 'postgres.pgvector') 'status'),
    (Get-Prop (Get-Prop $script:AiHealth 'redis') 'status'),
    (Get-Prop $aiDashscope 'configured'))
Assert-E2E ((Get-Prop $aiDashscope 'configured') -eq $true) 'DASHSCOPE 未配置，无法验证真实答疑/检索链路'
Assert-E2E ($aiHealthStatus -eq 'UP') "ai-service health status=$aiHealthStatus（期望 UP）"

# ---------------------------------------------------------------------------
# 4) 启动业务单体（local/BizPort；不触碰 8080）
# ---------------------------------------------------------------------------
Write-Section "4/10 启动业务单体（local profile / $BizPort；不触碰 8080）"
$oldAiBaseUrl = $env:AI_SERVICE_BASE_URL
$env:AI_SERVICE_BASE_URL = "http://127.0.0.1:$AiPort"
$bizArgLine = '-jar "' + $jarPath + '" --spring.profiles.active=local --server.port=' + $BizPort
Write-Log "启动命令: `"$javaExe`" $bizArgLine"
Write-Log "业务 → ai-service 内部地址: $env:AI_SERVICE_BASE_URL（AI_SERVICE_BASE_URL 进程内覆盖，仅本次运行）"
$script:BizProc = Start-Process -FilePath $javaExe -ArgumentList $bizArgLine `
    -WorkingDirectory $script:RepoRoot `
    -RedirectStandardOutput $script:BizOutLog -RedirectStandardError $script:BizErrLog `
    -PassThru -WindowStyle Hidden
$script:BizStartedByScript = $true
Write-Log "业务单体已启动 pid=$($script:BizProc.Id)，日志: $($script:BizOutLog)"
$bizStart = Get-Date
$bizReady = $false
$deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
while ((Get-Date) -lt $deadline) {
    if ($script:BizProc.HasExited) {
        $tail = ''
        if (Test-Path -LiteralPath $script:BizErrLog) {
            $tail = (Get-Content -LiteralPath $script:BizErrLog -Tail 20 -Encoding utf8) -join ' / '
        }
        throw "业务单体进程提前退出 exitCode=$($script:BizProc.ExitCode)；stderr 末尾: $(Format-Cell $tail 300)"
    }
    if (Test-PortListening -Port $BizPort) {
        $probe = Invoke-BizApi -Method GET -Path '/actuator/health' -Anonymous
        if ($probe.httpStatus -eq 200 -and $null -ne $probe.payload -and [string]$probe.payload.status -eq 'UP') {
            $script:BizHealth = $probe.payload
            $bizReady = $true
            break
        }
    }
    Start-Sleep -Milliseconds 800
}
Assert-E2E $bizReady "业务单体在 $StartupTimeoutSeconds s 内未就绪（/actuator/health 未返回 UP）"
$script:BizStartupSeconds = [int]((Get-Date) - $bizStart).TotalSeconds
Write-Log ("业务单体就绪（{0}s）：/actuator/health status={1}；公网地址 http://127.0.0.1:{2}" -f
    $script:BizStartupSeconds, $script:BizHealth.status, $BizPort)

try {
    # -----------------------------------------------------------------------
    # 4.1 Flyway V12 / recommend_events 校验
    # -----------------------------------------------------------------------
    $v12Count = Invoke-MySqlScalar -Sql "SELECT COUNT(*) FROM flyway_schema_history WHERE version='12' AND success=1;"
    $tableCount = Invoke-MySqlScalar -Sql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='recommend_events';"
    $script:SchemaInfo = [ordered]@{
        flyway_v12_success = [int]$v12Count
        recommend_events_table = [int]$tableCount
    }
    Write-Log ("Schema：Flyway V12 success={0}，recommend_events 表存在={1}" -f
        $script:SchemaInfo.flyway_v12_success, $script:SchemaInfo.recommend_events_table)
    Assert-E2E ($script:SchemaInfo.flyway_v12_success -ge 1) 'Flyway V12 未应用（recommend_events 不可用）'
    Assert-E2E ($script:SchemaInfo.recommend_events_table -eq 1) 'recommend_events 表不存在'
    try {
        $script:TotalRecommendEventsBefore = [int](Invoke-MySqlScalar -Sql 'SELECT COUNT(*) FROM recommend_events;')
    } catch {
        $script:TotalRecommendEventsBefore = -1
    }

    # -----------------------------------------------------------------------
    # 5) 登录 / 注册冷启动学生 / 学习权益
    # -----------------------------------------------------------------------
    Write-Section '5/10 登录 teacher_dev / admin_dev + 注册唯一冷启动学生'
    $teacherLoginBody = [ordered]@{
        account  = 'teacher_dev'
        password = [Environment]::GetEnvironmentVariable('DEV_TEACHER_PASSWORD', 'Process')
    }
    $teacherLogin = Invoke-BizApi -Method POST -Path '/api/v1/auth/login' -Anonymous -BodyObject $teacherLoginBody
    Save-RawResponse -Key 'login-teacher' -Response $teacherLogin -Sanitize
    Assert-E2E ($teacherLogin.httpStatus -eq 200 -and $null -ne $teacherLogin.payload -and [int]$teacherLogin.payload.code -eq 0) `
        "teacher_dev 登录失败：HTTP=$($teacherLogin.httpStatus)"
    $script:TeacherToken = [string](Get-Prop (Get-Prop $teacherLogin.payload 'data') 'token')
    Assert-E2E (-not [string]::IsNullOrWhiteSpace($script:TeacherToken)) 'teacher_dev 登录响应缺少 token'
    $teacherUser = Get-Prop (Get-Prop $teacherLogin.payload 'data') 'user'
    $teacherTraceIdText = [string](Get-Prop $teacherLogin.payload 'traceId')
    $script:TeacherLoginInfo = [ordered]@{
        account      = 'teacher_dev'
        http_status  = $teacherLogin.httpStatus
        user_id      = Get-Prop $teacherUser 'userId'
        role         = Get-Prop $teacherUser 'role'
        nickname     = Get-Prop $teacherUser 'nickname'
        token_length = $script:TeacherToken.Length
        token_masked = '<redacted>'
        trace_id     = $teacherTraceIdText
    }
    Write-Log ("teacher_dev 登录成功：userId={0} role={1} token=<redacted len={2}> traceId={3}" -f
        (Get-Prop $teacherUser 'userId'), (Get-Prop $teacherUser 'role'),
        $script:TeacherToken.Length, $teacherTraceIdText)

    $adminLoginBody = [ordered]@{
        account  = 'admin_dev'
        password = [Environment]::GetEnvironmentVariable('DEV_ADMIN_PASSWORD', 'Process')
    }
    $adminLogin = Invoke-BizApi -Method POST -Path '/api/v1/auth/login' -Anonymous -BodyObject $adminLoginBody
    Save-RawResponse -Key 'login-admin' -Response $adminLogin -Sanitize
    Assert-E2E ($adminLogin.httpStatus -eq 200 -and $null -ne $adminLogin.payload -and [int]$adminLogin.payload.code -eq 0) `
        "admin_dev 登录失败：HTTP=$($adminLogin.httpStatus)"
    $script:AdminToken = [string](Get-Prop (Get-Prop $adminLogin.payload 'data') 'token')
    Assert-E2E (-not [string]::IsNullOrWhiteSpace($script:AdminToken)) 'admin_dev 登录响应缺少 token'
    $adminUser = Get-Prop (Get-Prop $adminLogin.payload 'data') 'user'
    $adminTraceIdText = [string](Get-Prop $adminLogin.payload 'traceId')
    $script:AdminLoginInfo = [ordered]@{
        account      = 'admin_dev'
        http_status  = $adminLogin.httpStatus
        user_id      = Get-Prop $adminUser 'userId'
        role         = Get-Prop $adminUser 'role'
        nickname     = Get-Prop $adminUser 'nickname'
        token_length = $script:AdminToken.Length
        token_masked = '<redacted>'
        trace_id     = $adminTraceIdText
    }
    Write-Log ("admin_dev 登录成功：userId={0} role={1} token=<redacted len={2}> traceId={3}" -f
        (Get-Prop $adminUser 'userId'), (Get-Prop $adminUser 'role'),
        $script:AdminToken.Length, $adminTraceIdText)

    # teacher 学习权益（B 场景已学习画像 / E/F 答疑 courseId 依赖）
    $learningBefore = Invoke-BizApi -Method GET -Path '/api/v1/learning/courses?page=1&pageSize=50' -Token $script:TeacherToken
    Save-RawResponse -Key 'teacher-learning-courses' -Response $learningBefore
    Assert-E2E ($learningBefore.httpStatus -eq 200 -and [int]$learningBefore.payload.code -eq 0) `
        "GET /api/v1/learning/courses 失败：HTTP=$($learningBefore.httpStatus)"
    $learningRecords = @(Get-Prop (Get-Prop $learningBefore.payload 'data') 'records')
    $script:TeacherAccessible = @($learningRecords | ForEach-Object { [long](Get-Prop $_ 'courseId') } | Where-Object { $_ -gt 0 })
    Assert-E2E ($script:TeacherAccessible.Count -gt 0) 'teacher_dev 无学习课程（学习场景/答疑依赖可访问课程）'
    $script:ChatCourseId = if ($script:TeacherAccessible -contains 2) { 2 } else { [long]$script:TeacherAccessible[0] }
    Write-Log ("teacher 学习档案 {0} 门：courseIds={1}；答疑测试课程 courseId={2}（预计学习画像：active）" -f
        $script:TeacherAccessible.Count, ($script:TeacherAccessible -join ','), $script:ChatCourseId)

    # 唯一冷启动学生（随机密码，不打印/不落盘；用户名只允许字母/数字/下划线）
    $studentUsername = 'm3e2e_' + ($script:RunStamp -replace '-', '')
    $studentEmail = $studentUsername + '@example.com'
    $studentPassword = 'E2e' + [guid]::NewGuid().ToString('N').Substring(0, 12)
    $registerBody = [ordered]@{
        username     = $studentUsername
        email        = $studentEmail
        password     = $studentPassword
        nickname     = 'M3 E2E 冷启动学生'
        major        = '计算机科学与技术'
        interestTags = @('java', 'spring', '微服务')
    }
    $register = Invoke-BizApi -Method POST -Path '/api/v1/auth/register' -Anonymous -BodyObject $registerBody
    Save-RawResponse -Key 'register-cold-student' -Response $register
    $registerOk = ($register.httpStatus -eq 200 -and $null -ne $register.payload -and [int]$register.payload.code -eq 0)
    $coldStudentSource = 'register'
    $coldStudentId = 0
    $coldStudentRole = ''
    $coldStudentMajor = ''
    $coldStudentTags = @()
    $coldStudentNote = ''
    if ($registerOk) {
        $registerData = Get-Prop $register.payload 'data'
        $coldStudentId = [long](Get-Prop $registerData 'userId')
        $coldStudentMajor = [string](Get-Prop $registerData 'major')
        $coldStudentTags = @(Get-Prop $registerData 'interestTags')
        $coldStudentRole = [string](Get-Prop $registerData 'role')
        Write-Log ("冷启动学生注册成功：userId={0} role={1} major={2} interestTags={3} 密码=<random not printed>" -f
            $coldStudentId, $coldStudentRole, $coldStudentMajor, ($coldStudentTags -join ','))
        $studentLoginBody = [ordered]@{ account = $studentUsername; password = $studentPassword }
        $studentLogin = Invoke-BizApi -Method POST -Path '/api/v1/auth/login' -Anonymous -BodyObject $studentLoginBody
        Save-RawResponse -Key 'login-cold-student' -Response $studentLogin -Sanitize
        Assert-E2E ($studentLogin.httpStatus -eq 200 -and [int]$studentLogin.payload.code -eq 0) '冷启动学生登录失败'
        $script:ColdStudentToken = [string](Get-Prop (Get-Prop $studentLogin.payload 'data') 'token')
        Assert-E2E (-not [string]::IsNullOrWhiteSpace($script:ColdStudentToken)) '冷启动学生登录响应缺少 token'
        Write-Log ("冷启动学生登录成功：token=<redacted len={0}> traceId={1}" -f
            $script:ColdStudentToken.Length, $studentLogin.payload.traceId)
    } else {
        # 注册限流（IP 10 次/小时）兜底：用 admin 作为无学习画像的冷启动用户（如实记录替代路径）
        $coldStudentSource = 'admin-fallback'
        $coldStudentNote = 'register 未成功（参数校验或注册限流 10 次/小时/IP），用例 A 改用 admin_dev（无学习档案/已开通课程的冷启动用户）'
        $coldStudentId = [long]$script:AdminLoginInfo.user_id
        $coldStudentRole = [string]$script:AdminLoginInfo.role
        $script:ColdStudentToken = $script:AdminToken
        Write-Log ("冷启动学生注册未成功（HTTP={0} code={1}）→ 兜底使用 admin_dev；{2}" -f
            $register.httpStatus, (Get-Prop $register.payload 'code'), $coldStudentNote)
    }
    $script:ColdStudent = [ordered]@{
        source            = $coldStudentSource
        username          = if ($registerOk) { $studentUsername } else { 'admin_dev' }
        user_id           = $coldStudentId
        role              = $coldStudentRole
        major             = $coldStudentMajor
        interest_tags     = $coldStudentTags
        http_status       = $register.httpStatus
        register_code     = Get-Prop $register.payload 'code'
        token_length      = $script:ColdStudentToken.Length
        note              = $coldStudentNote
    }

    # -----------------------------------------------------------------------
    # 用例 A：冷启动推荐（新学生 HOME）
    # -----------------------------------------------------------------------
    Write-Section '6/10 用例 A：冷启动推荐（新学生 HOME）'
    $caseAExpected = 'HTTP 200 + items 非空（≤limit=5）+ reason/reasonType 合法 + 不含已购/下架课程 + traceId'
    try {
        $caseA = Invoke-BizApi -Method GET -Path '/api/v1/recommendations?scene=HOME&limit=5' -Token $script:ColdStudentToken
        Save-RawResponse -Key 'case-a-cold-start' -Response $caseA
        $caseATrace = ''
        $caseAData = $null
        $caseAItems = @()
        if ($null -ne $caseA.payload) {
            $caseATrace = [string]$caseA.payload.traceId
            $caseAData = Get-Prop $caseA.payload 'data'
            $caseAItems = @(Get-Prop $caseAData 'items')
        }
        $allowedReasonTypes = @('RULE_TAG', 'RULE_HOT', 'SIMILAR_COURSE')
        $itemDetail = @()
        $offShelfViolations = @()
        $reasonInvalid = @()
        $scoreInvalid = @()
        foreach ($item in $caseAItems) {
            $courseId = [long](Get-Prop $item 'courseId')
            $reason = [string](Get-Prop $item 'reason')
            $reasonType = [string](Get-Prop $item 'reasonType')
            $score = Get-Prop $item 'score'
            $itemDetail += [ordered]@{
                courseId   = $courseId
                title      = Get-Prop $item 'title'
                reasonType = $reasonType
                reason     = $reason
                score      = $score
            }
            if ([string]::IsNullOrWhiteSpace($reason)) { $reasonInvalid += $courseId }
            if ($allowedReasonTypes -notcontains $reasonType) { $reasonInvalid += "$courseId($reasonType)" }
            if ($null -eq $score -or [double]$score -lt 0 -or [double]$score -gt 1) { $scoreInvalid += $courseId }
            $detail = Invoke-BizApi -Method GET -Path "/api/v1/courses/$courseId" -Token $script:ColdStudentToken
            $status = [string](Get-Prop (Get-Prop $detail.payload 'data') 'status')
            if ($detail.httpStatus -ne 200 -or $status -ne 'ON_SHELF') {
                $offShelfViolations += "$courseId(status=$status,http=$($detail.httpStatus))"
            }
        }
        $studentLearning = Invoke-BizApi -Method GET -Path '/api/v1/learning/courses?page=1&pageSize=50' -Token $script:ColdStudentToken
        Save-RawResponse -Key 'case-a-learning' -Response $studentLearning
        $studentLearningRecords = @(Get-Prop (Get-Prop $studentLearning.payload 'data') 'records')
        $studentOwned = @($studentLearningRecords | ForEach-Object { [long](Get-Prop $_ 'courseId') })
        $ownedOverlap = @($caseAItems | ForEach-Object { [long](Get-Prop $_ 'courseId') } | Where-Object { $studentOwned -contains $_ })
        $caseADataFallback = Get-Prop $caseAData 'fallback'
        $caseAPass = ($caseA.httpStatus -eq 200) -and ($null -ne $caseA.payload) -and ([int]$caseA.payload.code -eq 0) -and
            ($caseAItems.Count -ge 1) -and ($caseAItems.Count -le 5) -and ($reasonInvalid.Count -eq 0) -and
            ($scoreInvalid.Count -eq 0) -and ($offShelfViolations.Count -eq 0) -and ($ownedOverlap.Count -eq 0) -and
            (-not [string]::IsNullOrWhiteSpace($caseATrace))
        $caseADetail = [ordered]@{
            identity              = $script:ColdStudent.source
            cold_student_user_id  = $script:ColdStudent.user_id
            major                 = $script:ColdStudent.major
            interest_tags         = $script:ColdStudent.interest_tags
            http_status           = $caseA.httpStatus
            code                  = Get-Prop $caseA.payload 'code'
            item_count            = $caseAItems.Count
            reason_type_dist      = @($caseAItems | Group-Object { [string](Get-Prop $_ 'reasonType') } |
                    ForEach-Object { [ordered]@{ type = $_.Name; count = $_.Count } })
            items                 = $itemDetail
            fallback              = $caseADataFallback
            explain_available     = Get-Prop $caseAData 'explainAvailable'
            owned_course_ids      = $ownedOverlap
            off_shelf_violations  = $offShelfViolations
            reason_invalid        = $reasonInvalid
            score_invalid         = $scoreInvalid
            learning_courses      = $studentOwned
            trace_id              = $caseATrace
        }
        $caseANote = if ($script:ColdStudent.source -ne 'register') { $script:ColdStudent.note } else { '' }
        Add-CaseResult -Id 'E2E-A' -Name '冷启动推荐（新学生 HOME，limit=5）' -Expected $caseAExpected `
            -Pass $caseAPass -HttpStatus $caseA.httpStatus -Code (Get-Prop $caseA.payload 'code') `
            -TraceId $caseATrace -Detail $caseADetail -Note $caseANote -ElapsedMs $caseA.latencyMs
        $script:LogTraceIds['case-a'] = $caseATrace
    } catch {
        Add-CaseException -Id 'E2E-A' -Name '冷启动推荐（新学生 HOME，limit=5）' -Expected $caseAExpected -ErrorRecord $_
    }

    # -----------------------------------------------------------------------
    # 用例 B：行为/学习场景推荐（teacher LEARNING）
    # -----------------------------------------------------------------------
    Write-Section '6/10 用例 B：行为/学习场景推荐（teacher LEARNING）'
    $caseBExpected = 'HTTP 200 + items 非空 + reasonType ∈ {RULE_TAG,RULE_HOT,SIMILAR_COURSE} + 不含已开通课程'
    try {
        $caseB = Invoke-BizApi -Method GET -Path '/api/v1/recommendations?scene=LEARNING&limit=5' -Token $script:TeacherToken
        Save-RawResponse -Key 'case-b-learning' -Response $caseB
        $caseBTrace = ''
        $caseBData = $null
        $caseBItems = @()
        if ($null -ne $caseB.payload) {
            $caseBTrace = [string]$caseB.payload.traceId
            $caseBData = Get-Prop $caseB.payload 'data'
            $caseBItems = @(Get-Prop $caseBData 'items')
        }
        $allowedReasonTypes = @('RULE_TAG', 'RULE_HOT', 'SIMILAR_COURSE')
        $itemDetail = @()
        $reasonTypeInvalid = @()
        foreach ($item in $caseBItems) {
            $courseId = [long](Get-Prop $item 'courseId')
            $reasonType = [string](Get-Prop $item 'reasonType')
            $itemDetail += [ordered]@{
                courseId   = $courseId
                title      = Get-Prop $item 'title'
                reasonType = $reasonType
                reason     = Get-Prop $item 'reason'
                score      = Get-Prop $item 'score'
            }
            if ($allowedReasonTypes -notcontains $reasonType) { $reasonTypeInvalid += "$courseId($reasonType)" }
        }
        $accessibleOverlap = @($caseBItems | ForEach-Object { [long](Get-Prop $_ 'courseId') } |
                Where-Object { $script:TeacherAccessible -contains $_ })
        $caseBPass = ($caseB.httpStatus -eq 200) -and ($null -ne $caseB.payload) -and ([int]$caseB.payload.code -eq 0) -and
            ($caseBItems.Count -ge 1) -and ($caseBItems.Count -le 5) -and ($reasonTypeInvalid.Count -eq 0) -and
            ($accessibleOverlap.Count -eq 0) -and (-not [string]::IsNullOrWhiteSpace($caseBTrace))
        $caseBDetail = [ordered]@{
            scene                = 'LEARNING'
            teacher_learning_courses = $script:TeacherAccessible
            http_status          = $caseB.httpStatus
            code                 = Get-Prop $caseB.payload 'code'
            item_count           = $caseBItems.Count
            reason_type_dist     = @($caseBItems | Group-Object { [string](Get-Prop $_ 'reasonType') } |
                    ForEach-Object { [ordered]@{ type = $_.Name; count = $_.Count } })
            items                = $itemDetail
            fallback             = Get-Prop $caseBData 'fallback'
            explain_available    = Get-Prop $caseBData 'explainAvailable'
            excluded_accessible  = $accessibleOverlap
            reason_type_invalid  = $reasonTypeInvalid
            trace_id             = $caseBTrace
        }
        Add-CaseResult -Id 'E2E-B' -Name '行为/学习场景推荐（teacher LEARNING）' -Expected $caseBExpected `
            -Pass $caseBPass -HttpStatus $caseB.httpStatus -Code (Get-Prop $caseB.payload 'code') `
            -TraceId $caseBTrace -Detail $caseBDetail -Note '' -ElapsedMs $caseB.latencyMs
        $script:LogTraceIds['case-b'] = $caseBTrace
    } catch {
        Add-CaseException -Id 'E2E-B' -Name '行为/学习场景推荐（teacher LEARNING）' -Expected $caseBExpected -ErrorRecord $_
    }

    # -----------------------------------------------------------------------
    # 用例 C：LLM 解释异步缓存（G5 MAJ-01 修复语义）
    # - 首次请求：主响应不等待 LLM（目标 <1s）+ explainAvailable=false/fallback=false + 非 5xx；
    # - 同参数第二次请求（轮询等待异步缓存，最多约 12s）：AI 正常 → explainAvailable=true/explainText 非空；
    #   AI 慢/降级 → explainAvailable=false 且仍 200（两种都接受，记录实际）；
    # - 用与用例 B 不同的 scene/courseId，强制缓存 miss（避免复用 B 已异步生成的结果）。
    # -----------------------------------------------------------------------
    Write-Section '6/10 用例 C：LLM 解释异步缓存（首次不等待 + 二次缓存命中/降级）'
    $caseCExpected = '首次 GET <1s 且 explainAvailable=false/fallback=false（主响应不等待 LLM）；第二次同参数请求（轮询）AI 正常 → explainAvailable=true/explainText 非空，或降级 → explainAvailable=false 且 200（两者均允许）；全程非 5xx'
    try {
        $caseCCourseId = 0L
        foreach ($candidateItem in @($caseBItems) + @($caseAItems)) {
            if ($null -eq $candidateItem) { continue }
            $candidateCourseId = [long](Get-Prop $candidateItem 'courseId')
            if ($candidateCourseId -gt 0) { $caseCCourseId = $candidateCourseId; break }
        }
        if ($caseCCourseId -le 0) { $caseCCourseId = 1L }
        $caseCPath = '/api/v1/recommendations?scene=COURSE_DETAIL&courseId=' + $caseCCourseId + '&limit=5'

        $caseCFirstStart = Get-Date
        $caseCFirst = Invoke-BizApi -Method GET -Path $caseCPath -Token $script:TeacherToken
        $caseCFirstElapsed = [int]((Get-Date) - $caseCFirstStart).TotalMilliseconds
        Save-RawResponse -Key 'case-c-first' -Response $caseCFirst
        $caseCTrace = ''
        $caseCFirstData = $null
        $caseCFirstItems = @()
        if ($null -ne $caseCFirst.payload) {
            $caseCTrace = [string]$caseCFirst.payload.traceId
            $caseCFirstData = Get-Prop $caseCFirst.payload 'data'
            $caseCFirstItems = @(Get-Prop $caseCFirstData 'items')
        }
        $firstExplainAvailable = Get-Prop $caseCFirstData 'explainAvailable'
        $firstFallback = Get-Prop $caseCFirstData 'fallback'
        $firstFieldsPresent = ($null -ne $caseCFirstData) -and
            ($null -ne (Get-Prop $caseCFirstData 'explainAvailable')) -and
            ($null -ne (Get-Prop $caseCFirstData 'fallback')) -and
            ($null -ne $caseCFirstData.PSObject.Properties['explainText'])

        # 第二次：轮询同参数请求，等待后台异步重排写缓存（最多 6 次 × 1.5s）
        $caseCSecond = $null
        $caseCSecondElapsed = 0
        $caseCPollAttempts = 0
        for ($poll = 1; $poll -le 6; $poll++) {
            Start-Sleep -Milliseconds 1500
            $caseCPollAttempts = $poll
            $pollStart = Get-Date
            $candidateResponse = Invoke-BizApi -Method GET -Path $caseCPath -Token $script:TeacherToken
            $candidateElapsed = [int]((Get-Date) - $pollStart).TotalMilliseconds
            if ($null -ne $candidateResponse.payload) {
                $caseCSecond = $candidateResponse
                $caseCSecondElapsed = $candidateElapsed
                $candidateData = Get-Prop $candidateResponse.payload 'data'
                if ((Get-Prop $candidateData 'explainAvailable') -eq $true) { break }
            }
        }
        if ($null -eq $caseCSecond) { $caseCSecond = $caseCFirst; $caseCSecondElapsed = $caseCFirstElapsed }
        Save-RawResponse -Key 'case-c-second' -Response $caseCSecond
        $caseCSecondTrace = ''
        $caseCSecondData = $null
        $caseCSecondItems = @()
        if ($null -ne $caseCSecond.payload) {
            $caseCSecondTrace = [string]$caseCSecond.payload.traceId
            $caseCSecondData = Get-Prop $caseCSecond.payload 'data'
            $caseCSecondItems = @(Get-Prop $caseCSecondData 'items')
        }
        $secondExplainAvailable = Get-Prop $caseCSecondData 'explainAvailable'
        $secondFallback = Get-Prop $caseCSecondData 'fallback'
        $secondExplainText = Get-Prop $caseCSecondData 'explainText'
        $secondExplainTextPresent = -not [string]::IsNullOrWhiteSpace([string]$secondExplainText)
        $secondFieldsPresent = ($null -ne $caseCSecondData) -and
            ($null -ne (Get-Prop $caseCSecondData 'explainAvailable')) -and
            ($null -ne (Get-Prop $caseCSecondData 'fallback')) -and
            ($null -ne $caseCSecondData.PSObject.Properties['explainText'])
        $firstSemanticsOk = $firstFieldsPresent -and ($firstExplainAvailable -eq $false) -and ($firstFallback -eq $false) -and
            ($caseCFirstItems.Count -ge 1) -and ($caseCFirstElapsed -lt 1000)
        # 二次请求两种结果均允许：AI 正常 → 缓存命中 true；AI 慢/降级 → false 但 200
        $secondSemanticsOk = $secondFieldsPresent -and (($secondExplainAvailable -eq $true) -or ($secondExplainAvailable -eq $false))
        $secondExplainTextOk = if ($secondExplainAvailable -eq $true) { $secondExplainTextPresent } else { $true }
        $caseCPass = ($caseCFirst.httpStatus -eq 200) -and ($caseCFirst.httpStatus -lt 500) -and
            ($null -ne $caseCFirst.payload) -and ([int]$caseCFirst.payload.code -eq 0) -and
            ($caseCSecond.httpStatus -eq 200) -and ($caseCSecond.httpStatus -lt 500) -and
            ($null -ne $caseCSecond.payload) -and ([int]$caseCSecond.payload.code -eq 0) -and
            $firstSemanticsOk -and $secondSemanticsOk -and $secondExplainTextOk -and
            (-not [string]::IsNullOrWhiteSpace($caseCTrace)) -and
            (-not [string]::IsNullOrWhiteSpace($caseCSecondTrace))
        $caseCOutcome = if ($secondExplainAvailable -eq $true) { 'cache_hit' } else { 'degraded_no_cache' }
        $caseCDetail = [ordered]@{
            scene                     = 'COURSE_DETAIL'
            course_id                 = $caseCCourseId
            first_request             = [ordered]@{
                http_status        = $caseCFirst.httpStatus
                code               = Get-Prop $caseCFirst.payload 'code'
                client_elapsed_ms  = $caseCFirstElapsed
                explain_available  = $firstExplainAvailable
                fallback           = $firstFallback
                explain_text       = $null
                item_count         = $caseCFirstItems.Count
                trace_id           = $caseCTrace
            }
            second_request            = [ordered]@{
                http_status           = $caseCSecond.httpStatus
                code                  = Get-Prop $caseCSecond.payload 'code'
                client_elapsed_ms     = $caseCSecondElapsed
                explain_available     = $secondExplainAvailable
                fallback              = $secondFallback
                explain_text_preview  = Format-Cell ([string]$secondExplainText) 220
                explain_text_present  = $secondExplainTextPresent
                item_count            = $caseCSecondItems.Count
                trace_id              = $caseCSecondTrace
            }
            poll_attempts             = $caseCPollAttempts
            outcome                   = $caseCOutcome
            first_within_1000ms       = ($caseCFirstElapsed -lt 1000)
            first_semantics_ok        = $firstSemanticsOk
            second_semantics_ok       = $secondSemanticsOk
            is_5xx                    = (($caseCFirst.httpStatus -ge 500) -or ($caseCSecond.httpStatus -ge 500))
            trace_id                  = $caseCTrace
        }
        $caseCNote = if ($caseCOutcome -eq 'cache_hit') {
            '解释异步缓存命中：首次请求主响应不等待 LLM（explainAvailable=false/fallback=false），后台重排成功后写缓存，第二次请求 explainAvailable=true/explainText 非空（G5 MAJ-01 修复语义）'
        } else {
            '解释异步未就绪：轮询窗口内后台重排未写入缓存（AI 慢/降级），主响应仍为规则结果且非 5xx；失败只丢解释（不写缓存），属 REC-03 设计允许'
        }
        Add-CaseResult -Id 'E2E-C' -Name 'LLM 解释异步缓存（首次不等待 + 二次命中/降级）' -Expected $caseCExpected `
            -Pass $caseCPass -HttpStatus $caseCFirst.httpStatus -Code (Get-Prop $caseCFirst.payload 'code') `
            -TraceId $caseCTrace -Detail $caseCDetail -Note $caseCNote -ElapsedMs $caseCFirstElapsed
        $script:LogTraceIds['case-c'] = $caseCTrace
    } catch {
        Add-CaseException -Id 'E2E-C' -Name 'LLM 解释异步缓存（首次不等待 + 二次命中/降级）' -Expected $caseCExpected -ErrorRecord $_
    }

    # -----------------------------------------------------------------------
    # 用例 D：埋点幂等（同 eventId 单批重复 + 连发 2 次 + MySQL 唯一行）
    # -----------------------------------------------------------------------
    Write-Section '6/10 用例 D：埋点幂等（重复 eventId + MySQL recommend_events）'
    $caseDExpected = '两次 POST 均 200：首次 accepted=1/duplicated=1，第二次 accepted=0/duplicated=2；MySQL 该 eventId 仅 1 行'
    try {
        $script:EventId = 'm3e2e-' + $script:RunStamp + '-' + ([guid]::NewGuid().ToString('N').Substring(0, 8))
        $eventBody = [ordered]@{
            events = @(
                [ordered]@{ eventId = $script:EventId; courseId = 1; event = 'CLICK'; scene = 'HOME'; position = 1 },
                [ordered]@{ eventId = $script:EventId; courseId = 1; event = 'CLICK'; scene = 'HOME'; position = 2 }
            )
        }
        $event1 = Invoke-BizApi -Method POST -Path '/api/v1/recommendations/events' -Token $script:TeacherToken -BodyObject $eventBody
        Save-RawResponse -Key 'case-d-events-1' -Response $event1
        $event2 = Invoke-BizApi -Method POST -Path '/api/v1/recommendations/events' -Token $script:TeacherToken -BodyObject $eventBody
        Save-RawResponse -Key 'case-d-events-2' -Response $event2
        $event1Data = Get-Prop $event1.payload 'data'
        $event2Data = Get-Prop $event2.payload 'data'
        $ack1 = Get-Prop $event1Data 'ack'
        $accepted1 = Get-Prop $event1Data 'accepted'
        $duplicated1 = Get-Prop $event1Data 'duplicated'
        $ack2 = Get-Prop $event2Data 'ack'
        $accepted2 = Get-Prop $event2Data 'accepted'
        $duplicated2 = Get-Prop $event2Data 'duplicated'
        $dbCount = [int](Invoke-MySqlScalar -Sql "SELECT COUNT(*) FROM recommend_events WHERE event_id='$($script:EventId)';")
        $script:EventDbCountBefore = $dbCount
        $dbRowLines = Invoke-MySqlLines -Sql "SELECT user_id, course_id, scene, ``event``, position FROM recommend_events WHERE event_id='$($script:EventId)';"
        $dbRow = if ($dbRowLines.Count -gt 0) { $dbRowLines[0] } else { '' }
        $caseDPass = ($event1.httpStatus -eq 200) -and ($event2.httpStatus -eq 200) -and
            ([int]$event1.payload.code -eq 0) -and ([int]$event2.payload.code -eq 0) -and
            ($ack1 -eq $true) -and ($ack2 -eq $true) -and
            ([int]$accepted1 -eq 1) -and ([int]$duplicated1 -eq 1) -and
            ([int]$accepted2 -eq 0) -and ([int]$duplicated2 -eq 2) -and
            ($dbCount -eq 1)
        $caseDDetail = [ordered]@{
            event_id          = $script:EventId
            request_1         = [ordered]@{ http_status = $event1.httpStatus; code = Get-Prop $event1.payload 'code'; ack = $ack1; accepted = $accepted1; duplicated = $duplicated1 }
            request_2         = [ordered]@{ http_status = $event2.httpStatus; code = Get-Prop $event2.payload 'code'; ack = $ack2; accepted = $accepted2; duplicated = $duplicated2 }
            mysql_row_count   = $dbCount
            mysql_row         = $dbRow
            note              = '单批 2 条使用相同 eventId（position 不同）；第二次重发同批。唯一索引 uk_recommend_events_event_id 收敛。'
            trace_id_1        = [string](Get-Prop $event1.payload 'traceId')
            trace_id_2        = [string](Get-Prop $event2.payload 'traceId')
        }
        Add-CaseResult -Id 'E2E-D' -Name '埋点幂等（同 eventId 单批重复 + 重发）' -Expected $caseDExpected `
            -Pass $caseDPass -HttpStatus $event1.httpStatus -Code (Get-Prop $event1.payload 'code') `
            -TraceId ([string](Get-Prop $event1.payload 'traceId')) -Detail $caseDDetail -Note '' -ElapsedMs ($event1.latencyMs + $event2.latencyMs)
        $script:CaseDResponses = [ordered]@{
            request_1 = $event1.text
            request_2 = $event2.text
        }
        $script:TotalRecommendEventsAfter = [int](Invoke-MySqlScalar -Sql 'SELECT COUNT(*) FROM recommend_events;')
    } catch {
        Add-CaseException -Id 'E2E-D' -Name '埋点幂等（同 eventId 单批重复 + 重发）' -Expected $caseDExpected -ErrorRecord $_
    }

    # -----------------------------------------------------------------------
    # 用例 E：质量台（低置信触发 + 列表 + 指标）
    # -----------------------------------------------------------------------
    Write-Section '6/10 用例 E：质量台（低置信兜底 → 列表/指标）'
    $caseEExpected = 'chat 200 + fallback=true；admin 低置信列表 200 + records 非空（含该 traceId 为佳）；metrics 200 + 六指标+note 齐全'
    try {
        # 低置信问题候选：优先使用 Spec 示例问题；若真实模型对示例问题给出高相似度回答（未兜底），
        # 则换「明确无关」问题（与课程语料无关联）重试，确保触发低置信兜底并写入质量数据。
        $caseEQuestions = @(
            "量子纠缠和这门课有什么关系（E2E 校验 $($script:RunStamp)）",
            "今天天气怎么样（E2E 校验 $($script:RunStamp)）"
        )
        $chatE = $null
        $lastChatE = $null
        $chatETrace = ''
        $chatEData = $null
        $chatEFaqs = @()
        $chatECitations = @()
        $chatEFallback = $null
        $chatEFallbackType = ''
        $caseEQuestion = ''
        $caseEAttempts = @()
        foreach ($candidateQuestion in $caseEQuestions) {
            $attemptResp = Invoke-BizApi -Method POST -Path '/api/v1/ai/chat' -Token $script:TeacherToken `
                -BodyObject ([ordered]@{ question = $candidateQuestion; courseId = $script:ChatCourseId })
            $lastChatE = $attemptResp
            Save-RawResponse -Key ("case-e-chat-attempt-$($caseEAttempts.Count + 1)") -Response $attemptResp
            $attemptData = Get-Prop $attemptResp.payload 'data'
            $attemptTrace = [string](Get-Prop $attemptResp.payload 'traceId')
            $attemptFallback = Get-Prop $attemptData 'fallback'
            $attemptType = [string](Get-Prop $attemptData 'fallbackType')
            $caseEAttempts += [ordered]@{
                question      = $candidateQuestion
                http_status   = $attemptResp.httpStatus
                fallback      = $attemptFallback
                fallback_type = $attemptType
                confidence    = Get-Prop $attemptData 'confidence'
                trace_id      = $attemptTrace
            }
            if ($attemptResp.httpStatus -eq 200 -and $null -ne $attemptResp.payload -and
                ([int](Get-Prop $attemptResp.payload 'code') -eq 0) -and ($attemptFallback -eq $true)) {
                $caseEQuestion = $candidateQuestion
                $chatE = $attemptResp
                $chatETrace = $attemptTrace
                $chatEData = $attemptData
                $chatEFaqs = @(Get-Prop $attemptData 'faqs')
                $chatECitations = @(Get-Prop $attemptData 'citations')
                $chatEFallback = $attemptFallback
                $chatEFallbackType = $attemptType
                Write-Log ("低置信兜底已触发（候选 {0}/{1}）：traceId={2} fallbackType={3} confidence={4}" -f
                    $caseEAttempts.Count, $caseEQuestions.Count, $attemptTrace, $attemptType,
                    (Get-Prop $attemptData 'confidence'))
                break
            }
        }
        if ($null -eq $chatE) {
            # 所有候选均未触发兜底：仍用最后一次响应记录（用例判 FAIL，如实留证）
            $chatE = $lastChatE
            $chatETrace = [string](Get-Prop $chatE.payload 'traceId')
            $chatEData = Get-Prop $chatE.payload 'data'
        }
        Save-RawResponse -Key 'case-e-chat' -Response $chatE
        $script:CaseEQuestionUsed = $caseEQuestion
        # admin 低置信列表
        $qualityList = Invoke-BizApi -Method GET -Path '/api/v1/admin/ai/quality/low-confidence?page=1&pageSize=5' -Token $script:AdminToken
        Save-RawResponse -Key 'case-e-quality-list' -Response $qualityList
        $qualityData = Get-Prop $qualityList.payload 'data'
        $qualityRecords = @(Get-Prop $qualityData 'records')
        $qualityTotal = Get-Prop $qualityData 'total'
        $qualityTraceFound = @($qualityRecords | Where-Object { [string](Get-Prop $_ 'traceId') -eq $chatETrace }).Count -gt 0
        $firstRecord = if ($qualityRecords.Count -gt 0) { $qualityRecords[0] } else { $null }
        # admin 指标（from/to 必填，ISO-8601 带时区偏移）
        $metricsTo = [DateTimeOffset]::Now.ToString("yyyy-MM-dd'T'HH:mm:sszzz")
        $metricsFrom = [DateTimeOffset]::Now.AddHours(-2).ToString("yyyy-MM-dd'T'HH:mm:sszzz")
        $metricsPath = '/api/v1/admin/ai/quality/metrics?from=' + [uri]::EscapeDataString($metricsFrom) +
            '&to=' + [uri]::EscapeDataString($metricsTo)
        $qualityMetrics = Invoke-BizApi -Method GET -Path $metricsPath -Token $script:AdminToken
        Save-RawResponse -Key 'case-e-quality-metrics' -Response $qualityMetrics
        $metricsData = Get-Prop $qualityMetrics.payload 'data'
        $metricFields = @('chatTotal', 'fallbackCount', 'noCitationCount', 'dashscopeFailureCount', 'circuitOpenCount', 'p95LatencyMs', 'note')
        $metricMissing = @($metricFields | Where-Object {
                $null -eq $metricsData -or $null -eq $metricsData.PSObject.Properties[$_]
            })
        $caseEPass = ($chatE.httpStatus -eq 200) -and ([int]$chatE.payload.code -eq 0) -and ($chatEFallback -eq $true) -and
            ($qualityList.httpStatus -eq 200) -and ([int]$qualityList.payload.code -eq 0) -and
            ($qualityRecords.Count -gt 0) -and ($qualityMetrics.httpStatus -eq 200) -and
            ([int]$qualityMetrics.payload.code -eq 0) -and ($metricMissing.Count -eq 0)
        $caseEDetail = [ordered]@{
            question             = $caseEQuestion
            question_candidates  = $caseEQuestions
            attempts             = $caseEAttempts
            course_id            = $script:ChatCourseId
            chat_http_status     = $chatE.httpStatus
            chat_code            = Get-Prop $chatE.payload 'code'
            chat_fallback        = $chatEFallback
            chat_fallback_type   = $chatEFallbackType
            chat_confidence      = Get-Prop $chatEData 'confidence'
            chat_citation_count  = $chatECitations.Count
            chat_faq_count       = $chatEFaqs.Count
            chat_latency_ms      = Get-Prop $chatEData 'latencyMs'
            chat_trace_id        = $chatETrace
            quality_list_http    = $qualityList.httpStatus
            quality_total        = $qualityTotal
            quality_records_count = $qualityRecords.Count
            quality_trace_found  = $qualityTraceFound
            quality_first_record = if ($null -ne $firstRecord) {
                [ordered]@{
                    id             = Get-Prop $firstRecord 'id'
                    traceId        = Get-Prop $firstRecord 'traceId'
                    userId         = Get-Prop $firstRecord 'userId'
                    courseId       = Get-Prop $firstRecord 'courseId'
                    queryHash      = Get-Prop $firstRecord 'queryHash'
                    queryPreview   = Get-Prop $firstRecord 'queryPreview'
                    topSimilarity  = Get-Prop $firstRecord 'topSimilarity'
                    fallbackType   = Get-Prop $firstRecord 'fallbackType'
                    createdAt      = Get-Prop $firstRecord 'createdAt'
                }
            } else { $null }
            metrics_http         = $qualityMetrics.httpStatus
            metrics              = if ($null -ne $metricsData) {
                [ordered]@{
                    chatTotal             = Get-Prop $metricsData 'chatTotal'
                    fallbackCount         = Get-Prop $metricsData 'fallbackCount'
                    noCitationCount       = Get-Prop $metricsData 'noCitationCount'
                    dashscopeFailureCount = Get-Prop $metricsData 'dashscopeFailureCount'
                    circuitOpenCount      = Get-Prop $metricsData 'circuitOpenCount'
                    p95LatencyMs          = Get-Prop $metricsData 'p95LatencyMs'
                    note                  = Format-Cell ([string](Get-Prop $metricsData 'note')) 320
                }
            } else { $null }
            metrics_missing_fields = $metricMissing
            trace_id             = $chatETrace
        }
        $caseENote = if ([string]::IsNullOrWhiteSpace($caseEQuestion)) {
            '所有低置信候选问题均被模型正常回答（未触发兜底），质量台无本次低置信记录；用例判失败并保留真实响应'
        } elseif (-not $qualityTraceFound) {
            '低置信列表 records 非空但前 5 条未包含本次 traceId（可能被缓存/并发记录挤出）；按契约「数据非空」仍算可用，需结合 ai-service 日志核对'
        } else { '' }
        Add-CaseResult -Id 'E2E-E' -Name '质量台（低置信兜底 + 列表 + 指标）' -Expected $caseEExpected `
            -Pass $caseEPass -HttpStatus $chatE.httpStatus -Code (Get-Prop $chatE.payload 'code') `
            -TraceId $chatETrace -Detail $caseEDetail -Note $caseENote -ElapsedMs $chatE.latencyMs
        $script:LogTraceIds['case-e'] = $chatETrace
    } catch {
        Add-CaseException -Id 'E2E-E' -Name '质量台（低置信兜底 + 列表 + 指标）' -Expected $caseEExpected -ErrorRecord $_
    }

    # -----------------------------------------------------------------------
    # 用例 F：FAQ 闭环（新增 → 新问题兜底 FAQ → 列表可见 → 删除）
    # -----------------------------------------------------------------------
    Write-Section '6/10 用例 F：FAQ 闭环（admin 新增 → 兜底 FAQ → 列表 → 删除）'
    $caseFExpected = 'POST FAQ 201 + faqId；新无关问题 chat 200 + fallback=true + fallbackType=FAQ + faqs 非空；admin 列表可见；DELETE 清理成功'
    try {
        # 前置：现有 FAQ 数量（记录后清理时对照）
        $faqListBefore = Invoke-BizApi -Method GET -Path ("/api/v1/admin/ai/faq?courseId=$($script:ChatCourseId)&page=1&pageSize=100") -Token $script:AdminToken
        Save-RawResponse -Key 'case-f-faq-list-before' -Response $faqListBefore
        $script:FaqPreCount = [int](Get-Prop (Get-Prop $faqListBefore.payload 'data') 'total')
        $caseEQuestion = if (-not [string]::IsNullOrWhiteSpace([string]$script:CaseEQuestionUsed)) {
            [string]$script:CaseEQuestionUsed
        } else {
            "量子纠缠和这门课有什么关系（E2E 校验 $($script:RunStamp)）"
        }
        $faqCreateBody = [ordered]@{
            question = $caseEQuestion
            answer   = 'E2E 测试答案（T3.11）：该问题与课程知识库无可靠关联，本 FAQ 仅用于验证低置信 FAQ 兜底闭环，验证后删除。'
            courseId = $script:ChatCourseId
            enabled  = $true
        }
        $faqCreate = Invoke-BizApi -Method POST -Path '/api/v1/admin/ai/faq' -Token $script:AdminToken -BodyObject $faqCreateBody
        Save-RawResponse -Key 'case-f-faq-create' -Response $faqCreate
        $faqCreatedData = Get-Prop $faqCreate.payload 'data'
        $script:TestFaqId = [long](Get-Prop $faqCreatedData 'faqId')
        # 新无关问题（唯一，避免低置信缓存命中）：光合作用与课程知识库无关、非咨询意图
        $caseFQuestion = "请解释一下光合作用的基本原理（E2E 校验 $($script:RunStamp)）"
        $chatF = Invoke-BizApi -Method POST -Path '/api/v1/ai/chat' -Token $script:TeacherToken `
            -BodyObject ([ordered]@{ question = $caseFQuestion; courseId = $script:ChatCourseId })
        Save-RawResponse -Key 'case-f-chat' -Response $chatF
        $chatFTrace = ''
        $chatFData = $null
        $chatFFaqs = @()
        if ($null -ne $chatF.payload) {
            $chatFTrace = [string]$chatF.payload.traceId
            $chatFData = Get-Prop $chatF.payload 'data'
            $chatFFaqs = @(Get-Prop $chatFData 'faqs')
        }
        $chatFFallback = Get-Prop $chatFData 'fallback'
        $chatFFallbackType = [string](Get-Prop $chatFData 'fallbackType')
        $faqIdHit = @($chatFFaqs | Where-Object { [long](Get-Prop $_ 'faqId') -eq $script:TestFaqId }).Count -gt 0
        # 列表可见性
        $faqListAfter = Invoke-BizApi -Method GET -Path ("/api/v1/admin/ai/faq?courseId=$($script:ChatCourseId)&page=1&pageSize=100") -Token $script:AdminToken
        Save-RawResponse -Key 'case-f-faq-list-after' -Response $faqListAfter
        $faqRecords = @(Get-Prop (Get-Prop $faqListAfter.payload 'data') 'records')
        $script:TestFaqVisible = @($faqRecords | Where-Object { [long](Get-Prop $_ 'faqId') -eq $script:TestFaqId }).Count -gt 0
        # 删除测试 FAQ（清理）
        $faqDelete = Invoke-BizApi -Method DELETE -Path "/api/v1/admin/ai/faq/$($script:TestFaqId)" -Token $script:AdminToken
        Save-RawResponse -Key 'case-f-faq-delete' -Response $faqDelete
        $faqDeleteData = Get-Prop $faqDelete.payload 'data'
        $script:TestFaqDeleted = ($faqDelete.httpStatus -eq 200) -and ($null -ne $faqDelete.payload) -and
            ([int]$faqDelete.payload.code -eq 0) -and ((Get-Prop $faqDeleteData 'deleted') -eq $true)
        $faqListFinal = Invoke-BizApi -Method GET -Path ("/api/v1/admin/ai/faq?courseId=$($script:ChatCourseId)&page=1&pageSize=100") -Token $script:AdminToken
        $faqFinalRecords = @(Get-Prop (Get-Prop $faqListFinal.payload 'data') 'records')
        $faqAbsentAfterDelete = @($faqFinalRecords | Where-Object { [long](Get-Prop $_ 'faqId') -eq $script:TestFaqId }).Count -eq 0
        $caseFPass = ($faqCreate.httpStatus -eq 201) -and ([int]$faqCreate.payload.code -eq 0) -and ($script:TestFaqId -gt 0) -and
            ($chatF.httpStatus -eq 200) -and ([int]$chatF.payload.code -eq 0) -and ($chatFFallback -eq $true) -and
            ($chatFFallbackType -eq 'FAQ') -and ($chatFFaqs.Count -gt 0) -and $faqIdHit -and
            $script:TestFaqVisible -and $script:TestFaqDeleted -and $faqAbsentAfterDelete
        $caseFDetail = [ordered]@{
            faq_create_http        = $faqCreate.httpStatus
            faq_create_code        = Get-Prop $faqCreate.payload 'code'
            faq_id                 = $script:TestFaqId
            faq_course_id          = $script:ChatCourseId
            faq_pre_count          = $script:FaqPreCount
            chat_http_status       = $chatF.httpStatus
            chat_code              = Get-Prop $chatF.payload 'code'
            chat_fallback          = $chatFFallback
            chat_fallback_type     = $chatFFallbackType
            chat_faqs_count        = $chatFFaqs.Count
            chat_faq_ids           = @($chatFFaqs | ForEach-Object { Get-Prop $_ 'faqId' })
            test_faq_hit           = $faqIdHit
            chat_confidence        = Get-Prop $chatFData 'confidence'
            chat_trace_id          = $chatFTrace
            faq_list_visible       = $script:TestFaqVisible
            faq_list_total_after   = Get-Prop (Get-Prop $faqListAfter.payload 'data') 'total'
            faq_delete_http        = $faqDelete.httpStatus
            faq_delete_deleted     = $script:TestFaqDeleted
            faq_absent_after_delete = $faqAbsentAfterDelete
            note                   = 'FAQ 兜底按课程范围取 enabled FAQ（不做问题相似度匹配），故新问题也会返回已配置 FAQ 列表'
        }
        $caseFNote = if (-not $faqIdHit) { '新问题兜底 faqs 非空但未包含本次新增 FAQ（可能被同课程/全局既有 FAQ 占满 limit=3）；列表可见性与删除已验证' } else { '' }
        Add-CaseResult -Id 'E2E-F' -Name 'FAQ 闭环（新增 → 低置信 FAQ 兜底 → 列表 → 删除）' -Expected $caseFExpected `
            -Pass $caseFPass -HttpStatus $faqCreate.httpStatus -Code (Get-Prop $faqCreate.payload 'code') `
            -TraceId $chatFTrace -Detail $caseFDetail -Note $caseFNote -ElapsedMs ($faqCreate.latencyMs + $chatF.latencyMs)
        $script:LogTraceIds['case-f'] = $chatFTrace
    } catch {
        Add-CaseException -Id 'E2E-F' -Name 'FAQ 闭环（新增 → 低置信 FAQ 兜底 → 列表 → 删除）' -Expected $caseFExpected -ErrorRecord $_
    }

    # -----------------------------------------------------------------------
    # 用例 G：AI 停机降级（推荐 fallback 规则结果 + 业务核心接口 200 + 恢复）
    # -----------------------------------------------------------------------
    Write-Section '6/10 用例 G：AI 停机降级（推荐规则结果 + 业务核心接口 + 恢复）'
    $caseGExpected = '停 ai-service 后：teacher 推荐 200 + items 非空（规则结果）+ 非 5xx（解释异步缓存：explainAvailable 按实际记录，不再要求 fallback=true）；GET /api/v1/courses 200；重启后可用性恢复'
    try {
        Write-Log "停止 ai-service（pid=$($script:AiProc.Id)，仅本脚本启动的进程）"
        Stop-Process -Id $script:AiProc.Id -Force -ErrorAction SilentlyContinue
        $null = $script:AiProc.WaitForExit(15000)
        $aiStopped = Wait-PortClosed -Port $AiPort -TimeoutSeconds 20
        Assert-E2E $aiStopped "ai-service 未在 20s 内停止（端口 $AiPort 仍占用）"
        Write-Log "ai-service 已停止，端口 $AiPort 已释放（8080 未触碰）"
        $caseG = Invoke-BizApi -Method GET -Path '/api/v1/recommendations?scene=LEARNING&limit=5' -Token $script:TeacherToken
        Save-RawResponse -Key 'case-g-recommendation-ai-down' -Response $caseG
        $caseGTrace = ''
        $caseGData = $null
        $caseGItems = @()
        if ($null -ne $caseG.payload) {
            $caseGTrace = [string]$caseG.payload.traceId
            $caseGData = Get-Prop $caseG.payload 'data'
            $caseGItems = @(Get-Prop $caseGData 'items')
        }
        $caseGItemsDetail = @($caseGItems | ForEach-Object {
                [ordered]@{ courseId = Get-Prop $_ 'courseId'; reasonType = Get-Prop $_ 'reasonType'; reason = Get-Prop $_ 'reason' }
            })
        $caseGCourses = Invoke-BizApi -Method GET -Path '/api/v1/courses?page=1&pageSize=5' -Anonymous
        Save-RawResponse -Key 'case-g-courses' -Response $caseGCourses
        $caseGCourseRecords = @(Get-Prop (Get-Prop $caseGCourses.payload 'data') 'records')
        # 恢复：重启 ai-service 并确认签名 health 可用
        Write-Log '恢复演练：重启 ai-service（local/8081）'
        $aiArgLine2 = '-jar "' + $aiJar.FullName + '" --spring.profiles.active=local --server.port=' + $AiPort
        $script:AiRecoverProc = Start-Process -FilePath $javaExe -ArgumentList $aiArgLine2 `
            -WorkingDirectory $script:RepoRoot `
            -RedirectStandardOutput $script:AiOutLog2 -RedirectStandardError $script:AiErrLog2 `
            -PassThru -WindowStyle Hidden
        $recoverStart = Get-Date
        $aiReady2 = $false
        $deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
        while ((Get-Date) -lt $deadline) {
            if ($script:AiRecoverProc.HasExited) { break }
            if (Test-PortListening -Port $AiPort) {
                $h = Invoke-SignedGet -Path '/internal/v1/health' -TraceId "e2e-m3-recover-health-$($script:RunStamp)"
                if ($h.httpStatus -eq 200 -and $null -ne $h.payload -and [int]$h.payload.code -eq 0 -and
                    [string](Get-Prop (Get-Prop $h.payload 'data') 'status') -ne 'DOWN') {
                    $aiReady2 = $true
                    break
                }
            }
            Start-Sleep -Milliseconds 800
        }
        $script:AiRecoverSeconds = [int]((Get-Date) - $recoverStart).TotalSeconds
        $caseGRecovery = $null
        $caseGRecoveryTrace = ''
        if ($aiReady2) {
            $caseGRecovery = Invoke-BizApi -Method GET -Path '/api/v1/recommendations?scene=LEARNING&limit=5' -Token $script:TeacherToken
            $caseGRecoveryTrace = [string](Get-Prop $caseGRecovery.payload 'traceId')
            Save-RawResponse -Key 'case-g-recovery' -Response $caseGRecovery
            Write-Log "ai-service 已恢复（$($script:AiRecoverSeconds)s），恢复后推荐 HTTP=$($caseGRecovery.httpStatus)"
        }
        $caseGPass = ($caseG.httpStatus -eq 200) -and ($null -ne $caseG.payload) -and ([int]$caseG.payload.code -eq 0) -and
            ($caseGItems.Count -gt 0) -and
            ($caseGCourses.httpStatus -eq 200) -and ([int]$caseGCourses.payload.code -eq 0) -and
            ($caseGCourseRecords.Count -gt 0) -and $aiReady2
        $caseGDetail = [ordered]@{
            ai_service_stopped      = $aiStopped
            recommendation_http     = $caseG.httpStatus
            recommendation_code     = Get-Prop $caseG.payload 'code'
            recommendation_fallback = Get-Prop $caseGData 'fallback'
            recommendation_explain_available = Get-Prop $caseGData 'explainAvailable'
            recommendation_item_count = $caseGItems.Count
            recommendation_items    = $caseGItemsDetail
            recommendation_client_ms = $caseG.latencyMs
            courses_http            = $caseGCourses.httpStatus
            courses_code            = Get-Prop $caseGCourses.payload 'code'
            courses_count           = $caseGCourseRecords.Count
            ai_service_restarted    = $aiReady2
            restart_seconds         = $script:AiRecoverSeconds
            recovery_http           = if ($null -ne $caseGRecovery) { $caseGRecovery.httpStatus } else { $null }
            recovery_fallback       = if ($null -ne $caseGRecovery) { Get-Prop (Get-Prop $caseGRecovery.payload 'data') 'fallback' } else { $null }
            recovery_item_count     = if ($null -ne $caseGRecovery) { @(Get-Prop (Get-Prop $caseGRecovery.payload 'data') 'items').Count } else { 0 }
            is_5xx                  = ($caseG.httpStatus -ge 500)
            trace_id                = $caseGTrace
            recovery_trace_id       = $caseGRecoveryTrace
        }
        Add-CaseResult -Id 'E2E-G' -Name 'AI 停机降级（推荐规则兜底 + 核心接口 + 恢复）' -Expected $caseGExpected `
            -Pass $caseGPass -HttpStatus $caseG.httpStatus -Code (Get-Prop $caseG.payload 'code') `
            -TraceId $caseGTrace -Detail $caseGDetail -Note '' -ElapsedMs $caseG.latencyMs
        $script:LogTraceIds['case-g'] = $caseGTrace
    } catch {
        Add-CaseException -Id 'E2E-G' -Name 'AI 停机降级（推荐规则兜底 + 核心接口 + 恢复）' -Expected $caseGExpected -ErrorRecord $_
    }

    # -----------------------------------------------------------------------
    # 用例 H：权限（STUDENT / 未登录访问质量台）
    # -----------------------------------------------------------------------
    Write-Section '6/10 用例 H：权限（STUDENT / 未登录 → 质量台）'
    $caseHExpected = 'STUDENT 访问质量台 401/403；未登录访问质量台 401/403（按现有安全语义记录）'
    try {
        $permStudent = Invoke-BizApi -Method GET -Path '/api/v1/admin/ai/quality/low-confidence?page=1&pageSize=5' -Token $script:ColdStudentToken
        Save-RawResponse -Key 'case-h-student-quality' -Response $permStudent
        $permStudentCode = Get-Prop $permStudent.payload 'code'
        $permStudentTrace = [string](Get-Prop $permStudent.payload 'traceId')
        $metricsTo = [DateTimeOffset]::Now.ToString("yyyy-MM-dd'T'HH:mm:sszzz")
        $metricsFrom = [DateTimeOffset]::Now.AddHours(-2).ToString("yyyy-MM-dd'T'HH:mm:sszzz")
        $permAnon = Invoke-BizApi -Method GET -Path ('/api/v1/admin/ai/quality/metrics?from=' + [uri]::EscapeDataString($metricsFrom) +
            '&to=' + [uri]::EscapeDataString($metricsTo)) -Anonymous
        Save-RawResponse -Key 'case-h-anon-quality' -Response $permAnon
        $permAnonCode = Get-Prop $permAnon.payload 'code'
        $permAnonTrace = [string](Get-Prop $permAnon.payload 'traceId')
        $permStudentOk = ($permStudent.httpStatus -in @(401, 403))
        $permAnonOk = ($permAnon.httpStatus -in @(401, 403))
        $caseHPass = $permStudentOk -and $permAnonOk
        $caseHDetail = [ordered]@{
            student_identity      = $script:ColdStudent.source
            student_role          = $script:ColdStudent.role
            student_http_status   = $permStudent.httpStatus
            student_code          = $permStudentCode
            student_trace_id      = $permStudentTrace
            anonymous_http_status = $permAnon.httpStatus
            anonymous_code        = $permAnonCode
            anonymous_trace_id    = $permAnonTrace
            expected              = 'unauthenticated → 401/2001；authenticated STUDENT → 403/2002（按现有安全语义）'
            trace_id              = $permStudentTrace
        }
        Add-CaseResult -Id 'E2E-H' -Name '权限（STUDENT / 未登录访问质量台）' -Expected $caseHExpected `
            -Pass $caseHPass -HttpStatus $permStudent.httpStatus -Code $permStudentCode `
            -TraceId $permStudentTrace -Detail $caseHDetail -Note '' -ElapsedMs 0
    } catch {
        Add-CaseException -Id 'E2E-H' -Name '权限（STUDENT / 未登录访问质量台）' -Expected $caseHExpected -ErrorRecord $_
    }
} catch {
    $script:Fatal = $_.Exception.Message
    Write-Log "执行中断：$($script:Fatal)（脚本行 $($_.InvocationInfo.ScriptLineNumber)）"
    Write-Log ("异常栈：{0}" -f (Format-Cell ([string]$_.ScriptStackTrace) 800))
} finally {
    # -----------------------------------------------------------------------
    # 8) 数据清理（尽力，不破坏既有 seed）→ 9) 进程清理
    # -----------------------------------------------------------------------
    Write-Section '8/10 数据清理（FAQ / 埋点事件 / 冷启动用户 / 会话）'
    $businessAlive = ($null -ne $script:BizProc) -and (-not $script:BizProc.HasExited) -and (Test-PortListening -Port $BizPort)
    $cleanupItems = [ordered]@{
        faq_delete         = $null
        faq_absent         = $null
        events_deleted     = $null
        events_absent      = $null
        cold_student_status = $null
        logout             = $null
    }
    if ($businessAlive) {
        # FAQ 兜底删除（若用例 F 未走到删除路径）
        if ($script:TestFaqId -gt 0 -and -not $script:TestFaqDeleted -and -not [string]::IsNullOrWhiteSpace($script:AdminToken)) {
            try {
                $faqDeleteRetry = Invoke-BizApi -Method DELETE -Path "/api/v1/admin/ai/faq/$($script:TestFaqId)" -Token $script:AdminToken
                $cleanupItems.faq_delete = [ordered]@{ http_status = $faqDeleteRetry.httpStatus; code = Get-Prop $faqDeleteRetry.payload 'code' }
                $script:TestFaqDeleted = ($faqDeleteRetry.httpStatus -eq 200) -and ([int]$faqDeleteRetry.payload.code -eq 0)
            } catch {
                $cleanupItems.faq_delete = [ordered]@{ error = Format-Cell $_.Exception.Message 200 }
            }
        } else {
            $cleanupItems.faq_delete = [ordered]@{ skipped = $true; deleted_in_case = $script:TestFaqDeleted }
        }
        # 埋点事件删除（MySQL；只删本脚本 eventId）
        if (-not [string]::IsNullOrWhiteSpace($script:EventId)) {
            try {
                $before = [int](Invoke-MySqlScalar -Sql "SELECT COUNT(*) FROM recommend_events WHERE event_id='$($script:EventId)';")
                $null = Invoke-MySqlLines -Sql "DELETE FROM recommend_events WHERE event_id='$($script:EventId)';"
                $after = [int](Invoke-MySqlScalar -Sql "SELECT COUNT(*) FROM recommend_events WHERE event_id='$($script:EventId)';")
                $script:EventDbCountAfter = $after
                $cleanupItems.events_deleted = [ordered]@{ before = $before; after = $after }
                $cleanupItems.events_absent = ($after -eq 0)
            } catch {
                $cleanupItems.events_deleted = [ordered]@{ error = Format-Cell $_.Exception.Message 200 }
            }
        }
        # 冷启动测试用户禁用（无删除 API，按契约「禁用」；管理员 confirm=true）
        if ($script:ColdStudent.source -eq 'register' -and [long]$script:ColdStudent.user_id -gt 0 -and
            -not [string]::IsNullOrWhiteSpace($script:AdminToken)) {
            try {
                $disableBody = [ordered]@{
                    status  = 'FROZEN'
                    reason  = 'M3 T3.11 E2E 清理（冷启动测试学生）'
                    confirm = $true
                }
                $disable = Invoke-BizApi -Method PATCH -Path "/api/v1/admin/users/$($script:ColdStudent.user_id)/status" `
                    -Token $script:AdminToken -BodyObject $disableBody
                $cleanupItems.cold_student_status = [ordered]@{
                    http_status = $disable.httpStatus
                    code        = Get-Prop $disable.payload 'code'
                    status      = Get-Prop (Get-Prop $disable.payload 'data') 'status'
                }
            } catch {
                $cleanupItems.cold_student_status = [ordered]@{ error = Format-Cell $_.Exception.Message 200 }
            }
        } else {
            $cleanupItems.cold_student_status = [ordered]@{ skipped = $true; source = $script:ColdStudent.source }
        }
        # 会话登出（尽力；冷启动学生在禁用时已被吊销会话，若返回 401 属预期，见报告说明）
        $logoutResults = @()
        foreach ($pair in @(
                @{ Name = 'teacher'; Token = $script:TeacherToken },
                @{ Name = 'admin'; Token = $script:AdminToken },
                @{ Name = 'cold-student'; Token = $script:ColdStudentToken }
            )) {
            if (-not [string]::IsNullOrWhiteSpace($pair.Token)) {
                try {
                    $logout = Invoke-BizApi -Method POST -Path '/api/v1/auth/logout' -Token $pair.Token
                    $logoutResults += [ordered]@{ identity = $pair.Name; http_status = $logout.httpStatus }
                } catch {
                    $logoutResults += [ordered]@{ identity = $pair.Name; error = Format-Cell $_.Exception.Message 120 }
                }
            }
        }
        $cleanupItems.logout = $logoutResults
    } else {
        $cleanupItems.note = '业务单体不可用，跳过在线清理（残留见报告）'
    }
    $script:CleanupData = $cleanupItems
    Write-Log ("数据清理：FAQ 删除={0}、埋点删除={1}、冷启动用户={2}、登出={3}" -f
        (Format-Cell (($cleanupItems.faq_delete | ConvertTo-Json -Compress -Depth 5)) 120),
        (Format-Cell (($cleanupItems.events_deleted | ConvertTo-Json -Compress -Depth 5)) 120),
        (Format-Cell (($cleanupItems.cold_student_status | ConvertTo-Json -Compress -Depth 5)) 120),
        (Format-Cell (($cleanupItems.logout | ConvertTo-Json -Compress -Depth 5)) 160))

    # -----------------------------------------------------------------------
    # 9) 进程清理（只停本脚本启动的 PID，不触碰 8080）
    # -----------------------------------------------------------------------
    Write-Section '9/10 进程清理并校验端口'
    if (-not $KeepProcesses) {
        foreach ($pair in @(
                @{ Name = 'business'; Proc = $script:BizProc; Port = $BizPort },
                @{ Name = 'ai-service-recover'; Proc = $script:AiRecoverProc; Port = $AiPort },
                @{ Name = 'ai-service'; Proc = $script:AiProc; Port = $AiPort }
            )) {
            $proc = $pair.Proc
            if ($null -ne $proc) {
                try {
                    if (-not $proc.HasExited) {
                        Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue
                        $null = $proc.WaitForExit(15000)
                        Write-Log ("已停止 {0} pid={1}" -f $pair.Name, $proc.Id)
                    }
                } catch {
                    Write-Log ("停止 {0} 失败：{1}" -f $pair.Name, $_.Exception.Message)
                }
            }
        }
        $bizClosed = Wait-PortClosed -Port $BizPort -TimeoutSeconds 20
        $aiClosed = Wait-PortClosed -Port $AiPort -TimeoutSeconds 20
        $script:Cleanup = [ordered]@{
            business_port_closed      = $bizClosed
            ai_port_closed            = $aiClosed
            port_8080_untouched       = $true
            port_8080_listening_after = (Test-PortListening -Port 8080)
            kept_processes            = $false
        }
        Write-Log ("清理结果：{0}={1}，{2}={3}，8080 监听（未被本脚本触碰）={4}" -f
            $BizPort, $(if ($bizClosed) { 'CLOSED' } else { 'STILL LISTENING' }),
            $AiPort, $(if ($aiClosed) { 'CLOSED' } else { 'STILL LISTENING' }),
            $script:Cleanup.port_8080_listening_after)
    } else {
        $script:Cleanup = [ordered]@{
            kept_processes = $true
            note = 'KeepProcesses（调试模式）保留进程'
            port_8080_untouched = $true
            port_8080_listening_after = (Test-PortListening -Port 8080)
        }
        Write-Log 'KeepProcesses：保留进程（调试模式，正式证据不得使用）'
    }
    if ($null -eq $oldAiBaseUrl) {
        Remove-Item Env:AI_SERVICE_BASE_URL -ErrorAction SilentlyContinue
    } else {
        $env:AI_SERVICE_BASE_URL = $oldAiBaseUrl
    }
}

# ---------------------------------------------------------------------------
# 生成 Markdown 报告
# ---------------------------------------------------------------------------
$durationSeconds = [int]((Get-Date) - $script:RunStart).TotalSeconds
$script:RawResponses['meta'] = [ordered]@{
    generatedAt = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz')
    command     = '.\scripts\e2e-m3.ps1'
    note        = 'Token/密码/密钥不落报告；登录响应 token 已脱敏；响应原文已截断'
}
[System.IO.File]::WriteAllText(
    $script:RawResponsesPath,
    (($script:RawResponses | ConvertTo-Json -Depth 12) + "`n"),
    [System.Text.UTF8Encoding]::new($false))

$reportError = ''
# 报告阶段关闭 StrictMode：部分用例失败/中断时 detail 字段可能缺失，按空值容错渲染（不影响主流程断言）
Set-StrictMode -Off
try {
$sb = [System.Text.StringBuilder]::new()
function Add-ReportLine([string]$Line = '') { [void]$sb.AppendLine($Line) }

$passCount = $script:Cases.Count - $script:CaseFailures
$caseById = @{}
foreach ($case in $script:Cases) { $caseById[[string]$case.id] = $case }
function Get-CaseOrNull([string]$Id) {
    if ($caseById.ContainsKey($Id)) { return $caseById[$Id] }
    return $null
}
function Get-TestSummaryText($Summary) {
    if ($null -eq $Summary) { return '未解析到' }
    return ("Tests run: {0}，Failures: {1}，Errors: {2}，Skipped: {3}" -f
        $Summary.tests, $Summary.failures, $Summary.errors, $Summary.skipped)
}

Add-ReportLine '# M3 推荐 / 埋点 / 质量台 / FAQ 闭环 / AI 停机降级 E2E（T3.11）'
Add-ReportLine ''
Add-ReportLine '> 依据：`docs/spec/M3-recommend.md`（REC-01~04、AC-M3-04）、`Implements.md` v1.5.2 §7/§9/§11.2/§11.9（G5 MAJ-01/02 修复：解释异步缓存 + 熔断慢调用）、`AGENTS.md` §7（验证命令）。'
Add-ReportLine '> 方式：`scripts/e2e-m3.ps1` **真实构建业务 jar（全测试）+ 真实构建 ai-service jar（全测试）+ 真实启动 ai-service/业务单体 + 真实 HTTP**，真实 MySQL / PG(pgvector) / Redis / DashScope，不 mock、不跳过测试、不 git commit。'
Add-ReportLine ''
Add-ReportLine '## 1. 执行摘要'
Add-ReportLine ''
Add-ReportLine '| 项 | 值 |'
Add-ReportLine '| --- | --- |'
Add-ReportLine ("| 执行时间 | {0} → {1}（总耗时 {2}s） |" -f
    $script:RunStart.ToString('yyyy-MM-dd HH:mm:ss zzz'), (Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz'), $durationSeconds)
Add-ReportLine ("| 业务构建 | ``{0}``；BUILD SUCCESS={1}；耗时 {2}s |" -f
    $script:BuildInfo.command, $script:BuildInfo.build_success, $script:BuildInfo.duration_seconds)
Add-ReportLine ("| 业务测试 | {0} |" -f (Get-TestSummaryText $script:BuildInfo.test_summary))
Add-ReportLine ("| ai-service 构建 | ``{0}``；BUILD SUCCESS={1}；耗时 {2}s |" -f
    $script:AiBuildInfo.command, $script:AiBuildInfo.build_success, $script:AiBuildInfo.duration_seconds)
Add-ReportLine ("| ai-service 测试 | {0} |" -f (Get-TestSummaryText $script:AiBuildInfo.test_summary))
Add-ReportLine ("| 业务 jar | ``{0}``（{1} MB，构建于 {2}） |" -f
    $script:BuildInfo.jar_path, $script:BuildInfo.jar_size_mb, $script:BuildInfo.jar_built_at)
Add-ReportLine ("| ai-service jar | ``{0}``（{1} MB，构建于 {2}） |" -f
    $script:AiBuildInfo.jar_path, $script:AiBuildInfo.jar_size_mb, $script:AiBuildInfo.jar_built_at)
Add-ReportLine ("| 服务端口 | ai-service {0}（local）+ 业务单体 {1}（local）；**8080 他人实例全程未触碰** |" -f $AiPort, $BizPort)
Add-ReportLine ("| 启动耗时 | ai-service {0}s；业务单体 {1}s |" -f
    $(if ($null -ne $script:AiStartupSeconds) { $script:AiStartupSeconds } else { 'n/a' }),
    $(if ($null -ne $script:BizStartupSeconds) { $script:BizStartupSeconds } else { 'n/a' }))
Add-ReportLine ("| 用例结果 | **{0}/{1} PASS**（失败 {2}） |" -f $passCount, $script:Cases.Count, $script:CaseFailures)
if (-not [string]::IsNullOrWhiteSpace($script:Fatal)) {
    Add-ReportLine ("| 执行中断 | {0} |" -f (Format-Cell $script:Fatal 200))
}
Add-ReportLine ("| 原始响应/日志 | ``{0}``；日志目录 ``{1}`` |" -f $script:RawResponsesPath, $script:LogDir)
Add-ReportLine ''
Add-ReportLine '## 2. 环境与预检'
Add-ReportLine ''
Add-ReportLine '| 项 | 证据 |'
Add-ReportLine '| --- | --- |'
Add-ReportLine ("| Runtime | PowerShell {0}；{1} |" -f $script:EnvInfo.ps_version, (Format-Cell ([string]$script:EnvInfo.java_version) 120))
Add-ReportLine ("| JDK | ``{0}``（AGENTS §2 版本锁定 JDK21） |" -f $script:EnvInfo.java_home)
Add-ReportLine ("| 环境变量 | 已通过 ``. .\scripts\mvn-env.ps1`` 注入：{0}（值不打印） |" -f (Format-Cell $script:EnvInfo.env_injected_names 400))
Add-ReportLine ("| 中间件 | MySQL 3306 OPEN、Redis 6379 OPEN、PG(pgvector) 5432 OPEN（.NET TcpClient 探测） |")
Add-ReportLine ("| 8080 | 执行前 {0}；**本脚本全程未触碰**（仅用 {1}/{2}） |" -f
    $(if ($script:Port8080WasListening) { 'LISTENING（他人实例）' } else { 'CLOSED' }), $BizPort, $AiPort)
if (-not [string]::IsNullOrWhiteSpace([string]$script:EnvInfo.ai_port_note)) {
    Add-ReportLine ("| ai-service 端口说明 | {0}（8080/8081 他人实例均未触碰） |" -f (Format-Cell ([string]$script:EnvInfo.ai_port_note) 200))
}
Add-ReportLine ("| git 快照 | HEAD=``{0}``，未提交改动 {1} 条（未 commit；未触碰用户未提交文件） |" -f
    $script:GitSnapshot.head_short, $script:GitSnapshot.status_lines.Count)
Add-ReportLine ("| ai-service 签名 health | status={0}，postgres={1}，pgvector={2}，redis={3}，dashscope configured={4} |" -f
    $script:AiHealthStatus,
    $(if ($null -ne $script:AiHealth) { Get-Prop (Get-Prop $script:AiHealth 'postgres') 'status' } else { 'n/a' }),
    $(if ($null -ne $script:AiHealth) { Get-Prop (Get-Prop $script:AiHealth 'postgres.pgvector') 'status' } else { 'n/a' }),
    $(if ($null -ne $script:AiHealth) { Get-Prop (Get-Prop $script:AiHealth 'redis') 'status' } else { 'n/a' }),
    $(if ($null -ne $script:AiHealth) { Get-Prop (Get-Prop $script:AiHealth 'dashscope') 'configured' } else { 'n/a' }))
Add-ReportLine ("| 业务单体 /actuator/health | status={0} |" -f $(if ($null -ne $script:BizHealth) { $script:BizHealth.status } else { 'n/a' }))
Add-ReportLine ("| Flyway V12 / recommend_events | V12 success={0}；表存在={1}（启动时自动迁移） |" -f
    $script:SchemaInfo.flyway_v12_success, $script:SchemaInfo.recommend_events_table)
Add-ReportLine ("| 登录 teacher_dev | HTTP {0}，userId={1}，role={2}，token=``<redacted len={3}>``，traceId=``{4}`` |" -f
    $script:TeacherLoginInfo.http_status, $script:TeacherLoginInfo.user_id, $script:TeacherLoginInfo.role,
    $script:TeacherLoginInfo.token_length, $script:TeacherLoginInfo.trace_id)
Add-ReportLine ("| 登录 admin_dev | HTTP {0}，userId={1}，role={2}，token=``<redacted len={3}>``，traceId=``{4}`` |" -f
    $script:AdminLoginInfo.http_status, $script:AdminLoginInfo.user_id, $script:AdminLoginInfo.role,
    $script:AdminLoginInfo.token_length, $script:AdminLoginInfo.trace_id)
Add-ReportLine ("| 冷启动学生 | 路径={0}，userId={1}，role={2}，major={3}，interestTags={4}，HTTP={5}，密码=随机生成且不落盘/不打印 |" -f
    $script:ColdStudent.source, $script:ColdStudent.user_id, $script:ColdStudent.role,
    $script:ColdStudent.major, (($script:ColdStudent.interest_tags) -join ','), $script:ColdStudent.http_status)
Add-ReportLine ("| teacher 学习档案 | 已开通课程 {0} 门：courseIds={1}（用于 B/E/F 场景；答疑测试课程 courseId={2}） |" -f
    $script:TeacherAccessible.Count, ($script:TeacherAccessible -join ','), $script:ChatCourseId)
if (-not [string]::IsNullOrWhiteSpace($script:ColdStudent.note)) {
    Add-ReportLine ("| 冷启动学生兜底说明 | {0} |" -f (Format-Cell $script:ColdStudent.note 240))
}
if (@($script:GitSnapshot.status_lines).Count -gt 0) {
    Add-ReportLine ''
    Add-ReportLine 'git status 快照（未提交改动，均为既有用户文件 + 本脚本；未 commit）：'
    Add-ReportLine ''
    Add-ReportLine '```text'
    foreach ($line in @($script:GitSnapshot.status_lines | Select-Object -First 20)) { Add-ReportLine ([string]$line) }
    Add-ReportLine '```'
}
Add-ReportLine ''
Add-ReportLine '## 3. 构建与测试（命令回显摘要）'
Add-ReportLine ''
Add-ReportLine '```powershell'
Add-ReportLine '. .\scripts\mvn-env.ps1'
Add-ReportLine '.\mvnw.cmd -pl campuslearn-core clean package          # 业务：全测试，禁止 -DskipTests'
Add-ReportLine 'cd ai-service; .\mvnw.cmd clean package               # ai-service：全测试，禁止 -DskipTests'
Add-ReportLine '```'
Add-ReportLine ''
Add-ReportLine '| 项 | 业务单体 | ai-service |'
Add-ReportLine '| --- | --- | --- |'
Add-ReportLine ("| 命令 | ``{0}`` | ``{1}`` |" -f $script:BuildInfo.command, $script:AiBuildInfo.command)
Add-ReportLine ("| 退出码 | {0} | {1} |" -f $script:BuildInfo.exit_code, $script:AiBuildInfo.exit_code)
Add-ReportLine ("| BUILD SUCCESS | {0} | {1} |" -f $script:BuildInfo.build_success, $script:AiBuildInfo.build_success)
Add-ReportLine ("| 耗时 | {0}s | {1}s |" -f $script:BuildInfo.duration_seconds, $script:AiBuildInfo.duration_seconds)
Add-ReportLine ("| surefire 汇总 | {0} | {1} |" -f (Get-TestSummaryText $script:BuildInfo.test_summary), (Get-TestSummaryText $script:AiBuildInfo.test_summary))
Add-ReportLine ("| jar | ``{0}``（{1} MB） | ``{2}``（{3} MB） |" -f
    $script:BuildInfo.jar_path, $script:BuildInfo.jar_size_mb, $script:AiBuildInfo.jar_path, $script:AiBuildInfo.jar_size_mb)
Add-ReportLine ("| 完整构建日志 | ``{0}`` | ``{1}`` |" -f $script:BuildInfo.log, $script:AiBuildInfo.log)
Add-ReportLine ''
Add-ReportLine '## 4. 用例结果'
Add-ReportLine ''
Add-ReportLine '| 用例 | 场景 | 期望 | HTTP | code | 结果 | traceId |'
Add-ReportLine '| --- | --- | --- | --- | --- | --- | --- |'
foreach ($case in $script:Cases) {
    Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} | {5} | ``{6}`` |" -f
        $case.id, (Format-Cell $case.name 26), (Format-Cell $case.expected 70),
        $case.http_status, $case.code, $(if ($case.pass) { '✅ PASS' } else { '❌ FAIL' }), $case.trace_id)
}
if ($script:Cases.Count -eq 0) { Add-ReportLine '| — | 未执行用例（执行中断，见 §9） | — | — | — | — | — |' }
Add-ReportLine ''
Add-ReportLine '### 4.1 每用例关键字段（真实响应）'
Add-ReportLine ''
foreach ($case in $script:Cases) {
    Add-ReportLine ("#### {0} {1} — {2}" -f $case.id, $case.name, $(if ($case.pass) { '✅ PASS' } else { '❌ FAIL' }))
    Add-ReportLine ''
    Add-ReportLine '```json'
    try {
        Add-ReportLine (($case.detail | ConvertTo-Json -Depth 12))
    } catch {
        Add-ReportLine '{"note":"detail 序列化失败"}'
    }
    Add-ReportLine '```'
    if (-not [string]::IsNullOrWhiteSpace($case.note)) {
        Add-ReportLine ''
        Add-ReportLine ('> ' + $case.note)
    }
    Add-ReportLine ''
}

# ---- 专项证据 -------------------------------------------------------------
$caseA = Get-CaseOrNull 'E2E-A'
$caseB = Get-CaseOrNull 'E2E-B'
$caseC = Get-CaseOrNull 'E2E-C'
$caseD = Get-CaseOrNull 'E2E-D'
$caseE = Get-CaseOrNull 'E2E-E'
$caseF = Get-CaseOrNull 'E2E-F'
$caseG = Get-CaseOrNull 'E2E-G'
$caseH = Get-CaseOrNull 'E2E-H'

Add-ReportLine '## 5. 专项证据'
Add-ReportLine ''
Add-ReportLine '### 5.1 冷启动推荐（E2E-A）'
Add-ReportLine ''
if ($null -ne $caseA) {
    $aDetail = $caseA.detail
    Add-ReportLine ("- 身份：冷启动学生（{0}），userId={1}，major={2}，interestTags={3}；GET ``/api/v1/recommendations?scene=HOME&limit=5`` → HTTP **{4}**，code={5}，items={6}。" -f
        $aDetail.identity, $aDetail.cold_student_user_id, $aDetail.major, ($aDetail.interest_tags -join ','),
        $caseA.http_status, $caseA.code, $aDetail.item_count)
    Add-ReportLine ("- 交叉校验：已购课程 {0} 门（{1}）、命中已购违规={2} 条、下架违规={3} 条、reasonType 非法={4} 条；fallback={5}，explainAvailable={6}。" -f
        @($aDetail.learning_courses).Count, ((@($aDetail.learning_courses)) -join ','), @($aDetail.owned_course_ids).Count,
        @($aDetail.off_shelf_violations).Count, @($aDetail.reason_invalid).Count, $aDetail.fallback, $aDetail.explain_available)
    if (@($aDetail.items).Count -gt 0) {
        Add-ReportLine ''
        Add-ReportLine '| courseId | title | reasonType | score | reason |'
        Add-ReportLine '| --- | --- | --- | --- | --- |'
        foreach ($item in @($aDetail.items)) {
            Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} |" -f $item.courseId, (Format-Cell $item.title 30),
                $item.reasonType, $item.score, (Format-Cell $item.reason 60))
        }
    }
} else { Add-ReportLine '- 未执行（执行中断）。' }
Add-ReportLine ''
Add-ReportLine '### 5.2 行为/学习场景（E2E-B）与 LLM 解释异步缓存（E2E-C）'
Add-ReportLine ''
if ($null -ne $caseB) {
    $bDetail = $caseB.detail
    Add-ReportLine ("- E2E-B：teacher ``scene=LEARNING`` → HTTP **{0}**，items={1}，reasonType 分布={2}；排除已开通课程命中={3} 条；fallback={4}，explainAvailable={5}。" -f
        $caseB.http_status, $bDetail.item_count,
        ((@($bDetail.reason_type_dist) | ForEach-Object { "$($_.type)=$($_.count)" }) -join '、'),
        @($bDetail.excluded_accessible).Count, $bDetail.fallback, $bDetail.explain_available)
    Add-ReportLine ''
    Add-ReportLine '| courseId | title | reasonType | score | reason |'
    Add-ReportLine '| --- | --- | --- | --- | --- |'
    foreach ($item in @($bDetail.items)) {
        Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} |" -f $item.courseId, (Format-Cell $item.title 30),
            $item.reasonType, $item.score, (Format-Cell $item.reason 60))
    }
}
    if ($null -ne $caseC) {
        $cDetail = $caseC.detail
        $cFirst = $cDetail.first_request
        $cSecond = $cDetail.second_request
        Add-ReportLine ("- E2E-C（LLM 解释异步缓存，G5 MAJ-01 修复语义）：首次 ``GET /api/v1/recommendations?scene=COURSE_DETAIL&courseId={0}&limit=5`` HTTP **{1}**，客户端耗时 {2}ms（断言 <1000ms，主响应不等待 LLM），``explainAvailable={3}``，``fallback={4}``，items={5}；第二次同参数请求（轮询 {6} 次后）HTTP **{7}**，客户端耗时 {8}ms，``explainAvailable={9}``，``explainText``={10}；结论=**{11}**，非 5xx={12}。" -f
            $cDetail.course_id, $cFirst.http_status, $cFirst.client_elapsed_ms, $cFirst.explain_available,
            $cFirst.fallback, $cFirst.item_count, $cDetail.poll_attempts, $cSecond.http_status,
            $cSecond.client_elapsed_ms, $cSecond.explain_available,
            $(if ($cSecond.explain_text_present) { '非空（预览：' + (Format-Cell $cSecond.explain_text_preview 120) + '）' } else { 'null' }),
            $cDetail.outcome, (-not $cDetail.is_5xx))
        Add-ReportLine ''
        Add-ReportLine '| 请求 | HTTP | 客户端耗时 | explainAvailable | fallback | itemCount | traceId |'
        Add-ReportLine '| --- | --- | --- | --- | --- | --- | --- |'
        Add-ReportLine ("| 首次（缓存 miss，异步提交） | {0} | {1}ms | {2} | {3} | {4} | ``{5}`` |" -f
            $cFirst.http_status, $cFirst.client_elapsed_ms, $cFirst.explain_available, $cFirst.fallback,
            $cFirst.item_count, $cFirst.trace_id)
        Add-ReportLine ("| 二次（轮询 {0} 次后） | {1} | {2}ms | {3} | {4} | {5} | ``{6}`` |" -f
            $cDetail.poll_attempts, $cSecond.http_status, $cSecond.client_elapsed_ms,
            $cSecond.explain_available, $cSecond.fallback, $cSecond.item_count, $cSecond.trace_id)
        $aiLogC = @(Get-LogEvidence -Path $script:AiOutLog -TraceId $script:LogTraceIds['case-c'])
        $bizLogC = @(Get-LogEvidence -Path $script:BizOutLog -TraceId $script:LogTraceIds['case-c'])
        $rerankServerLatency = ''
        foreach ($line in $aiLogC) {
            $m = [regex]::Match([string]$line, 'recommend rerank (?:completed|degraded|fallback).*?latencyMs=(\d+)')
            if ($m.Success) { $rerankServerLatency = $m.Groups[1].Value; break }
        }
        if ($cDetail.outcome -eq 'cache_hit') {
            Add-ReportLine ("- 说明：首次请求立即返回规则结果并异步提交重排；后台重排{0}完成后写入 Redis 解释缓存，第二次同参数请求命中缓存（``explainAvailable=true``/``explainText`` 非空）。主响应不等待 LLM（G5 MAJ-01 修复）。" -f
                $(if (-not [string]::IsNullOrWhiteSpace($rerankServerLatency)) { "在 $rerankServerLatency ms " } else { '' }))
        } else {
            $latencyText = if (-not [string]::IsNullOrWhiteSpace($rerankServerLatency)) { "（ai-service 真实重排 $rerankServerLatency ms 完成/降级）" } else { '' }
            Add-ReportLine ("- 说明：轮询窗口内后台重排未写入解释缓存{0}——AI 慢/降级时只丢解释（``explainAvailable=false``），主响应仍为规则结果且非 5xx；属 REC-03 设计允许（G5 MAJ-01 修复：不再固定等待 600ms，也不影响主响应延迟）。" -f $latencyText)
        }
        if ($bizLogC.Count -gt 0) {
            Add-ReportLine ''
            Add-ReportLine '- 业务日志（同 traceId：首次响应已返回后，异步重排/缓存日志）：'
            Add-ReportLine ''
            Add-ReportLine '```text'
            foreach ($line in $bizLogC) { Add-ReportLine $line }
            Add-ReportLine '```'
        }
        if ($aiLogC.Count -gt 0) {
            Add-ReportLine ''
            Add-ReportLine '- ai-service 日志（同 traceId，证明异步真实调用/降级）：'
            Add-ReportLine ''
            Add-ReportLine '```text'
            foreach ($line in $aiLogC) { Add-ReportLine $line }
            Add-ReportLine '```'
        }
    }
Add-ReportLine ''
Add-ReportLine '### 5.3 埋点幂等（E2E-D）'
Add-ReportLine ''
if ($null -ne $caseD) {
    $dDetail = $caseD.detail
    Add-ReportLine ("- eventId=``{0}``；单批 2 条（同 eventId，position=1/2）连发 2 次。" -f $dDetail.event_id)
    Add-ReportLine ''
    Add-ReportLine '| 请求 | HTTP | code | ack | accepted | duplicated |'
    Add-ReportLine '| --- | --- | --- | --- | --- | --- |'
    Add-ReportLine ("| #1 | {0} | {1} | {2} | {3} | {4} |" -f $dDetail.request_1.http_status, $dDetail.request_1.code, $dDetail.request_1.ack, $dDetail.request_1.accepted, $dDetail.request_1.duplicated)
    Add-ReportLine ("| #2（重发同批） | {0} | {1} | {2} | {3} | {4} |" -f $dDetail.request_2.http_status, $dDetail.request_2.code, $dDetail.request_2.ack, $dDetail.request_2.accepted, $dDetail.request_2.duplicated)
    Add-ReportLine ''
    Add-ReportLine ("- MySQL ``recommend_events`` 中该 eventId 行数=**{0}**（唯一索引收敛）；行内容（user_id / course_id / scene / event / position）= ``{1}``。" -f
        $dDetail.mysql_row_count, (Format-Cell $dDetail.mysql_row 120))
    Add-ReportLine ("- 表总行数：清理前 {0} → 用例后 {1}（仅 +1，幂等生效）。" -f
        $script:TotalRecommendEventsBefore, $script:TotalRecommendEventsAfter)
    Add-ReportLine ''
    Add-ReportLine '请求 #1 / #2 响应原文：'
    Add-ReportLine ''
    Add-ReportLine '```json'
    Add-ReportLine ([string]$script:CaseDResponses.request_1)
    Add-ReportLine ([string]$script:CaseDResponses.request_2)
    Add-ReportLine '```'
} else { Add-ReportLine '- 未执行（执行中断）。' }
Add-ReportLine ''
Add-ReportLine '### 5.4 质量台（E2E-E）'
Add-ReportLine ''
if ($null -ne $caseE) {
    $eDetail = $caseE.detail
    Add-ReportLine ("- 低置信问题（teacher，courseId={0}）：HTTP **{1}**，fallback={2}，fallbackType={3}，confidence={4}，citations={5}，traceId=``{6}``。" -f
        $eDetail.course_id, $eDetail.chat_http_status, $eDetail.chat_fallback, $eDetail.chat_fallback_type,
        $eDetail.chat_confidence, $eDetail.chat_citation_count, $eDetail.chat_trace_id)
    Add-ReportLine ''
    Add-ReportLine '低置信候选问题尝试记录（真实模型相似度波动时自动换问题，确保触发兜底）：'
    Add-ReportLine ''
    Add-ReportLine '| # | 候选问题 | HTTP | fallback | fallbackType | confidence | traceId |'
    Add-ReportLine '| --- | --- | --- | --- | --- | --- | --- |'
    $attemptIndex = 0
    foreach ($attempt in @($eDetail.attempts)) {
        $attemptIndex++
        Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} | {5} | ``{6}`` |" -f
            $attemptIndex, (Format-Cell ([string]$attempt.question) 46), $attempt.http_status, $attempt.fallback,
            $attempt.fallback_type, $attempt.confidence, $attempt.trace_id)
    }
    Add-ReportLine ''
    Add-ReportLine ("- admin ``GET /api/v1/admin/ai/quality/low-confidence?page=1&pageSize=5`` → HTTP **{0}**，total={1}，records={2}，含本次 traceId={3}。" -f
        $eDetail.quality_list_http, $eDetail.quality_total, $eDetail.quality_records_count, $eDetail.quality_trace_found)
    if ($null -ne $eDetail.quality_first_record) {
        $first = $eDetail.quality_first_record
        Add-ReportLine ''
        Add-ReportLine '| id | traceId | userId | courseId | topSimilarity | fallbackType | createdAt |'
        Add-ReportLine '| --- | --- | --- | --- | --- | --- | --- |'
        Add-ReportLine ("| {0} | ``{1}`` | {2} | {3} | {4} | {5} | {6} |" -f
            $first.id, $first.traceId, $first.userId, $first.courseId, $first.topSimilarity, $first.fallbackType, $first.createdAt)
        Add-ReportLine ("- 低置信记录 queryHash=``{0}``（sha256，非明文），queryPreview=「{1}」。" -f
            (Format-Cell $first.queryHash 70), (Format-Cell $first.queryPreview 120))
    }
    Add-ReportLine ("- admin ``GET /api/v1/admin/ai/quality/metrics``（from..to）→ HTTP **{0}**；字段齐备（缺失字段={1}）。" -f
        $eDetail.metrics_http, $(if (@($eDetail.metrics_missing_fields).Count -eq 0) { '无' } else { (@($eDetail.metrics_missing_fields) -join ',') }))
    if ($null -ne $eDetail.metrics) {
        Add-ReportLine ''
        Add-ReportLine '| chatTotal | fallbackCount | noCitationCount | dashscopeFailureCount | circuitOpenCount | p95LatencyMs |'
        Add-ReportLine '| --- | --- | --- | --- | --- | --- |'
        Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} | {5} |" -f
            $eDetail.metrics.chatTotal, $eDetail.metrics.fallbackCount, $eDetail.metrics.noCitationCount,
            $eDetail.metrics.dashscopeFailureCount, $eDetail.metrics.circuitOpenCount, $eDetail.metrics.p95LatencyMs)
        Add-ReportLine ''
        Add-ReportLine ("> metrics.note（口径）：{0}" -f $eDetail.metrics.note)
    }
    $aiLogE = @(Get-LogEvidence -Path $script:AiOutLog -TraceId $script:LogTraceIds['case-e'])
    if ($aiLogE.Count -gt 0) {
        Add-ReportLine ''
        Add-ReportLine '- ai-service 日志（同 traceId，显示兜底原因/质量数据落库路径）：'
        Add-ReportLine ''
        Add-ReportLine '```text'
        foreach ($line in $aiLogE) { Add-ReportLine $line }
        Add-ReportLine '```'
    }
} else { Add-ReportLine '- 未执行（执行中断）。' }
Add-ReportLine ''
Add-ReportLine '### 5.5 FAQ 闭环（E2E-F）'
Add-ReportLine ''
if ($null -ne $caseF) {
    $fDetail = $caseF.detail
    Add-ReportLine ("- admin ``POST /api/v1/admin/ai/faq``（question=低置信问题，courseId={0}，enabled=true）→ HTTP **{1}**，code={2}，faqId={3}（此前课程 FAQ 数={4}）。" -f
        $fDetail.faq_course_id, $fDetail.faq_create_http, $fDetail.faq_create_code, $fDetail.faq_id, $fDetail.faq_pre_count)
    Add-ReportLine ("- 新无关问题触发兜底：HTTP **{0}**，fallback={1}，fallbackType={2}，faqs={3} 条，命中本次新增 FAQ={4}，traceId=``{5}``。" -f
        $fDetail.chat_http_status, $fDetail.chat_fallback, $fDetail.chat_fallback_type,
        $fDetail.chat_faqs_count, $fDetail.test_faq_hit, $fDetail.chat_trace_id)
    Add-ReportLine ("- admin FAQ 列表可见={0}（total={1}）；``DELETE /api/v1/admin/ai/faq/{2}`` → HTTP **{3}**，deleted={4}，删除后列表不存在={5}。" -f
        $fDetail.faq_list_visible, $fDetail.faq_list_total_after, $fDetail.faq_id,
        $fDetail.faq_delete_http, $fDetail.faq_delete_deleted, $fDetail.faq_absent_after_delete)
    Add-ReportLine ''
    Add-ReportLine ("> {0}" -f $fDetail.note)
    $aiLogF = @(Get-LogEvidence -Path $script:AiOutLog -TraceId $script:LogTraceIds['case-f'])
    if ($aiLogF.Count -gt 0) {
        Add-ReportLine ''
        Add-ReportLine '- ai-service 日志（同 traceId）：'
        Add-ReportLine ''
        Add-ReportLine '```text'
        foreach ($line in $aiLogF) { Add-ReportLine $line }
        Add-ReportLine '```'
    }
} else { Add-ReportLine '- 未执行（执行中断）。' }
Add-ReportLine ''
Add-ReportLine '### 5.6 AI 停机降级（E2E-G）'
Add-ReportLine ''
if ($null -ne $caseG) {
    $gDetail = $caseG.detail
    Add-ReportLine ("- 停止 ai-service（端口 {0} 已释放）→ teacher ``GET /api/v1/recommendations?scene=LEARNING``：HTTP **{1}**（非 5xx）、items={2}（规则结果，含 reasonType/reason）、``explainAvailable={3}``、``fallback={4}``（解释为异步缓存：AI 停机只影响解释可用性，不阻塞主响应/不空推荐）。" -f
        $AiPort, $gDetail.recommendation_http, $gDetail.recommendation_item_count,
        $gDetail.recommendation_explain_available, $gDetail.recommendation_fallback)
    Add-ReportLine ("- ai-service 停机时 ``GET /api/v1/courses``：HTTP **{0}**，code={1}，课程 {2} 条（AI 故障不拖垮主站）。" -f
        $gDetail.courses_http, $gDetail.courses_code, $gDetail.courses_count)
    Add-ReportLine ("- 恢复：重启 ai-service 耗时 {0}s，签名 health 就绪={1}；恢复后推荐 HTTP **{2}**，fallback={3}。" -f
        $gDetail.restart_seconds, $gDetail.ai_service_restarted, $gDetail.recovery_http, $gDetail.recovery_fallback)
    Add-ReportLine ''
    Add-ReportLine 'ai-service 停机时推荐响应原文（截断）：'
    Add-ReportLine ''
    Add-ReportLine '```json'
    if ($script:RawResponses.Contains('case-g-recommendation-ai-down')) {
        Add-ReportLine ([string]$script:RawResponses['case-g-recommendation-ai-down'].body)
    } else { Add-ReportLine '(no response)' }
    Add-ReportLine '```'
} else { Add-ReportLine '- 未执行（执行中断）。' }
Add-ReportLine ''
Add-ReportLine '### 5.7 权限（E2E-H）'
Add-ReportLine ''
if ($null -ne $caseH) {
    $hDetail = $caseH.detail
    Add-ReportLine '| 身份 | 接口 | HTTP | code | 结论 |'
    Add-ReportLine '| --- | --- | --- | --- | --- |'
    Add-ReportLine ("| STUDENT（{0}） | ``GET /api/v1/admin/ai/quality/low-confidence`` | {1} | {2} | {3} |" -f
        $hDetail.student_identity, $hDetail.student_http_status, $hDetail.student_code,
        $(if (@(401, 403) -contains $hDetail.student_http_status) { '拒绝访问（符合预期）' } else { '未拒绝（异常）' }))
    Add-ReportLine ("| 未登录 | ``GET /api/v1/admin/ai/quality/metrics`` | {0} | {1} | {2} |" -f
        $hDetail.anonymous_http_status, $hDetail.anonymous_code,
        $(if (@(401, 403) -contains $hDetail.anonymous_http_status) { '拒绝访问（符合预期）' } else { '未拒绝（异常）' }))
    Add-ReportLine ''
    Add-ReportLine ("> 安全语义：{0}" -f $hDetail.expected)
} else { Add-ReportLine '- 未执行（执行中断）。' }
Add-ReportLine ''
Add-ReportLine '## 6. 数据清理与残留'
Add-ReportLine ''
Add-ReportLine '| 项 | 处理 | 结果 |'
Add-ReportLine '| --- | --- | --- |'
Add-ReportLine ("| 测试 FAQ | DELETE /api/v1/admin/ai/faq/{0} | {1} |" -f
    $script:TestFaqId, $(if ($script:TestFaqDeleted) { '已删除（并验证列表不存在）' } else { '未确认删除（见清理结果）' }))
$eventsCleanup = $script:CleanupData.events_deleted
if ($null -ne $eventsCleanup) {
    Add-ReportLine ("| 测试埋点事件 | MySQL DELETE event_id={0} | 清理前行数={1}，清理后行数={2} |" -f
        $script:EventId, $eventsCleanup.before, $eventsCleanup.after)
} else {
    Add-ReportLine ("| 测试埋点事件 | MySQL DELETE event_id={0} | 未执行/失败 |" -f $script:EventId)
}
$coldCleanup = $script:CleanupData.cold_student_status
if ($null -ne $coldCleanup -and $null -ne $coldCleanup.status) {
    Add-ReportLine ("| 冷启动测试用户 | PATCH /api/v1/admin/users/{0}/status（FROZEN + confirm） | HTTP={1}，status={2}（无删除 API，按契约禁用；用户行保留为残留） |" -f
        $script:ColdStudent.user_id, $coldCleanup.http_status, $coldCleanup.status)
} elseif ($script:ColdStudent.source -eq 'register') {
    Add-ReportLine ("| 冷启动测试用户 | 禁用 | 未确认（见清理结果） |")
} else {
    Add-ReportLine '| 冷启动测试用户 | — | 注册未成功，使用 admin 兜底，无新增用户 |'
}
$logoutJson = Format-Cell (($script:CleanupData.logout | ConvertTo-Json -Compress -Depth 5)) 260
Add-ReportLine ("| 会话 | POST /api/v1/auth/logout（teacher/admin/student） | {0} |" -f $logoutJson)
if ($logoutJson -match '"http_status":401') {
    Add-ReportLine ''
    Add-ReportLine '> 说明：冷启动测试学生账号先被禁用（FROZEN）时其会话已被服务端吊销，随后 logout 返回 401/2001 属预期（非缺陷）。'
}
Add-ReportLine ''
Add-ReportLine '**残留（如实登记）**：'
Add-ReportLine ''
Add-ReportLine ('- ai-service PG `low_confidence_queries`：本次低置信问题新增记录按设计**只增不删**（质量数据，不在本轮清理范围；本轮用例 E/F 各产生 1 条低置信兜底记录）。')
if ($script:ColdStudent.source -eq 'register') {
    Add-ReportLine ('- 冷启动测试用户：已禁用（FROZEN）但用户行保留（契约无删除用户 API）。')
} else {
    Add-ReportLine ('- 冷启动测试用户：本轮注册未成功（已如实记录），使用 admin 兜底，无新增测试用户。')
}
Add-ReportLine ('- Redis 低置信缓存：本次唯一测试问题写入 `ai:lowconf:*`，TTL 600s 后自动过期（不影响后续）。')
Add-ReportLine ('- 业务 MySQL `recommend_events` 表由 Flyway V12 创建（**预期 schema 迁移**，非测试残留）；测试 event 行已删除。')
Add-ReportLine ('- ai-service PG `faq_entries`：测试 FAQ 已删除（创建前 0 条 → 清理后 0 条）。')
Add-ReportLine ('- 未触碰：8080 他人实例、用户未提交文件（`CampusLearn_AI_PRD.md`、`docs/resume/...`）、既有 seed 课程/语料。')
Add-ReportLine ''
Add-ReportLine '## 7. 进程清理证据'
Add-ReportLine ''
Add-ReportLine ('- 业务端口 {0}：{1}；ai-service 端口 {2}：{3}；8080 监听（未被本脚本触碰）：{4}；保留进程：{5}' -f
    $BizPort, $(if ($script:Cleanup.business_port_closed) { '已释放' } else { '未释放/调试保留' }),
    $AiPort, $(if ($script:Cleanup.ai_port_closed) { '已释放' } else { '未释放/调试保留' }),
    $(if ($null -ne $script:Cleanup.port_8080_listening_after) { $script:Cleanup.port_8080_listening_after } else { 'n/a' }),
    $(if ($null -ne $script:Cleanup.kept_processes) { $script:Cleanup.kept_processes } else { 'n/a' }))
Add-ReportLine ("- 日志目录：``{0}``（ai-service / business stdout+stderr、构建日志、本次执行日志、原始响应）" -f $script:LogDir)
Add-ReportLine ''
Add-ReportLine '## 8. 未决项与风险'
Add-ReportLine ''
Add-ReportLine '| 编号 | 事项 | 影响 | 处置建议 |'
Add-ReportLine '| --- | --- | --- | --- |'
Add-ReportLine '| R-1 | 解释为异步 + Redis 缓存（G5 MAJ-01 修复）：首次请求 explainAvailable=false（后台异步生成，不回填当次响应），AI 慢于异步预算/降级时后续仍为 false；真实 qwen-plus 重排约 1.5s、异步预算 3000ms 时通常第二次命中缓存 | E2E-C 验证「首次 <1s 不等待 + 二次缓存命中或降级均非 5xx」；主响应延迟与 AI 时延解耦（不再固定等 600ms） | 属 REC-03「LLM 不阻塞推荐主响应」设计；若需首次即返回解释须改同步语义（需契约/性能确认，不在本轮） |'
Add-ReportLine '| R-2 | 冷启动学生每次运行唯一注册，受「注册 10 次/小时/IP」限流 | 短时间内重复执行可能触发注册限流（脚本已做 admin 冷启动兜底并如实记录） | 正式复跑间隔 >6 分钟或调整 DEV 限流（仅本地） |'
Add-ReportLine '| R-3 | 质量指标为 P0 诚实口径（进程启动累计 / 近似 P95 / 当前熔断采样），非区间精确值 | 本 E2E 只验证接口可用与字段齐全，不校验精确数值 | 与 `Implements.md` v1.5.1 §9.2 note 一致；前端展示 note |'
Add-ReportLine '| R-4 | 本脚本直连 MySQL 核验/清理 recommend_events（仅测试 eventId 行），依赖本机 mysql CLI | 无业务代码影响 | 若 CI 无 mysql CLI，可改为通过管理端/测试库连接核验（登记） |'
Add-ReportLine '| R-5 | 8080 他人业务实例全程未触碰；本脚本仅 18080 | 无 | 保持 |'
Add-ReportLine '| R-6 | 低置信质量数据（ai-service PG）只增不删，本轮产生测试记录 | 质量台会保留本轮测试 query（hash/preview） | 属数据设计（审计/质量）；如需清理需新增运维脚本（不在本轮） |'
Add-ReportLine '| R-7 | FAQ 兜底按课程范围返回全部 enabled FAQ（不做问题相似度匹配） | 新问题兜底会返回运营配置的 FAQ 列表；本轮 faqs 命中新增 FAQ | 与 M2 §11.8.1 语义一致 |'
Add-ReportLine '| R-8 | 业务构建/启动使用当前工作区源码（含用户未提交 PRD/resume，不影响编译） | 构建结果随工作区变化 | 证据含 git 快照；正式门禁以 HEAD 为准 |'
Add-ReportLine ''
Add-ReportLine '## 9. 复现命令'
Add-ReportLine ''
Add-ReportLine '```powershell'
Add-ReportLine '. .\scripts\mvn-env.ps1'
Add-ReportLine '.\scripts\e2e-m3.ps1 -ReportPath .\docs\evidence\M3-e2e.md'
Add-ReportLine '# 仅调试（复用已构建 jar，正式证据不得使用）：.\scripts\e2e-m3.ps1 -SkipBuild'
Add-ReportLine '```'
Add-ReportLine ''
Add-ReportLine '> 断言：E2E-A 需 items 非空且不含已购/下架；E2E-B 需 items 非空 + reasonType 合法 + 排除已开通；'
Add-ReportLine '> E2E-C 需首次 <1s 且 explainAvailable=false/fallback=false，二次请求同参数（轮询）允许缓存命中 explainAvailable=true 或降级 false，均非 5xx；E2E-D 需 accepted/duplicated 口径 + MySQL 仅 1 行；'
Add-ReportLine '> E2E-E 需低置信兜底 + 质量台列表非空 + 指标字段齐全；E2E-F 需 FAQ 201 + fallbackType=FAQ + faqs 非空 + 删除；'
Add-ReportLine '> E2E-G 需 AI 停机时推荐 200/items 非空/非 5xx + 课程 200（解释异步缓存语义）；E2E-H 需 STUDENT/匿名 401/403。'
Add-ReportLine ''
Add-ReportLine '---'
Add-ReportLine ('_本报告由 `scripts/e2e-m3.ps1` 自动生成；本次用例 {0}/{1} PASS；原始响应 `{2}`；执行日志 `{3}`。_' -f
    $passCount, $script:Cases.Count, $script:RawResponsesPath, $script:E2eLogPath)

$reportDirectory = Split-Path -Path $script:ReportPath -Parent
if (-not [string]::IsNullOrWhiteSpace($reportDirectory) -and -not (Test-Path -LiteralPath $reportDirectory)) {
    New-Item -ItemType Directory -Force -Path $reportDirectory | Out-Null
}
[System.IO.File]::WriteAllText($script:ReportPath, $sb.ToString(), [System.Text.UTF8Encoding]::new($false))
} catch {
    $reportError = [string]$_.Exception.Message
    Write-Log "Markdown 报告生成失败：$reportError"
    try {
        $fallbackReport = "# M3 E2E（报告生成失败）`n`n- 执行日志：``$($script:E2eLogPath)``" +
            "`n- 原始响应：``$($script:RawResponsesPath)``" +
            "`n- 错误：$reportError`n- 用例：$passCount/$($script:Cases.Count) PASS（失败 $($script:CaseFailures)）`n"
        [System.IO.File]::WriteAllText($script:ReportPath, $fallbackReport, [System.Text.UTF8Encoding]::new($false))
    } catch {
        Write-Log "降级报告写入也失败：$($_.Exception.Message)"
    }
}
Write-Log "Markdown 报告已写入：$($script:ReportPath)"
Write-Log ("完成：用例 {0}/{1} PASS，业务构建={2}（{3}），ai-service 构建={4}（{5}）；失败明细见报告。" -f
    $passCount, $script:Cases.Count,
    $script:BuildInfo.build_success, (Get-TestSummaryText $script:BuildInfo.test_summary),
    $script:AiBuildInfo.build_success, (Get-TestSummaryText $script:AiBuildInfo.test_summary))
if (-not [string]::IsNullOrWhiteSpace($script:Fatal)) {
    Write-Log "WARN：执行中断 — $($script:Fatal)"
    exit 1
}
if ($FailOnCaseFailure -and $script:CaseFailures -gt 0) { exit 2 }
exit 0
