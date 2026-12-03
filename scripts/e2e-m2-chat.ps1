#requires -Version 7.0
<#
.SYNOPSIS
  M2 T2.14 `/ai` 业务答疑 E2E + 降级演练（真实构建 + 真实 HTTP，不 mock、不跳过测试）。

.DESCRIPTION
  链路（对齐 docs/spec/M2-ai-chat.md AC-M2-08/09、Implements.md §6.1/§11、AGENTS §7）：
    1. dot-source scripts/mvn-env.ps1（JDK21 + .env.local）；
    2. 构建业务 jar：.\mvnw.cmd -pl campuslearn-core clean package（全测试，禁止 skip；记录测试汇总）；
    3. 启动 ai-service（local/8081）与业务单体 jar（local/18080；8080 有他人实例，全程不触碰）；
    4. 登录 teacher_dev（密码来自 DEV_TEACHER_PASSWORD，不打印）；查 GET /api/v1/learning/courses；
       若未开通 course 2，走 mock-pay 购买流程（local profile，D-L-17 允许教师购买）；
    5. 用例（真实 HTTP）：
       E2E-1 正常答疑（courseId=2，P 集问题）→ 200、citations 非空、fallback=false、traceId；
       E2E-2 低置信问题（「今天天气怎么样」）→ 200、fallback=true、citations=[]；
       E2E-3 停止 ai-service 后答疑 → 200、fallback=true、fallbackType=AI_BUSY、hotCourses 非空（非 5xx）；
       E2E-4 ai-service 停机时业务核心接口 GET /api/v1/courses → 200（AI 故障不拖垮主站）；
       E2E-R 恢复演练：重启 ai-service 后答疑恢复 HTTP 200（可用性恢复）；
    6. 输出 docs/evidence/M2-e2e.md（命令、HTTP 状态/关键字段、降级演练、构建测试计数、未决项）；
    7. finally 停止本次启动的业务/ai-service（按 PID），校验端口释放，不触碰 8080。

.PARAMETER SkipBuild
  仅调试用：复用已构建 jar（正式证据必须完整构建）。

.PARAMETER KeepProcesses
  调试用：结束后保留进程；默认清理。

.PARAMETER FailOnCaseFailure
  任一用例失败时以退出码 2 结束（默认 0：完成取证即视为命令成功，用例结果写入报告）。

.NOTES
  只写 docs/evidence/M2-e2e.md 与 $env:TEMP 日志；不打印密码/Token/密钥；不 git commit。
#>
[CmdletBinding()]
param(
    [int]$AiPort = 8081,
    [int]$BizPort = 18080,
    [int]$StartupTimeoutSeconds = 180,
    [int]$HttpTimeoutSeconds = 120,
    [string]$RepoRoot = '',
    [string]$ReportPath = '',
    [switch]$SkipBuild,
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
$script:LogDir = Join-Path $env:TEMP 'm2-e2e'
New-Item -ItemType Directory -Force -Path $script:LogDir | Out-Null
$script:E2eLogPath = Join-Path $script:LogDir ("e2e-$($script:RunStamp).log")
$script:BuildLog = Join-Path $script:LogDir ("build-$($script:RunStamp).log")
$script:AiOutLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).out.log")
$script:AiErrLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).err.log")
$script:AiOutLog2 = Join-Path $script:LogDir ("ai-service-recover-$($script:RunStamp).out.log")
$script:AiErrLog2 = Join-Path $script:LogDir ("ai-service-recover-$($script:RunStamp).err.log")
$script:BizOutLog = Join-Path $script:LogDir ("business-$($script:RunStamp).out.log")
$script:BizErrLog = Join-Path $script:LogDir ("business-$($script:RunStamp).err.log")
$script:RawResponsesPath = Join-Path $script:LogDir ("e2e-responses-$($script:RunStamp).json")
if ([string]::IsNullOrWhiteSpace($ReportPath)) {
    $ReportPath = Join-Path $script:RepoRoot 'docs\evidence\M2-e2e.md'
}
$script:ReportPath = $ReportPath
$script:AiProc = $null
$script:BizProc = $null
$script:AiStartedByScript = $false
$script:BizStartedByScript = $false
$script:AiRecoverProc = $null
$script:Token = ''
$script:Cases = [System.Collections.Generic.List[object]]::new()
$script:RawResponses = [ordered]@{}
$script:CaseFailures = 0
$script:Fatal = ''
$script:BuildInfo = [ordered]@{}
$script:EnvInfo = [ordered]@{}
$script:Entitlement = [ordered]@{}
$script:AiHealth = $null
$script:BizHealth = $null
$script:LoginInfo = $null
$script:AiStartupSeconds = $null
$script:BizStartupSeconds = $null
$script:AiRecoverSeconds = $null
$script:GitSnapshot = [ordered]@{}
$script:Cleanup = [ordered]@{}
$script:AiPortWasFree = $false
$script:BizPortWasFree = $false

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
# 内部签名（仅用于校验 ai-service 健康，Implements.md §2）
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
# 业务公网接口（Bearer Token；不打印密码/Token）
# ---------------------------------------------------------------------------
function Invoke-BizApi {
    <# 返回 { httpStatus; payload; text; latencyMs; error }；不抛业务异常。 #>
    param(
        [Parameter(Mandatory)][ValidateSet('GET', 'POST')][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        [System.Collections.IDictionary]$ExtraHeaders = $null,
        $BodyObject = $null
    )
    $headers = @{ 'Accept-Encoding' = 'identity' }
    if (-not [string]::IsNullOrWhiteSpace($script:Token)) {
        $headers['Authorization'] = "Bearer $($script:Token)"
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
        UserAgent          = 'campuslearn-m2-e2e/1.0'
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

function Save-RawResponse {
    param([string]$Key, $Response)
    if ($null -eq $Response) { $script:RawResponses[$Key] = '(no response)'; return }
    $text = [string]$Response.text
    if ($text.Length -gt 6000) { $text = $text.Substring(0, 6000) + '…(truncated)' }
    $script:RawResponses[$Key] = [ordered]@{ httpStatus = $Response.httpStatus; body = $text }
}

# ---------------------------------------------------------------------------
# 0) 环境预检
# ---------------------------------------------------------------------------
Write-Section '0/8 环境预检'
$mvnEnv = Join-Path $script:RepoRoot 'scripts\mvn-env.ps1'
Assert-E2E (Test-Path -LiteralPath $mvnEnv) "缺少环境脚本：$mvnEnv"
. $mvnEnv | Out-Null
foreach ($name in @('DEV_TEACHER_PASSWORD', 'INTERNAL_SIGN_SECRET', 'DASHSCOPE_API_KEY', 'DB_URL', 'DB_USER', 'DB_PASSWORD', 'REDIS_HOST', 'REDIS_PORT')) {
    $value = [Environment]::GetEnvironmentVariable($name, 'Process')
    Assert-E2E (-not [string]::IsNullOrWhiteSpace($value)) "环境变量 $name 未注入（.env.local）"
}
$javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
Assert-E2E (Test-Path -LiteralPath $javaExe) "未找到 java：$javaExe"
$script:EnvInfo = [ordered]@{
    java_home        = $env:JAVA_HOME
    java_version     = (& $javaExe -version 2>&1 | Select-Object -First 1)
    repo_root        = $script:RepoRoot
    ai_port          = $AiPort
    biz_port         = $BizPort
    teacher_account  = 'teacher_dev'
    password_env     = 'DEV_TEACHER_PASSWORD（已注入，不打印）'
    dashscope_configured = $true
}
Write-Log "JDK21: $env:JAVA_HOME"
Write-Log '环境变量已注入（值不打印）：DEV_TEACHER_PASSWORD、INTERNAL_SIGN_SECRET、DASHSCOPE_API_KEY、DB_*、REDIS_*'
Write-Log ("8080（他人业务实例，本脚本不触碰）: {0}" -f $(if (Test-PortListening -Port 8080) { 'LISTENING' } else { 'CLOSED' }))
$script:AiPortWasFree = -not (Test-PortListening -Port $AiPort)
$script:BizPortWasFree = -not (Test-PortListening -Port $BizPort)
Assert-E2E $script:AiPortWasFree "端口 $AiPort 已被占用；请先停止残留 ai-service（本脚本不会杀未知进程）"
Assert-E2E $script:BizPortWasFree "端口 $BizPort 已被占用；请先停止残留业务实例"
Write-Log "端口预检：ai-service $AiPort=空闲，业务 $BizPort=空闲；中间件 3306/6379/5432 状态：3306=$(if (Test-PortListening -Port 3306) { 'OPEN' } else { 'CLOSED' }) 6379=$(if (Test-PortListening -Port 6379) { 'OPEN' } else { 'CLOSED' }) 5432=$(if (Test-PortListening -Port 5432) { 'OPEN' } else { 'CLOSED' })"
$gitVersion = (& git -C $script:RepoRoot rev-parse --short HEAD 2>&1) | Select-Object -First 1
$gitStatus = @(& git -C $script:RepoRoot status --porcelain 2>&1)
$script:GitSnapshot = [ordered]@{
    head_short = ([string]$gitVersion).Trim()
    status_lines = @($gitStatus | Where-Object { $_ -notmatch '^\s*$' })
}
Write-Log ("git 快照：HEAD={0}，未提交改动 {1} 条（只读快照，不 commit）" -f
    $script:GitSnapshot.head_short, $script:GitSnapshot.status_lines.Count)

# ---------------------------------------------------------------------------
# 1) 构建业务 jar（全测试）
# ---------------------------------------------------------------------------
Write-Section '1/8 构建业务 jar（.\mvnw.cmd -pl campuslearn-core clean package，全测试，禁止 skip）'
$mvnwCmd = Join-Path $script:RepoRoot 'mvnw.cmd'
Assert-E2E (Test-Path -LiteralPath $mvnwCmd) "缺少 mvnw.cmd：$mvnwCmd"
$jarPath = ''
if ($SkipBuild) {
    Write-Log 'SkipBuild：跳过构建（仅调试，正式证据必须完整构建）'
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
            tests   = [int]$last.Groups[1].Value
            failures = [int]$last.Groups[2].Value
            errors  = [int]$last.Groups[3].Value
            skipped = [int]$last.Groups[4].Value
        }
    }
    $buildOk = ($buildExit -eq 0) -and $buildText.Contains('BUILD SUCCESS')
    $jarFile = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'campuslearn-core\target') `
        -Filter 'campuslearn-core-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($null -ne $jarFile) { $jarPath = $jarFile.FullName }
    $script:BuildInfo = [ordered]@{
        skipped = $false
        command = '.\mvnw.cmd -pl campuslearn-core clean package'
        exit_code = $buildExit
        duration_seconds = $buildDuration
        build_success = $buildOk
        test_summary = $testSummary
        jar_path = $jarPath
        jar_size_mb = if ($null -ne $jarFile) { [Math]::Round($jarFile.Length / 1MB, 1) } else { $null }
        jar_built_at = if ($null -ne $jarFile) { $jarFile.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss') } else { $null }
        log = $script:BuildLog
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
# 2) 启动 ai-service（local/8081）
# ---------------------------------------------------------------------------
Write-Section '2/8 启动 ai-service（local profile / 8081）'
$aiJar = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'ai-service\target') `
    -Filter 'ai-service-*.jar' -File -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
Assert-E2E ($null -ne $aiJar) '未找到 ai-service jar（请先构建 ai-service）'
$aiArgLine = '-jar "' + $aiJar.FullName + '" --spring.profiles.active=local --server.port=' + $AiPort
Write-Log "ai-service jar: $($aiJar.FullName)（构建于 $($aiJar.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'))）"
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
        $h = Invoke-SignedGet -Path '/internal/v1/health' -TraceId "e2e-health-$($script:RunStamp)"
        if ($h.httpStatus -eq 200 -and $null -ne $h.payload -and [int]$h.payload.code -eq 0 -and
            [string]$h.payload.data.status -ne 'DOWN') {
            $aiHealthProbe = $h
            $aiReady = $true
            break
        }
    }
    Start-Sleep -Milliseconds 800
}
Assert-E2E $aiReady "ai-service 在 $StartupTimeoutSeconds s 内未就绪（TCP + 签名 /internal/v1/health 未通过）"
$script:AiStartupSeconds = [int]((Get-Date) - $aiStart).TotalSeconds
$script:AiHealth = $aiHealthProbe.payload.data
Write-Log ("ai-service 就绪（{0}s）：签名 health status={1}，postgres={2}，pgvector={3}，redis={4}，dashscope configured={5}" -f
    $script:AiStartupSeconds, $script:AiHealth.status, $script:AiHealth.components.postgres.status,
    $script:AiHealth.components.'postgres.pgvector'.status, $script:AiHealth.components.redis.status,
    $script:AiHealth.components.dashscope.configured)
Assert-E2E ($script:AiHealth.components.dashscope.configured -eq $true) 'DASHSCOPE 未配置，无法验证正常答疑'

# ---------------------------------------------------------------------------
# 3) 启动业务单体（local/18080）
# ---------------------------------------------------------------------------
Write-Section '3/8 启动业务单体（local profile / 18080；不触碰 8080）'
$bizArgLine = '-jar "' + $jarPath + '" --spring.profiles.active=local --server.port=' + $BizPort
Write-Log "启动命令: `"$javaExe`" $bizArgLine"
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
        $probe = Invoke-BizApi -Method GET -Path '/actuator/health'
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
    # 4) 登录 teacher_dev
    # -----------------------------------------------------------------------
    Write-Section '4/8 登录 teacher_dev（密码来自环境变量，不打印）'
    $loginBody = [ordered]@{
        account  = 'teacher_dev'
        password = [Environment]::GetEnvironmentVariable('DEV_TEACHER_PASSWORD', 'Process')
    }
    $login = Invoke-BizApi -Method POST -Path '/api/v1/auth/login' -BodyObject $loginBody
    Save-RawResponse -Key 'login' -Response $login
    Assert-E2E ($login.httpStatus -eq 200 -and $null -ne $login.payload -and [int]$login.payload.code -eq 0) `
        "teacher_dev 登录失败：HTTP=$($login.httpStatus) code=$(if ($null -ne $login.payload) { $login.payload.code } else { 'n/a' }) message=$(if ($null -ne $login.payload) { Format-Cell $login.payload.message 80 } else { '' })"
    $script:Token = [string]$login.payload.data.token
    Assert-E2E (-not [string]::IsNullOrWhiteSpace($script:Token)) '登录响应缺少 token'
    $loginUser = $login.payload.data.user
    $script:LoginInfo = [ordered]@{
        account = 'teacher_dev'
        http_status = $login.httpStatus
        user_id = $loginUser.userId
        role = $loginUser.role
        nickname = $loginUser.nickname
        token_length = $script:Token.Length
        token_masked = '<redacted>'
        trace_id = [string]$login.payload.traceId
    }
    Write-Log ("登录成功：userId={0} role={1} token=<redacted len={2}> traceId={3}" -f
        $loginUser.userId, $loginUser.role, $script:Token.Length, $login.payload.traceId)

    # -----------------------------------------------------------------------
    # 5) 学习档案 / 课程 2 权益（如缺失则 mock-pay 购买）
    # -----------------------------------------------------------------------
    Write-Section '5/8 学习档案检查：GET /api/v1/learning/courses（course 2 权益）'
    $learningBefore = Invoke-BizApi -Method GET -Path '/api/v1/learning/courses?page=1&pageSize=50'
    Save-RawResponse -Key 'learning-before' -Response $learningBefore
    Assert-E2E ($learningBefore.httpStatus -eq 200 -and [int]$learningBefore.payload.code -eq 0) `
        "GET /api/v1/learning/courses 失败：HTTP=$($learningBefore.httpStatus)"
    $learningRecords = @($learningBefore.payload.data.records)
    $hasCourse2 = @($learningRecords | Where-Object { [long]$_.courseId -eq 2 }).Count -gt 0
    $script:Entitlement = [ordered]@{
        check_before_http = $learningBefore.httpStatus
        learning_count_before = $learningRecords.Count
        course2_before = $hasCourse2
        purchase_path = 'none'
        order_id = $null
        order_status = $null
        payment_result = $null
        learning_count_after = $learningRecords.Count
        course2_after = $hasCourse2
        trace_id = [string]$learningBefore.payload.traceId
    }
    Write-Log ("学习档案：共 {0} 门；course2 已开通={1}" -f $learningRecords.Count, $hasCourse2)
    if (-not $hasCourse2) {
        Write-Log 'course 2 未开通 → 走 local mock-pay 购买流程（D-L-17 允许教师购买）'
        $idemKey = [guid]::NewGuid().ToString()
        $createOrder = Invoke-BizApi -Method POST -Path '/api/v1/orders' `
            -ExtraHeaders @{ 'Idempotency-Key' = $idemKey } -BodyObject ([ordered]@{ courseId = 2 })
        Save-RawResponse -Key 'order-create' -Response $createOrder
        $orderId = $null
        if ($createOrder.httpStatus -in @(200, 201) -and [int]$createOrder.payload.code -eq 0) {
            $orderId = [long]$createOrder.payload.data.orderId
            $script:Entitlement.order_status = [string]$createOrder.payload.data.status
            $script:Entitlement.trace_id = [string]$createOrder.payload.traceId
            Write-Log ("创建订单成功：orderId={0} status={1} traceId={2}" -f
                $orderId, $script:Entitlement.order_status, $createOrder.payload.traceId)
        } else {
            # 已存在未完成订单（user+course 唯一约束）时复用（4001 重复）
            Write-Log ("创建订单未成功（HTTP={0} code={1}），尝试复用未完成订单" -f
                $createOrder.httpStatus, $(if ($null -ne $createOrder.payload) { $createOrder.payload.code } else { 'n/a' }))
            $myOrders = Invoke-BizApi -Method GET -Path '/api/v1/orders?page=1&pageSize=20'
            Save-RawResponse -Key 'orders-list' -Response $myOrders
            Assert-E2E ($myOrders.httpStatus -eq 200 -and [int]$myOrders.payload.code -eq 0) '查询我的订单失败'
            $pending = @($myOrders.payload.data.records | Where-Object {
                    [long]$_.courseId -eq 2 -and [string]$_.status -eq 'PENDING_PAYMENT'
                } | Sort-Object { [long]$_.orderId } -Descending | Select-Object -First 1)
            Assert-E2E ($pending.Count -gt 0) 'course 2 既未开通、也无可用未支付订单'
            $orderId = [long]$pending[0].orderId
            $script:Entitlement.order_status = [string]$pending[0].status
            Write-Log "复用未支付订单：orderId=$orderId"
        }
        $script:Entitlement.order_id = $orderId
        $mockPay = Invoke-BizApi -Method POST -Path "/api/v1/orders/$orderId/mock-pay"
        Save-RawResponse -Key 'mock-pay' -Response $mockPay
        Assert-E2E ($mockPay.httpStatus -eq 200 -and [int]$mockPay.payload.code -eq 0) `
            "mock-pay 失败：HTTP=$($mockPay.httpStatus) code=$(if ($null -ne $mockPay.payload) { $mockPay.payload.code } else { 'n/a' })"
        $script:Entitlement.payment_result = [string]$mockPay.payload.data.status
        $script:Entitlement.purchase_path = 'mock-pay'
        Write-Log ("mock-pay 成功：orderId={0} status={1} traceId={2}" -f
            $orderId, $mockPay.payload.data.status, $mockPay.payload.traceId)
        # 支付成功后开通学习（异步兜底：最多等待 15s）
        $deadline = (Get-Date).AddSeconds(15)
        $hasCourse2 = $false
        while ((Get-Date) -lt $deadline) {
            $learningAfter = Invoke-BizApi -Method GET -Path '/api/v1/learning/courses?page=1&pageSize=50'
            if ($learningAfter.httpStatus -eq 200 -and [int]$learningAfter.payload.code -eq 0) {
                $learningRecords = @($learningAfter.payload.data.records)
                $hasCourse2 = @($learningRecords | Where-Object { [long]$_.courseId -eq 2 }).Count -gt 0
                if ($hasCourse2) {
                    Save-RawResponse -Key 'learning-after' -Response $learningAfter
                    $script:Entitlement.learning_count_after = $learningRecords.Count
                    break
                }
            }
            Start-Sleep -Milliseconds 1000
        }
    }
    $script:Entitlement.course2_after = $hasCourse2
    Assert-E2E $hasCourse2 'course 2 学习权益未生效（AI 答疑需要 accessibleCourseIds 包含 course 2）'
    Write-Log ("course 2 学习权益就绪（获取路径={0}，学习档案 {1} 门）" -f
        $script:Entitlement.purchase_path, $script:Entitlement.learning_count_after)

    # -----------------------------------------------------------------------
    # 6) 用例 E2E-1 正常答疑
    # -----------------------------------------------------------------------
    Write-Section '6/8 用例执行（E2E-1 正常 / E2E-2 低置信）'
    $case1Question = '二叉树的层序遍历如何实现？如果需要按层处理，应该怎样改造队列循环？'
    $case1 = Invoke-BizApi -Method POST -Path '/api/v1/ai/chat' -BodyObject ([ordered]@{
            question = $case1Question; courseId = 2
        })
    Save-RawResponse -Key 'case1' -Response $case1
    $case1Trace = if ($null -ne $case1.payload) { [string]$case1.payload.traceId } else { '' }
    $case1Data = if ($null -ne $case1.payload) { $case1.payload.data } else { $null }
    $case1Citations = @()
    if ($null -ne $case1Data) { $case1Citations = @($case1Data.citations) }
    $case1Titles = @($case1Citations | ForEach-Object { [string]$_.title })
    $case1ExpectedTitle = '数据结构与算法（校招强化） · 知识库讲义'
    $case1TitleMatch = @($case1Titles | Where-Object { $_ -ceq $case1ExpectedTitle }).Count -gt 0
    $case1Pass = ($case1.httpStatus -eq 200) -and ($null -ne $case1.payload) -and ([int]$case1.payload.code -eq 0) -and
        ($null -ne $case1Data) -and ([bool]$case1Data.fallback -eq $false) -and ($case1Citations.Count -gt 0) -and
        $case1TitleMatch -and (-not [string]::IsNullOrWhiteSpace($case1Trace))
    $case1Detail = [ordered]@{
        question = $case1Question
        course_id = 2
        http_status = $case1.httpStatus
        fallback = if ($null -ne $case1Data) { $case1Data.fallback } else { $null }
        fallback_type = if ($null -ne $case1Data) { $case1Data.fallbackType } else { $null }
        citation_count = $case1Citations.Count
        citation_titles = $case1Titles
        expected_title_match = $case1TitleMatch
        model = if ($null -ne $case1Data) { $case1Data.model } else { $null }
        confidence = if ($null -ne $case1Data) { $case1Data.confidence } else { $null }
        server_latency_ms = if ($null -ne $case1Data) { $case1Data.latencyMs } else { $null }
        answer_preview = if ($null -ne $case1Data) { Format-Cell ([string]$case1Data.answer) 220 } else { '' }
        trace_id = $case1Trace
    }
    $case1Note = ''
    if (-not $case1Pass) {
        $case1Note = '注意：若 fallback=true 且 fallbackType=NONE 且 ai-service 日志为 cause=MODEL_FAILED，则失败根因在 ai-service 模型调用链（见 docs/evidence/M2-eval-report.md §11），不是业务降级逻辑。'
    }
    Add-CaseResult -Id 'E2E-1' -Name '正常答疑（courseId=2，P 集问题）' `
        -Expected 'HTTP 200 + code=0 + fallback=false + citations 非空 + 至少 1 条 citation.title=数据结构与算法（校招强化） · 知识库讲义 + traceId' `
        -Pass $case1Pass -HttpStatus $case1.httpStatus -Code $(if ($null -ne $case1.payload) { $case1.payload.code } else { $null }) `
        -TraceId $case1Trace -Detail $case1Detail -Note $case1Note -ElapsedMs $case1.latencyMs

    $case2Question = '今天天气怎么样'
    $case2 = Invoke-BizApi -Method POST -Path '/api/v1/ai/chat' -BodyObject ([ordered]@{ question = $case2Question })
    Save-RawResponse -Key 'case2' -Response $case2
    $case2Trace = if ($null -ne $case2.payload) { [string]$case2.payload.traceId } else { '' }
    $case2Data = if ($null -ne $case2.payload) { $case2.payload.data } else { $null }
    $case2Citations = @()
    if ($null -ne $case2Data) { $case2Citations = @($case2Data.citations) }
    $case2FallbackType = if ($null -ne $case2Data) { [string]$case2Data.fallbackType } else { '' }
    $case2Pass = ($case2.httpStatus -eq 200) -and ($null -ne $case2.payload) -and ([int]$case2.payload.code -eq 0) -and
        ($null -ne $case2Data) -and ([bool]$case2Data.fallback -eq $true) -and ($case2Citations.Count -eq 0) -and
        ($case2FallbackType -in @('NONE', 'FAQ'))
    $case2Detail = [ordered]@{
        question = $case2Question
        http_status = $case2.httpStatus
        fallback = if ($null -ne $case2Data) { $case2Data.fallback } else { $null }
        fallback_type = $case2FallbackType
        citation_count = $case2Citations.Count
        answer_preview = if ($null -ne $case2Data) { Format-Cell ([string]$case2Data.answer) 220 } else { '' }
        trace_id = $case2Trace
    }
    Add-CaseResult -Id 'E2E-2' -Name '低置信问题（今天天气怎么样）' `
        -Expected 'HTTP 200 + code=0 + fallback=true + citations=[] + fallbackType∈{NONE,FAQ}' `
        -Pass $case2Pass -HttpStatus $case2.httpStatus -Code $(if ($null -ne $case2.payload) { $case2.payload.code } else { $null }) `
        -TraceId $case2Trace -Detail $case2Detail -Note '' -ElapsedMs $case2.latencyMs

    # -----------------------------------------------------------------------
    # 7) 降级演练：停止 ai-service → E2E-3 / E2E-4 → 恢复
    # -----------------------------------------------------------------------
    Write-Section '7/8 降级演练（停止 ai-service → E2E-3 AI_BUSY / E2E-4 核心接口不受影响 / 恢复）'
    Write-Log "停止 ai-service（pid=$($script:AiProc.Id)，仅本脚本启动的进程）"
    Stop-Process -Id $script:AiProc.Id -Force -ErrorAction SilentlyContinue
    $null = $script:AiProc.WaitForExit(15000)
    Assert-E2E (Wait-PortClosed -Port $AiPort -TimeoutSeconds 20) "ai-service 未在 20s 内停止（端口 $AiPort 仍占用）"
    Write-Log "ai-service 已停止，端口 $AiPort 已释放（8080 未触碰）"

    $case3Question = '缓存穿透和缓存击穿有什么区别？'
    $case3 = Invoke-BizApi -Method POST -Path '/api/v1/ai/chat' -BodyObject ([ordered]@{
            question = $case3Question; courseId = 2
        })
    Save-RawResponse -Key 'case3' -Response $case3
    $case3Trace = if ($null -ne $case3.payload) { [string]$case3.payload.traceId } else { '' }
    $case3Data = if ($null -ne $case3.payload) { $case3.payload.data } else { $null }
    $case3Citations = @()
    if ($null -ne $case3Data) { $case3Citations = @($case3Data.citations) }
    $hotCourses = @()
    if ($null -ne $case3Data -and $null -ne $case3Data.PSObject.Properties['hotCourses']) {
        $hotCourses = @($case3Data.hotCourses)
    }
    $case3FallbackType = if ($null -ne $case3Data) { [string]$case3Data.fallbackType } else { '' }
    $case3Pass = ($case3.httpStatus -eq 200) -and ($null -ne $case3.payload) -and ([int]$case3.payload.code -eq 0) -and
        ($null -ne $case3Data) -and ([bool]$case3Data.fallback -eq $true) -and ($case3FallbackType -eq 'AI_BUSY') -and
        ($case3Citations.Count -eq 0) -and ($hotCourses.Count -gt 0)
    $case3Detail = [ordered]@{
        question = $case3Question
        ai_service_stopped = $true
        http_status = $case3.httpStatus
        fallback = if ($null -ne $case3Data) { $case3Data.fallback } else { $null }
        fallback_type = $case3FallbackType
        citation_count = $case3Citations.Count
        hot_courses_count = $hotCourses.Count
        hot_courses = @($hotCourses | ForEach-Object { [ordered]@{ courseId = $_.courseId; title = $_.title } })
        circuit_state = if ($null -ne $case3Data) { $case3Data.circuitState } else { $null }
        is_5xx = ($case3.httpStatus -ge 500)
        answer_preview = if ($null -ne $case3Data) { Format-Cell ([string]$case3Data.answer) 220 } else { '' }
        trace_id = $case3Trace
    }
    Add-CaseResult -Id 'E2E-3' -Name 'AI 服务停机降级（AI_BUSY）' `
        -Expected 'HTTP 200（非 5xx）+ code=0 + fallback=true + fallbackType=AI_BUSY + citations=[] + hotCourses 非空' `
        -Pass $case3Pass -HttpStatus $case3.httpStatus -Code $(if ($null -ne $case3.payload) { $case3.payload.code } else { $null }) `
        -TraceId $case3Trace -Detail $case3Detail -Note '' -ElapsedMs $case3.latencyMs

    $case4 = Invoke-BizApi -Method GET -Path '/api/v1/courses?page=1&pageSize=5'
    Save-RawResponse -Key 'case4' -Response $case4
    $case4Trace = if ($null -ne $case4.payload) { [string]$case4.payload.traceId } else { '' }
    $case4Records = @()
    if ($null -ne $case4.payload -and $null -ne $case4.payload.data) { $case4Records = @($case4.payload.data.records) }
    $case4Pass = ($case4.httpStatus -eq 200) -and ($null -ne $case4.payload) -and ([int]$case4.payload.code -eq 0) -and
        ($case4Records.Count -gt 0)
    $case4Detail = [ordered]@{
        endpoint = 'GET /api/v1/courses'
        ai_service_stopped = $true
        http_status = $case4.httpStatus
        course_count = $case4Records.Count
        trace_id = $case4Trace
    }
    Add-CaseResult -Id 'E2E-4' -Name 'AI 停机时业务核心接口' `
        -Expected 'HTTP 200 + code=0 + 课程列表非空（AI 故障不拖垮主站）' `
        -Pass $case4Pass -HttpStatus $case4.httpStatus -Code $(if ($null -ne $case4.payload) { $case4.payload.code } else { $null }) `
        -TraceId $case4Trace -Detail $case4Detail -Note '' -ElapsedMs $case4.latencyMs

    # 恢复演练：重启 ai-service，确认答疑链路恢复可调用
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
            $h = Invoke-SignedGet -Path '/internal/v1/health' -TraceId "e2e-recover-health-$($script:RunStamp)"
            if ($h.httpStatus -eq 200 -and $null -ne $h.payload -and [int]$h.payload.code -eq 0 -and
                [string]$h.payload.data.status -ne 'DOWN') {
                $aiReady2 = $true
                break
            }
        }
        Start-Sleep -Milliseconds 800
    }
    $script:AiRecoverSeconds = [int]((Get-Date) - $recoverStart).TotalSeconds
    Assert-E2E $aiReady2 "ai-service 恢复启动失败（$StartupTimeoutSeconds s 内未就绪）"
    Write-Log "ai-service 已恢复（$($script:AiRecoverSeconds)s）"
    $caseR = Invoke-BizApi -Method POST -Path '/api/v1/ai/chat' -BodyObject ([ordered]@{
            question = $case1Question; courseId = 2
        })
    Save-RawResponse -Key 'case-recovery' -Response $caseR
    $caseRTrace = if ($null -ne $caseR.payload) { [string]$caseR.payload.traceId } else { '' }
    $caseRData = if ($null -ne $caseR.payload) { $caseR.payload.data } else { $null }
    $caseRPass = ($caseR.httpStatus -eq 200) -and ($null -ne $caseR.payload) -and ([int]$caseR.payload.code -eq 0)
    $caseRDetail = [ordered]@{
        ai_service_restarted = $true
        restart_seconds = $script:AiRecoverSeconds
        http_status = $caseR.httpStatus
        fallback = if ($null -ne $caseRData) { $caseRData.fallback } else { $null }
        fallback_type = if ($null -ne $caseRData) { $caseRData.fallbackType } else { $null }
        citation_count = if ($null -ne $caseRData) { @($caseRData.citations).Count } else { 0 }
        note = '恢复演练只要求 HTTP 200 可用性恢复；引用是否命中的质量指标见 docs/evidence/M2-eval-report.md'
        trace_id = $caseRTrace
    }
    Add-CaseResult -Id 'E2E-R' -Name '恢复演练（重启 ai-service 后可调用）' `
        -Expected '重启后签名 health 通过 + POST /api/v1/ai/chat 返回 HTTP 200 + code=0（可用性恢复）' `
        -Pass $caseRPass -HttpStatus $caseR.httpStatus -Code $(if ($null -ne $caseR.payload) { $caseR.payload.code } else { $null }) `
        -TraceId $caseRTrace -Detail $caseRDetail -Note '' -ElapsedMs $caseR.latencyMs
} catch {
    $script:Fatal = $_.Exception.Message
    Write-Log "执行中断：$($script:Fatal)"
} finally {
    # -----------------------------------------------------------------------
    # 8) 清理进程（只停本脚本启动的 PID，不触碰 8080）
    # -----------------------------------------------------------------------
    Write-Section '8/8 清理进程并校验端口'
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
            business_port_closed = $bizClosed
            ai_port_closed = $aiClosed
            port_8080_untouched = $true
            port_8080_listening_after = (Test-PortListening -Port 8080)
            kept_processes = $false
        }
        Write-Log ("清理结果：{0}={1}，{2}={3}，8080 监听（未被本脚本触碰）={4}" -f
            $BizPort, $(if ($bizClosed) { 'CLOSED' } else { 'STILL LISTENING' }),
            $AiPort, $(if ($aiClosed) { 'CLOSED' } else { 'STILL LISTENING' }),
            $script:Cleanup.port_8080_listening_after)
    } else {
        $script:Cleanup = [ordered]@{ kept_processes = $true; note = 'KeepProcesses（调试模式）保留进程' }
        Write-Log 'KeepProcesses：保留进程（调试模式，正式证据不得使用）'
    }
}

# ---------------------------------------------------------------------------
# 生成 Markdown 报告
# ---------------------------------------------------------------------------
$durationSeconds = [int]((Get-Date) - $script:RunStart).TotalSeconds
$script:RawResponses['meta'] = [ordered]@{
    generatedAt = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz')
    command = '.\scripts\e2e-m2-chat.ps1'
    note = 'Token/密码/密钥不落报告；响应原文已截断'
}
[System.IO.File]::WriteAllText(
    $script:RawResponsesPath,
    (($script:RawResponses | ConvertTo-Json -Depth 12) + "`n"),
    [System.Text.UTF8Encoding]::new($false))

$sb = [System.Text.StringBuilder]::new()
function Add-ReportLine([string]$Line = '') { [void]$sb.AppendLine($Line) }

Add-ReportLine '# M2 `/ai` 业务答疑 E2E 与降级演练（T2.14）'
Add-ReportLine ''
Add-ReportLine '> 依据：`docs/spec/M2-ai-chat.md`（AC-M2-08/09、降级链路）、`Implements.md` §6.1（公网答疑）、§11（内部签名）、`AGENTS.md` §7（验证命令）。'
Add-ReportLine '> 方式：`scripts/e2e-m2-chat.ps1` **真实构建业务 jar（全测试）+ 真实启动 ai-service/业务单体 + 真实 HTTP**，不 mock、不跳过测试。'
Add-ReportLine ''
Add-ReportLine '## 1. 执行摘要'
Add-ReportLine ''
Add-ReportLine '| 项 | 值 |'
Add-ReportLine '| --- | --- |'
Add-ReportLine ("| 执行时间 | {0} → {1}（总耗时 {2}s） |" -f
    $script:RunStart.ToString('yyyy-MM-dd HH:mm:ss zzz'), (Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz'), $durationSeconds)
Add-ReportLine ("| 构建 | {0}；BUILD SUCCESS={1}；耗时 {2}s |" -f
    $script:BuildInfo.command, $script:BuildInfo.build_success, $script:BuildInfo.duration_seconds)
if ($null -ne $script:BuildInfo.test_summary) {
    Add-ReportLine ("| 测试汇总 | Tests run: {0}，Failures: {1}，Errors: {2}，Skipped: {3} |" -f
        $script:BuildInfo.test_summary.tests, $script:BuildInfo.test_summary.failures,
        $script:BuildInfo.test_summary.errors, $script:BuildInfo.test_summary.skipped)
} else {
    Add-ReportLine '| 测试汇总 | 未解析到（见构建日志） |'
}
Add-ReportLine ("| 业务 jar | `{0}`（{1} MB，构建于 {2}） |" -f
    $script:BuildInfo.jar_path, $script:BuildInfo.jar_size_mb, $script:BuildInfo.jar_built_at)
Add-ReportLine ("| 服务端口 | ai-service {0}（local）+ 业务单体 {1}（local）；**8080 他人实例全程未触碰** |" -f $AiPort, $BizPort)
Add-ReportLine ("| 启动耗时 | ai-service {0}s；业务单体 {1}s |" -f
    $(if ($null -ne $script:AiStartupSeconds) { $script:AiStartupSeconds } else { 'n/a' }),
    $(if ($null -ne $script:BizStartupSeconds) { $script:BizStartupSeconds } else { 'n/a' }))
Add-ReportLine ("| 用例结果 | {0}/{1} PASS（失败 {2}） |" -f
    ($script:Cases.Count - $script:CaseFailures), $script:Cases.Count, $script:CaseFailures)
if (-not [string]::IsNullOrWhiteSpace($script:Fatal)) {
    Add-ReportLine ("| 执行中断 | {0} |" -f (Format-Cell $script:Fatal 200))
}
Add-ReportLine ("| 原始响应/日志 | `{0}`；日志目录 `{1}` |" -f $script:RawResponsesPath, $script:LogDir)
Add-ReportLine ''
Add-ReportLine '## 2. 构建与测试（命令回显摘要）'
Add-ReportLine ''
Add-ReportLine '```powershell'
Add-ReportLine '. .\scripts\mvn-env.ps1'
Add-ReportLine '.\mvnw.cmd -pl campuslearn-core clean package   # 全测试，禁止 -DskipTests'
Add-ReportLine '```'
Add-ReportLine ''
Add-ReportLine '| 项 | 值 |'
Add-ReportLine '| --- | --- |'
Add-ReportLine ("| 命令 | `{0}` |" -f $script:BuildInfo.command)
Add-ReportLine ("| 退出码 | {0} |" -f $script:BuildInfo.exit_code)
Add-ReportLine ("| BUILD SUCCESS | {0} |" -f $script:BuildInfo.build_success)
Add-ReportLine ("| 构建耗时 | {0}s |" -f $script:BuildInfo.duration_seconds)
if ($null -ne $script:BuildInfo.test_summary) {
    Add-ReportLine ("| surefire 汇总 | Tests run: {0}，Failures: {1}，Errors: {2}，Skipped: {3} |" -f
        $script:BuildInfo.test_summary.tests, $script:BuildInfo.test_summary.failures,
        $script:BuildInfo.test_summary.errors, $script:BuildInfo.test_summary.skipped)
}
Add-ReportLine ("| jar | `{0}`（{1} MB，{2}） |" -f
    $script:BuildInfo.jar_path, $script:BuildInfo.jar_size_mb, $script:BuildInfo.jar_built_at)
Add-ReportLine ("| 完整构建日志 | `{0}` |" -f $script:BuildInfo.log)
Add-ReportLine ("| git 快照 | HEAD=`{0}`，未提交改动 {1} 条（未 commit） |" -f
    $script:GitSnapshot.head_short, $script:GitSnapshot.status_lines.Count)
if (@($script:GitSnapshot.status_lines).Count -gt 0) {
    Add-ReportLine ''
    Add-ReportLine '```text'
    foreach ($line in @($script:GitSnapshot.status_lines | Select-Object -First 20)) { Add-ReportLine ([string]$line) }
    Add-ReportLine '```'
}
Add-ReportLine ''
Add-ReportLine '## 3. 启动与前置校验'
Add-ReportLine ''
Add-ReportLine '| 项 | 证据 |'
Add-ReportLine '| --- | --- |'
if ($null -ne $script:AiHealth) {
    Add-ReportLine ("| ai-service 签名 health | status={0}，postgres={1}，pgvector={2}，redis={3}，dashscope configured={4} |" -f
        $script:AiHealth.status, $script:AiHealth.components.postgres.status,
        $script:AiHealth.components.'postgres.pgvector'.status, $script:AiHealth.components.redis.status,
        $script:AiHealth.components.dashscope.configured)
}
if ($null -ne $script:BizHealth) {
    Add-ReportLine ("| 业务单体 /actuator/health | status={0} |" -f $script:BizHealth.status)
}
if ($null -ne $script:LoginInfo) {
    Add-ReportLine ("| 登录 teacher_dev | HTTP {0}，userId={1}，role={2}，token=`<redacted len={3}>`，traceId=`{4}` |" -f
        $script:LoginInfo.http_status, $script:LoginInfo.user_id, $script:LoginInfo.role,
        $script:LoginInfo.token_length, $script:LoginInfo.trace_id)
}
Add-ReportLine ("| course 2 学习权益 | 检查前：已开通={0}（学习档案 {1} 门）；取得路径={2}；检查后：已开通={3} |" -f
    $script:Entitlement.course2_before, $script:Entitlement.learning_count_before,
    $script:Entitlement.purchase_path, $script:Entitlement.course2_after)
if ($script:Entitlement.purchase_path -eq 'mock-pay') {
    Add-ReportLine ("| 购买流程 | `POST /api/v1/orders`（Idempotency-Key）→ orderId={0}；`POST /api/v1/orders/{1}/mock-pay` → status={2}（local profile / D-L-17） |" -f
        $script:Entitlement.order_id, $script:Entitlement.order_id, $script:Entitlement.payment_result)
}
Add-ReportLine ''
Add-ReportLine '## 4. 用例结果'
Add-ReportLine ''
Add-ReportLine '| 用例 | 场景 | 期望 | HTTP | code | 结果 | traceId |'
Add-ReportLine '| --- | --- | --- | --- | --- | --- | --- |'
foreach ($case in $script:Cases) {
    Add-ReportLine ("| {0} | {1} | {2} | {3} | {4} | {5} | `{6}` |" -f
        $case.id, (Format-Cell $case.name 24), (Format-Cell $case.expected 60),
        $case.http_status, $case.code, $(if ($case.pass) { '✅ PASS' } else { '❌ FAIL' }), $case.trace_id)
}
if ($script:Cases.Count -eq 0) { Add-ReportLine '| — | 未执行用例（执行中断，见 §8） | — | — | — | — | — |' }
Add-ReportLine ''
Add-ReportLine '### 4.1 关键字段明细'
Add-ReportLine ''
foreach ($case in $script:Cases) {
    Add-ReportLine ("#### {0} {1} — {2}" -f $case.id, $case.name, $(if ($case.pass) { '✅ PASS' } else { '❌ FAIL' }))
    Add-ReportLine ''
    Add-ReportLine '```json'
    Add-ReportLine (($case.detail | ConvertTo-Json -Depth 8))
    Add-ReportLine '```'
    if (-not [string]::IsNullOrWhiteSpace($case.note)) {
        Add-ReportLine ''
        Add-ReportLine ('> ' + $case.note)
    }
    Add-ReportLine ''
}
Add-ReportLine '## 5. 降级演练（AC-M2-08）'
Add-ReportLine ''
$case3Record = @($script:Cases | Where-Object { $_.id -eq 'E2E-3' } | Select-Object -First 1)
$case4Record = @($script:Cases | Where-Object { $_.id -eq 'E2E-4' } | Select-Object -First 1)
if ($case3Record.Count -gt 0) {
    $c3 = $case3Record[0]
    Add-ReportLine ('1. **停止 ai-service**（PID 由本脚本启动并记录），确认端口 {0} 已释放；' -f $AiPort)
    Add-ReportLine ('2. 调用 `POST /api/v1/ai/chat`：HTTP **{0}**（非 5xx）、`fallback={1}`、`fallbackType={2}`、citations={3}、hotCourses={4} 条、traceId=`{5}`；' -f
        $c3.http_status, $c3.detail.fallback, $c3.detail.fallback_type, $c3.detail.citation_count,
        $c3.detail.hot_courses_count, $c3.trace_id)
    Add-ReportLine ('3. 结论：ai-service 不可达时业务侧拒绝 5xx，按契约返回 AI_BUSY + 热门课程兜底（{0}）。' -f
        $(if ($c3.pass) { '演练通过' } else { '演练未通过，见明细' }))
} else {
    Add-ReportLine '1. 降级演练未执行（执行中断）。'
}
Add-ReportLine ''
if ($case4Record.Count -gt 0) {
    $c4 = $case4Record[0]
    Add-ReportLine ('4. **AI 故障不拖垮主站**：ai-service 停机状态下 `GET /api/v1/courses` → HTTP **{0}**、code={1}、课程 {2} 条（结论：{3}）。' -f
        $c4.http_status, $c4.code, $c4.detail.course_count, $(if ($c4.pass) { '主站核心接口不受 AI 故障影响' } else { '未达成' }))
}
Add-ReportLine ''
Add-ReportLine '### 5.1 降级响应原文（截断，来自真实 HTTP）'
Add-ReportLine ''
foreach ($key in @('case3', 'case4')) {
    if ($script:RawResponses.Contains($key)) {
        Add-ReportLine ("${key}：")
        Add-ReportLine ''
        Add-ReportLine '```json'
        Add-ReportLine ([string]$script:RawResponses[$key].body)
        Add-ReportLine '```'
        Add-ReportLine ''
    }
}
Add-ReportLine '## 6. 恢复演练'
Add-ReportLine ''
$caseRRecord = @($script:Cases | Where-Object { $_.id -eq 'E2E-R' } | Select-Object -First 1)
if ($caseRRecord.Count -gt 0) {
    $cr = $caseRRecord[0]
    Add-ReportLine ('- 重启 ai-service（local/{0}）耗时 {1}s，签名 health 通过；再次调用 `POST /api/v1/ai/chat` → HTTP **{2}**、code={3}、fallback={4}、citations={5}（结论：{6}）。' -f
        $AiPort, $cr.detail.restart_seconds, $cr.http_status, $cr.code, $cr.detail.fallback,
        $cr.detail.citation_count, $(if ($cr.pass) { '可用性恢复' } else { '恢复未达成' }))
    Add-ReportLine '- 说明：恢复演练只验证**可用性恢复**；引用命中质量指标见 `docs/evidence/M2-eval-report.md`。'
} else {
    Add-ReportLine '- 恢复演练未执行（执行中断）。'
}
Add-ReportLine ''
Add-ReportLine '## 7. 原始响应摘要（本次真实 HTTP）'
Add-ReportLine ''
foreach ($key in @('case1', 'case2', 'case-recovery')) {
    if ($script:RawResponses.Contains($key)) {
        Add-ReportLine ("${key}：")
        Add-ReportLine ''
        Add-ReportLine '```json'
        Add-ReportLine ([string]$script:RawResponses[$key].body)
        Add-ReportLine '```'
        Add-ReportLine ''
    }
}
Add-ReportLine '## 8. 未决项与风险'
Add-ReportLine ''
Add-ReportLine '| 编号 | 事项 | 影响 | 处置建议 |'
Add-ReportLine '| --- | --- | --- | --- |'
Add-ReportLine '| R-1 | **ai-service 模型调用链源码级阻塞**（`ChatPromptBuilder` 用通用 `ChatOptions` 传 `maxTokens`，与 `spring-ai-alibaba 1.0.0-M6.1` 的 `DashScopeChatOptions` 属性不兼容 → `NotWritablePropertyException`，检索已命中但未进入模型 HTTP 调用） | E2E-1 引用无法返回（返回 200 + fallback=NONE），T2.14 P 集引用命中率 0%；降级链路（E2E-3/4）不受影响 | 由 ai-service 归属 Agent 修复（ChatPromptBuilder 改用原生 `DashScopeChatOptions.builder().withMaxToken(...)`，或不传 maxTokens / 升级依赖版本需审批），修复后用 `scripts/eval-m2.ps1` 与 `scripts/e2e-m2-chat.ps1` 复跑；根因复现见 `docs/evidence/M2-eval-report.md` §11 |'
Add-ReportLine '| R-2 | E2E-1 期望 citation 非空依赖 R-1 修复 | 当前业务 AI 链路“可用但质量不达标” | 同 R-1 |'
Add-ReportLine '| R-3 | FAQ 库为空（T2.12 未启用） | N 集兜底为 `NONE`（允许），FAQ 关键词暂无法验证 | T2.12 启用 FAQ 后复跑评测 |'
Add-ReportLine '| R-4 | 8080 他人业务实例全程未触碰（本脚本仅 18080） | 无 | 保持 |'
Add-ReportLine '| R-5 | 业务构建使用当前工作区源码（含他人未提交改动） | 构建结果可能随工作区变化 | 证据含 git 快照；复跑前确认工作区状态 |'
Add-ReportLine ''
Add-ReportLine '## 9. 进程清理证据'
Add-ReportLine ''
Add-ReportLine ('- 业务端口 {0}：{1}；ai-service 端口 {2}：{3}；8080 监听（未触碰）：{4}；保留进程：{5}' -f
    $BizPort, $(if ($script:Cleanup.business_port_closed) { '已释放' } else { '未释放/调试保留' }),
    $AiPort, $(if ($script:Cleanup.ai_port_closed) { '已释放' } else { '未释放/调试保留' }),
    $(if ($null -ne $script:Cleanup.port_8080_listening_after) { $script:Cleanup.port_8080_listening_after } else { 'n/a' }),
    $script:Cleanup.kept_processes)
Add-ReportLine ("- 日志目录：`{0}`（ai-service / business stdout+stderr、构建日志、本次执行日志）" -f $script:LogDir)
Add-ReportLine ''
Add-ReportLine '## 10. 复现命令'
Add-ReportLine ''
Add-ReportLine '```powershell'
Add-ReportLine '. .\scripts\mvn-env.ps1'
Add-ReportLine '.\scripts\e2e-m2-chat.ps1'
Add-ReportLine '```'
Add-ReportLine ''
Add-ReportLine '> 断言：E2E-1 需 citations 非空 + fallback=false + citation.title 与 course-2 文档标题全等；E2E-2 需 fallback=true + citations=[]；'
Add-ReportLine '> E2E-3 需 200 + AI_BUSY + hotCourses 非空（非 5xx）；E2E-4 需 ai-service 停机时`GET /api/v1/courses` 仍 200。'
Add-ReportLine ''
Add-ReportLine '---'
Add-ReportLine ('_本报告由 `scripts/e2e-m2-chat.ps1` 自动生成；本次用例 {0}/{1} PASS；原始响应 `{2}`；执行日志 `{3}`。_' -f
    ($script:Cases.Count - $script:CaseFailures), $script:Cases.Count, $script:RawResponsesPath, $script:E2eLogPath)

[System.IO.File]::WriteAllText($script:ReportPath, $sb.ToString(), [System.Text.UTF8Encoding]::new($false))
Write-Log "Markdown 报告已写入：$($script:ReportPath)"
Write-Log ("完成：用例 {0}/{1} PASS，构建={2}，测试={3}；失败明细见报告。" -f
    ($script:Cases.Count - $script:CaseFailures), $script:Cases.Count,
    $script:BuildInfo.build_success,
    $(if ($null -ne $script:BuildInfo.test_summary) { $script:BuildInfo.test_summary.tests } else { 'n/a' }))
if (-not [string]::IsNullOrWhiteSpace($script:Fatal)) {
    Write-Log "WARN：执行中断 — $($script:Fatal)"
    exit 1
}
if ($FailOnCaseFailure -and $script:CaseFailures -gt 0) { exit 2 }
exit 0
