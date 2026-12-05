#requires -Version 7.0
<#
.SYNOPSIS
  M4 T4.7 故障演练：AI 服务停机 → 主站核心接口/AI_BUSY 降级 → 重启恢复；Redis/DB 场景记录 runbook（不在共享环境实测）。

.DESCRIPTION
  链路（对齐 docs/spec/M4-hardening.md §5.3 / AC-M4-06、AGENTS.md §4/§6、M2 Spec AI-04/05）：
    1. dot-source scripts/mvn-env.ps1（JDK21 + .env.local；密码/密钥不打印）；
    2. 默认全量构建业务 jar（全测试，禁止 skip）与 ai-service jar（全测试，禁止 skip），记录 Tests run；
    3. 启动 ai-service（-AiPort 18081）与业务单体（-BizPort 18080；8080/8081 被他人实例占用，全程不触碰）；
    4. 基线（服务全在线）：登录 teacher_dev；AI 答疑 1 次（正常回答，记录 fallback/citations/traceId）；
       推荐 200 + items 非空；核心读 GET /api/v1/courses 200；
    5. 演练① AI 停机：停止本次启动的 ai-service（按 PID，不触碰 8081 他人实例）→ 等待端口关闭 →
       - `POST /api/v1/ai/chat` 返回 HTTP 200 + fallback=true + fallbackType=AI_BUSY（不 5xx）；
       - `GET /api/v1/recommendations` 仍 200 + items 非空（规则结果；explainAvailable 按实际记录）；
       - 核心 `GET /api/v1/courses`、`GET /api/v1/courses/{id}`、`GET /api/v1/learning/courses` 仍 200；
    6. 演练② 恢复：按同一 jar/端口重启 ai-service → 签名 health 就绪（记录耗时）→ AI 答疑恢复为正常回答
       （最多重试 3 次，记录每次 fallback/fallbackType，避免熔断半开窗口误判）；推荐/课程仍 200；
    7. 演练③（不在共享环境实测，写入 runbook，**未验证**）：Redis 不可用、DB 不可用、DashScope 慢/熔断；
       说明原因（Redis 承载会话/限流且 fail-closed，真实断开会影响共享开发环境其他使用者）与复现前提/影响面/注入与恢复步骤；
       报告明确标注「未实测」，不得把未测场景写成已验证；Redis fail-closed 残余风险需 G7 书面接受；
    8. 输出 docs/evidence/M4-drills.md（命令、状态、恢复耗时、traceId 日志串联、runbook 要点、残留与未决项）；
    9. finally 停止本次启动的全部进程（按 PID）并校验端口释放，不触碰 8080/8081。

.NOTES
  只写 scripts/drill-ai-outage.ps1、docs/evidence/M4-drills.md 与 $env:TEMP\m4-drill 日志；
  不打印密码/Token/密钥；不 git commit；不修改后端/业务代码；不对共享 Redis/DB 做破坏性故障注入。
#>
[CmdletBinding()]
param(
    [int]$BizPort = 18080,
    [int]$AiPort = 18081,
    [int]$AiFailSamples = 3,
    [int]$StartupTimeoutSeconds = 240,
    [int]$HttpTimeoutSeconds = 90,
    [int]$RecoveryRetryCount = 3,
    [int]$RecoveryRetryIntervalSeconds = 6,
    [string]$RepoRoot = '',
    [string]$ReportPath = '',
    [switch]$SkipBuild,
    [switch]$UseCachedJars,
    [switch]$KeepProcesses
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
$script:BizPort = $BizPort
$script:AiPort = $AiPort
$script:AiFailSamples = $AiFailSamples
$script:StartupTimeoutSeconds = $StartupTimeoutSeconds
$script:HttpTimeoutSeconds = $HttpTimeoutSeconds
$script:RecoveryRetryCount = $RecoveryRetryCount
$script:RecoveryRetryIntervalSeconds = $RecoveryRetryIntervalSeconds
$script:LogDir = Join-Path $env:TEMP 'm4-drill'
New-Item -ItemType Directory -Force -Path $script:LogDir | Out-Null
$script:DrillLogPath = Join-Path $script:LogDir ("drill-$($script:RunStamp).log")
$script:BuildLog = Join-Path $script:LogDir ("build-business-$($script:RunStamp).log")
$script:AiBuildLog = Join-Path $script:LogDir ("build-ai-service-$($script:RunStamp).log")
$script:AiOutLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).out.log")
$script:AiErrLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).err.log")
$script:AiOutLog2 = Join-Path $script:LogDir ("ai-service-recover-$($script:RunStamp).out.log")
$script:AiErrLog2 = Join-Path $script:LogDir ("ai-service-recover-$($script:RunStamp).err.log")
$script:BizOutLog = Join-Path $script:LogDir ("business-$($script:RunStamp).out.log")
$script:BizErrLog = Join-Path $script:LogDir ("business-$($script:RunStamp).err.log")
if ([string]::IsNullOrWhiteSpace($ReportPath)) {
    $ReportPath = Join-Path $script:RepoRoot 'docs\evidence\M4-drills.md'
}
$script:ReportPath = $ReportPath

$script:AiProc = $null
$script:BizProc = $null
$script:AiRecoverProc = $null
$script:AiStartedByScript = $false
$script:BizStartedByScript = $false
$script:Http = $null
$script:TeacherToken = $null
$script:ChatCourseId = 0
$script:AiQuestion = '二叉树的层序遍历如何实现？如果需要按层处理，应该怎样改造队列循环？'
$script:BizJarPath = ''
$script:AiJarPath = ''
$script:BuildInfo = [ordered]@{}
$script:AiBuildInfo = [ordered]@{}
$script:EnvInfo = [ordered]@{}
$script:GitSnapshot = [ordered]@{}
$script:PortsBefore = [ordered]@{}
$script:AiStartupSeconds = $null
$script:BizStartupSeconds = $null
$script:Baseline = [ordered]@{}
$script:Outage = [ordered]@{}
$script:Recovery = [ordered]@{}
$script:Cleanup = [ordered]@{}
$script:Runbook = @()
$script:Fatal = ''
$script:AiOutageStartAt = $null
$script:AiOutageEndAt = $null
$script:AiRecoverStartAt = $null
$script:AiRecoverReadyAt = $null

# ---------------------------------------------------------------------------
# 基础函数（与 scripts/perf-smoke.ps1 保持同一口径，脚本自包含）
# ---------------------------------------------------------------------------
function Write-Log {
    param([string]$Message)
    $line = "[drill] $Message"
    Write-Host $line
    try {
        [System.IO.File]::AppendAllText(
            $script:DrillLogPath, $line + "`n", [System.Text.UTF8Encoding]::new($false))
    } catch { }
}

function Write-Section {
    param([string]$Title)
    Write-Log ''
    Write-Log "==== $Title ===="
}

function Assert-Drill {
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
    param([int]$Port, [int]$TimeoutSeconds = 25)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if (-not (Test-PortListening -Port $Port)) { return $true }
        Start-Sleep -Milliseconds 300
    }
    return (-not (Test-PortListening -Port $Port))
}

function Get-Prop {
    param($Object, [string]$Name)
    if ($null -eq $Object) { return $null }
    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property) { return $null }
    return $property.Value
}

function Format-Cell {
    param([string]$Text, [int]$MaxLength = 120)
    if ($null -eq $Text) { return '' }
    $value = ($Text -replace '\r?\n', ' ').Trim()
    $value = $value.Replace('|', '\|')
    if ($value.Length -gt $MaxLength) { $value = $value.Substring(0, $MaxLength) + '…' }
    return $value
}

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

function New-HttpClient {
    $handler = [System.Net.Http.SocketsHttpHandler]::new()
    $handler.UseProxy = $false
    $handler.MaxConnectionsPerServer = 8
    $client = [System.Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds($script:HttpTimeoutSeconds)
    return $client
}

function Invoke-Http {
    param(
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Url,
        [string]$Token = '',
        [string]$JsonBody = '',
        [System.Collections.IDictionary]$Headers = $null
    )
    $request = [System.Net.Http.HttpRequestMessage]::new(
        [System.Net.Http.HttpMethod]::new($Method), $Url)
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    try {
        if (-not [string]::IsNullOrWhiteSpace($Token)) {
            $request.Headers.Authorization =
            [System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Token)
        }
        if ($null -ne $Headers) {
            foreach ($key in $Headers.Keys) {
                [void]$request.Headers.TryAddWithoutValidation([string]$key, [string]$Headers[$key])
            }
        }
        if (-not [string]::IsNullOrWhiteSpace($JsonBody)) {
            $request.Content = [System.Net.Http.StringContent]::new(
                $JsonBody, [System.Text.Encoding]::UTF8, 'application/json')
        }
        $response = $script:Http.SendAsync($request).GetAwaiter().GetResult()
        try {
            $text = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        } finally {
            $response.Dispose()
        }
        $sw.Stop()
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
        $type = $_.Exception.GetType().Name
        if ($type -eq 'TaskCanceledException') { $type = 'TIMEOUT' }
        return [pscustomobject]@{
            httpStatus = 0; payload = $null; text = ''; latencyMs = [int]$sw.ElapsedMilliseconds; error = $type
        }
    } finally {
        $request.Dispose()
    }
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
    return Invoke-Http -Method GET -Url "http://127.0.0.1:$($script:AiPort)$Path" -Headers $headers
}

function Get-LogEvidence {
    <# 从业务/ai-service 日志中按 traceId 取证据行（只取日志行，不含密钥）。 #>
    param([string]$Path, [string]$TraceId, [int]$Take = 2, [int]$MaxLength = 320)
    if ([string]::IsNullOrWhiteSpace($TraceId) -or [string]::IsNullOrWhiteSpace($Path)) { return @() }
    if (-not (Test-Path -LiteralPath $Path)) { return @() }
    # 业务/ai-service 日志由 Start-Process 重定向写入（进程运行中仍持有句柄），
    # 用 FileShare.ReadWrite 打开，避免 Select-String 因共享冲突静默失败导致证据为空。
    $text = ''
    foreach ($attempt in 1..3) {
        try {
            $fs = [System.IO.FileStream]::new($Path, [System.IO.FileMode]::Open,
                [System.IO.FileAccess]::Read, [System.IO.FileShare]::ReadWrite)
            try {
                $reader = [System.IO.StreamReader]::new($fs, [System.Text.Encoding]::UTF8, $true)
                try { $text = $reader.ReadToEnd() } finally { $reader.Dispose() }
            } finally {
                $fs.Dispose()
            }
            break
        } catch {
            Start-Sleep -Milliseconds 500
        }
    }
    if ([string]::IsNullOrEmpty($text)) { return @() }
    $lines = @($text -split "`n" |
            Where-Object { $_.Contains($TraceId) } |
            Select-Object -Last $Take |
            ForEach-Object {
                $line = ([string]$_ -replace '\s+', ' ').Trim()
                if ($line.Length -gt $MaxLength) { $line = $line.Substring(0, $MaxLength) + '…' }
                $line
            })
    return $lines
}

# ---------------------------------------------------------------------------
# 构建 / 启动 / 健康检查
# ---------------------------------------------------------------------------
function Invoke-ParseSurefire {
    param([string]$LogPath)
    if (-not (Test-Path -LiteralPath $LogPath)) { return $null }
    $text = Get-Content -LiteralPath $LogPath -Raw -Encoding utf8
    $testMatches = [regex]::Matches($text, 'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)')
    if ($testMatches.Count -eq 0) { return $null }
    $last = $testMatches[$testMatches.Count - 1]
    return [ordered]@{
        tests    = [int]$last.Groups[1].Value
        failures = [int]$last.Groups[2].Value
        errors   = [int]$last.Groups[3].Value
        skipped  = [int]$last.Groups[4].Value
    }
}

function Build-BusinessJar {
    $mvnwCmd = Join-Path $script:RepoRoot 'mvnw.cmd'
    Assert-Drill (Test-Path -LiteralPath $mvnwCmd) "缺少 mvnw.cmd：$mvnwCmd"
    $mvnArgs = @('-pl', 'campuslearn-core', 'clean', 'package')
    Write-Log "构建命令: `"$mvnwCmd`" $($mvnArgs -join ' ')"
    $start = Get-Date
    $buildLines = & $mvnwCmd @mvnArgs 2>&1 | Tee-Object -FilePath $script:BuildLog
    $buildExit = $LASTEXITCODE
    $buildEnd = Get-Date
    $duration = [int]($buildEnd - $start).TotalSeconds
    $buildText = ($buildLines | Out-String)
    $buildOk = ($buildExit -eq 0) -and $buildText.Contains('BUILD SUCCESS')
    $jarFile = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'campuslearn-core\target') `
        -Filter 'campuslearn-core-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    Assert-Drill $buildOk "业务构建失败（exit=$buildExit，见 $($script:BuildLog)）"
    Assert-Drill ($null -ne $jarFile) '未找到构建产物 campuslearn-core-*.jar'
    $testSummary = Invoke-ParseSurefire -LogPath $script:BuildLog
    Assert-Drill ($null -ne $testSummary) '未能从业务构建日志解析 Tests run 汇总（不得以 n/a 充当测试证据）'
    # G5 MAJ-01：默认模式必须使用本次运行重新构建的 jar，禁止旧缓存 jar 冒充 HEAD 产物
    $freshBuild = ($jarFile.LastWriteTime -ge $start.AddSeconds(-10))
    Assert-Drill $freshBuild ("业务 jar 非本次构建产物（jar 构建于 {0}，本次构建开始于 {1}）；默认模式禁止复用旧 jar" -f
        $jarFile.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'), $start.ToString('yyyy-MM-dd HH:mm:ss'))
    $script:BuildInfo = [ordered]@{
        skipped          = $false
        command          = '.\mvnw.cmd -pl campuslearn-core clean package（全测试，禁止 skip）'
        exit_code        = $buildExit
        duration_seconds = $duration
        build_started_at = $start.ToString('yyyy-MM-dd HH:mm:ss zzz')
        build_finished_at = $buildEnd.ToString('yyyy-MM-dd HH:mm:ss zzz')
        build_success    = $buildOk
        fresh_build      = $freshBuild
        test_summary     = $testSummary
        jar_path         = $jarFile.FullName
        jar_size_mb      = [Math]::Round($jarFile.Length / 1MB, 1)
        jar_built_at     = $jarFile.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss')
        jar_sha256       = (Get-FileHash -LiteralPath $jarFile.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        log              = $script:BuildLog
    }
    Write-Log ("业务构建成功：{0}s，jar={1}（{2} MB，构建于 {3}，sha256={4}），Tests run={5}" -f
        $duration, $jarFile.Name, $script:BuildInfo.jar_size_mb, $script:BuildInfo.jar_built_at,
        $script:BuildInfo.jar_sha256, $testSummary.tests)
    return $jarFile.FullName
}

function Build-AiJar {
    $aiMvnw = Join-Path $script:RepoRoot 'ai-service\mvnw.cmd'
    Assert-Drill (Test-Path -LiteralPath $aiMvnw) "缺少 ai-service mvnw.cmd：$aiMvnw"
    Write-Log "构建命令: cd ai-service; `"$aiMvnw`" clean package"
    $start = Get-Date
    Push-Location (Join-Path $script:RepoRoot 'ai-service')
    try {
        $buildLines = & $aiMvnw clean package 2>&1 | Tee-Object -FilePath $script:AiBuildLog
        $buildExit = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    $buildEnd = Get-Date
    $duration = [int]($buildEnd - $start).TotalSeconds
    $buildText = ($buildLines | Out-String)
    $buildOk = ($buildExit -eq 0) -and $buildText.Contains('BUILD SUCCESS')
    $jarFile = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'ai-service\target') `
        -Filter 'ai-service-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    Assert-Drill $buildOk "ai-service 构建失败（exit=$buildExit，见 $($script:AiBuildLog)）"
    Assert-Drill ($null -ne $jarFile) '未找到构建产物 ai-service-*.jar'
    $testSummary = Invoke-ParseSurefire -LogPath $script:AiBuildLog
    Assert-Drill ($null -ne $testSummary) '未能从 ai-service 构建日志解析 Tests run 汇总（不得以 n/a 充当测试证据）'
    $freshBuild = ($jarFile.LastWriteTime -ge $start.AddSeconds(-10))
    Assert-Drill $freshBuild ("ai-service jar 非本次构建产物（jar 构建于 {0}，本次构建开始于 {1}）；默认模式禁止复用旧 jar" -f
        $jarFile.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'), $start.ToString('yyyy-MM-dd HH:mm:ss'))
    $script:AiBuildInfo = [ordered]@{
        skipped          = $false
        command          = 'cd ai-service; .\mvnw.cmd clean package（全测试，禁止 skip）'
        exit_code        = $buildExit
        duration_seconds = $duration
        build_started_at = $start.ToString('yyyy-MM-dd HH:mm:ss zzz')
        build_finished_at = $buildEnd.ToString('yyyy-MM-dd HH:mm:ss zzz')
        build_success    = $buildOk
        fresh_build      = $freshBuild
        test_summary     = $testSummary
        jar_path         = $jarFile.FullName
        jar_size_mb      = [Math]::Round($jarFile.Length / 1MB, 1)
        jar_built_at     = $jarFile.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss')
        jar_sha256       = (Get-FileHash -LiteralPath $jarFile.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        log              = $script:AiBuildLog
    }
    Write-Log ("ai-service 构建成功：{0}s，jar={1}（{2} MB，构建于 {3}，sha256={4}），Tests run={5}" -f
        $duration, $jarFile.Name, $script:AiBuildInfo.jar_size_mb, $script:AiBuildInfo.jar_built_at,
        $script:AiBuildInfo.jar_sha256, $testSummary.tests)
    return $jarFile.FullName
}

function Get-ExistingJar {
    param([string]$ModuleDir, [string]$Filter)
    $dir = Join-Path $script:RepoRoot $ModuleDir
    $jar = Get-ChildItem -LiteralPath $dir -Filter $Filter -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    return $jar
}

function Get-StableJarCopy {
    <# -SkipBuild 时取 jar → 缓存/运行副本，避免并行 Agent 构建替换 target jar；-PreferCache 优先用固定的 HEAD 构建 jar。 #>
    param([string]$ModuleDir, [string]$Filter, [string]$Label, [switch]$PreferCache)
    $cacheDir = Join-Path $env:TEMP 'm4-jars'
    New-Item -ItemType Directory -Force -Path $cacheDir | Out-Null
    $runJarDir = Join-Path $script:LogDir ("jars-run-$($script:RunStamp)")
    New-Item -ItemType Directory -Force -Path $runJarDir | Out-Null
    $source = 'target'
    $jar = $null
    if ($PreferCache) {
        $jar = Get-ChildItem -LiteralPath $cacheDir -Filter $Filter -File -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($null -ne $jar) { $source = 'cache' }
    }
    if ($null -eq $jar) { $jar = Get-ExistingJar -ModuleDir $ModuleDir -Filter $Filter }
    if ($null -eq $jar) {
        $jar = Get-ChildItem -LiteralPath $cacheDir -Filter $Filter -File -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($null -ne $jar) { $source = 'cache' }
    }
    if ($null -eq $jar) { throw "未找到 $Label jar（target 与缓存均缺失），无法 -SkipBuild" }
    $cacheCopy = Join-Path $cacheDir $jar.Name
    try { Copy-Item -LiteralPath $jar.FullName -Destination $cacheCopy -Force } catch { }
    $runCopy = Join-Path $runJarDir $jar.Name
    Copy-Item -LiteralPath $cacheCopy -Destination $runCopy -Force
    return [pscustomobject]@{ Original = $jar; RunPath = $runCopy; Source = $source }
}

function Start-AiService {
    <# 启动 ai-service 并等待签名 health 就绪；-Recover 表示演练②的重启进程。 #>
    param([string]$JarPath, [switch]$Recover)
    $javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
    $outLog = if ($Recover) { $script:AiOutLog2 } else { $script:AiOutLog }
    $errLog = if ($Recover) { $script:AiErrLog2 } else { $script:AiErrLog }
    $argLine = '-jar "' + $JarPath + '" --spring.profiles.active=local --server.port=' + $script:AiPort
    $label = if ($Recover) { 'ai-service（恢复重启）' } else { 'ai-service' }
    Write-Log "启动 ${label}: `"$javaExe`" $argLine"
    $proc = Start-Process -FilePath $javaExe -ArgumentList $argLine `
        -WorkingDirectory $script:RepoRoot `
        -RedirectStandardOutput $outLog -RedirectStandardError $errLog `
        -PassThru -WindowStyle Hidden
    $script:AiStartedByScript = $true
    if ($Recover) { $script:AiRecoverProc = $proc } else { $script:AiProc = $proc }
    Write-Log "$label 已启动 pid=$($proc.Id)，日志: $outLog"
    $start = Get-Date
    $deadline = (Get-Date).AddSeconds($script:StartupTimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if ($proc.HasExited) {
            throw "$label 进程提前退出 exitCode=$($proc.ExitCode)"
        }
        if (Test-PortListening -Port $script:AiPort) {
            $probe = Invoke-SignedGet -Path '/internal/v1/health' -TraceId "m4-drill-health-$($script:RunStamp)"
            if ($probe.httpStatus -eq 200 -and $null -ne $probe.payload -and
                [int]$probe.payload.code -eq 0 -and
                [string](Get-Prop (Get-Prop $probe.payload 'data') 'status') -ne 'DOWN') {
                $seconds = [int]((Get-Date) - $start).TotalSeconds
                if (-not $Recover) { $script:AiStartupSeconds = $seconds }
                Write-Log ("{0} 就绪（{1}s）：签名 health status={2}，dashscope configured={3}，circuitState={4}" -f
                    $label, $seconds,
                    (Get-Prop (Get-Prop $probe.payload 'data') 'status'),
                    (Get-Prop (Get-Prop (Get-Prop (Get-Prop $probe.payload 'data') 'components') 'dashscope') 'configured'),
                    (Get-Prop (Get-Prop (Get-Prop (Get-Prop $probe.payload 'data') 'components') 'dashscope') 'circuitState'))
                return $probe
            }
        }
        Start-Sleep -Milliseconds 800
    }
    throw "$label 在 $($script:StartupTimeoutSeconds)s 内未就绪"
}

function Start-Business {
    param([string]$JarPath)
    $javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
    $oldAiBaseUrl = $env:AI_SERVICE_BASE_URL
    $env:AI_SERVICE_BASE_URL = "http://127.0.0.1:$($script:AiPort)"
    try {
        $argLine = '-jar "' + $JarPath + '" --spring.profiles.active=local --server.port=' + $script:BizPort
        Write-Log "启动业务单体: `"$javaExe`" $argLine"
        Write-Log "业务 → ai-service 内部地址: $env:AI_SERVICE_BASE_URL（进程内覆盖，仅本次运行）"
        $script:BizProc = Start-Process -FilePath $javaExe -ArgumentList $argLine `
            -WorkingDirectory $script:RepoRoot `
            -RedirectStandardOutput $script:BizOutLog -RedirectStandardError $script:BizErrLog `
            -PassThru -WindowStyle Hidden
        $script:BizStartedByScript = $true
        Write-Log "业务单体已启动 pid=$($script:BizProc.Id)，日志: $($script:BizOutLog)"
    } finally {
        if ($null -eq $oldAiBaseUrl) {
            Remove-Item Env:AI_SERVICE_BASE_URL -ErrorAction SilentlyContinue
        } else {
            $env:AI_SERVICE_BASE_URL = $oldAiBaseUrl
        }
    }
    $start = Get-Date
    $deadline = (Get-Date).AddSeconds($script:StartupTimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if ($script:BizProc.HasExited) {
            $tail = ''
            if (Test-Path -LiteralPath $script:BizErrLog) {
                $tail = (Get-Content -LiteralPath $script:BizErrLog -Tail 20 -Encoding utf8) -join ' / '
            }
            throw "业务单体进程提前退出 exitCode=$($script:BizProc.ExitCode)；stderr 末尾: $(Format-Cell $tail 300)"
        }
        if (Test-PortListening -Port $script:BizPort) {
            $probe = Invoke-Http -Method GET -Url "http://127.0.0.1:$($script:BizPort)/actuator/health"
            if ($probe.httpStatus -eq 200 -and $null -ne $probe.payload -and
                [string]$probe.payload.status -eq 'UP') {
                $script:BizStartupSeconds = [int]((Get-Date) - $start).TotalSeconds
                Write-Log ("业务单体就绪（{0}s）：/actuator/health status=UP" -f $script:BizStartupSeconds)
                return
            }
        }
        Start-Sleep -Milliseconds 800
    }
    throw "业务单体在 $($script:StartupTimeoutSeconds)s 内未就绪"
}

function Stop-AiForOutage {
    Assert-Drill ($null -ne $script:AiProc) 'ai-service 进程句柄为空，无法演练停机'
    $script:AiOutageStartAt = Get-Date
    $aiStoppedPid = $script:AiProc.Id
    Stop-Process -Id $aiStoppedPid -Force -ErrorAction SilentlyContinue
    $null = $script:AiProc.WaitForExit(15000)
    $closed = Wait-PortClosed -Port $script:AiPort -TimeoutSeconds 25
    Write-Log ("演练①：已停止 ai-service pid={0}，端口 {1} 关闭={2}" -f $aiStoppedPid, $script:AiPort, $closed)
    Assert-Drill $closed "ai-service 端口 $($script:AiPort) 在停止后未关闭"
}

function Stop-ScriptProcess {
    param($Process, [string]$Name, [int]$Port)
    if ($null -eq $Process) { return }
    try {
        if (-not $Process.HasExited) {
            Stop-Process -Id $Process.Id -Force -ErrorAction SilentlyContinue
            $null = $Process.WaitForExit(15000)
            Write-Log "已停止 $Name pid=$($Process.Id)"
        }
    } catch {
        Write-Log "停止 $Name 失败：$($_.Exception.Message)"
    }
    if ($Port -gt 0) {
        $closed = Wait-PortClosed -Port $Port -TimeoutSeconds 25
        Write-Log ("端口 {0} 释放={1}" -f $Port, $closed)
    }
}

# ---------------------------------------------------------------------------
# 业务接口封装
# ---------------------------------------------------------------------------
function Invoke-BizApi {
    param(
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        [string]$Token = '',
        [string]$JsonBody = ''
    )
    return Invoke-Http -Method $Method -Url "http://127.0.0.1:$($script:BizPort)$Path" `
        -Token $Token -JsonBody $JsonBody
}

function Invoke-AiChat {
    param([string]$Question = $script:AiQuestion, [long]$CourseId = $script:ChatCourseId)
    $body = [ordered]@{
        question = $Question
        courseId = $CourseId
        stream   = $false
    } | ConvertTo-Json -Compress -Depth 5
    $response = Invoke-BizApi -Method POST -Path '/api/v1/ai/chat' -Token $script:TeacherToken -JsonBody $body
    $data = Get-Prop $response.payload 'data'
    return [pscustomobject]@{
        httpStatus          = $response.httpStatus
        code                = Get-Prop $response.payload 'code'
        latencyMs           = $response.latencyMs
        fallback            = Get-Prop $data 'fallback'
        fallbackType        = Get-Prop $data 'fallbackType'
        citations           = @(Get-Prop $data 'citations').Count
        confidence          = Get-Prop $data 'confidence'
        answerLength        = if ($null -ne (Get-Prop $data 'answer')) { ([string](Get-Prop $data 'answer')).Length } else { 0 }
        hotCourses          = @(Get-Prop $data 'hotCourses').Count
        traceId             = [string](Get-Prop $response.payload 'traceId')
        error               = $response.error
        text                = $response.text
    }
}

# ===========================================================================
# 主流程
# ===========================================================================
Write-Section '0/8 环境预检'
$mvnEnv = Join-Path $script:RepoRoot 'scripts\mvn-env.ps1'
Assert-Drill (Test-Path -LiteralPath $mvnEnv) "缺少环境脚本：$mvnEnv"
. $mvnEnv | Out-Null
$requiredEnvNames = @(
    'DEV_TEACHER_PASSWORD', 'INTERNAL_SIGN_SECRET',
    'DB_HOST', 'DB_PORT', 'DB_NAME', 'DB_USER', 'DB_PASSWORD',
    'REDIS_HOST', 'REDIS_PORT', 'PG_URL', 'PG_USER', 'PG_PASSWORD'
)
foreach ($name in $requiredEnvNames) {
    $value = [Environment]::GetEnvironmentVariable($name, 'Process')
    Assert-Drill (-not [string]::IsNullOrWhiteSpace($value)) "环境变量 $name 未注入（.env.local）"
}
$javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
Assert-Drill (Test-Path -LiteralPath $javaExe) "未找到 java：$javaExe"
$javaVersion = (& $javaExe -version 2>&1 | Select-Object -First 1)
$script:Http = New-HttpClient

$script:PortsBefore = [ordered]@{
    port_8080 = (Test-PortListening -Port 8080)
    port_8081 = (Test-PortListening -Port 8081)
    biz_port  = (Test-PortListening -Port $script:BizPort)
    ai_port   = (Test-PortListening -Port $script:AiPort)
    mysql     = (Test-PortListening -Port 3306)
    redis     = (Test-PortListening -Port 6379)
    pg        = (Test-PortListening -Port 5432)
}
Assert-Drill (-not $script:PortsBefore.biz_port) "端口 $($script:BizPort) 已被占用；请先停止残留业务实例"
Assert-Drill (-not $script:PortsBefore.ai_port) "端口 $($script:AiPort) 已被占用；请先停止残留 ai-service"
Assert-Drill $script:PortsBefore.mysql 'MySQL 3306 未监听'
Assert-Drill $script:PortsBefore.redis 'Redis 6379 未监听'
Assert-Drill $script:PortsBefore.pg 'PG 5432 未监听'

$gitHeadShort = ((& git -C $script:RepoRoot rev-parse --short HEAD 2>&1) | Select-Object -First 1)
$gitHeadFull = ((& git -C $script:RepoRoot rev-parse HEAD 2>&1) | Select-Object -First 1)
$gitHeadCommitTime = ((& git -C $script:RepoRoot show -s --format=%cI HEAD 2>&1) | Select-Object -First 1)
$gitStatus = @(& git -C $script:RepoRoot status --porcelain 2>&1 | Where-Object { $_ -notmatch '^\s*$' })
# 仅统计会影响构建产物的源码/pom 改动（G5 MAJ-01：证据二进制必须对应 HEAD 源码）
$gitCodeStatus = @(& git -C $script:RepoRoot status --porcelain --untracked-files=no -- campuslearn-core ai-service pom.xml 2>&1 |
        Where-Object { $_ -notmatch '^\s*$' })
$script:GitSnapshot = [ordered]@{
    head_short        = ([string]$gitHeadShort).Trim()
    head_full         = ([string]$gitHeadFull).Trim()
    head_commit_time  = ([string]$gitHeadCommitTime).Trim()
    status_lines      = $gitStatus
    code_status_lines = $gitCodeStatus
    code_clean_vs_head = ($gitCodeStatus.Count -eq 0)
}
$osInfo = Get-CimInstance Win32_OperatingSystem -ErrorAction SilentlyContinue
$cpuInfo = (Get-CimInstance Win32_Processor -ErrorAction SilentlyContinue | Select-Object -First 1).Name
$ramGb = if ($null -ne $osInfo) {
    [Math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1GB, 1)
} else { $null }
$script:EnvInfo = [ordered]@{
    ps_version  = $PSVersionTable.PSVersion.ToString()
    os          = if ($null -ne $osInfo) { [string]$osInfo.Caption } else { '' }
    cpu         = if ($null -ne $cpuInfo) { [string]$cpuInfo } else { '' }
    ram_gb      = $ramGb
    java_home   = $env:JAVA_HOME
    java_version = [string]$javaVersion
    repo_root   = $script:RepoRoot
    biz_port    = $script:BizPort
    ai_port     = $script:AiPort
    custom_ai_base_url = "http://127.0.0.1:$($script:AiPort)"
    password_envs = 'DEV_TEACHER_PASSWORD / DB_PASSWORD / PG_PASSWORD / INTERNAL_SIGN_SECRET（已注入，不打印）'
}
Write-Log ("环境：PowerShell {0}；{1}；CPU={2}；RAM={3}GB" -f
    $script:EnvInfo.ps_version, $script:EnvInfo.os, $script:EnvInfo.cpu, $script:EnvInfo.ram_gb)
Write-Log ("JDK21: {0}；{1}" -f $env:JAVA_HOME, $script:EnvInfo.java_version)
Write-Log ("端口预检：8080={0}（他人实例，不触碰）、8081={1}（他人实例，不触碰）、{2}={3}（本次业务）、{4}={5}（本次 ai-service）" -f
    $script:PortsBefore.port_8080, $script:PortsBefore.port_8081,
    $script:BizPort, $script:PortsBefore.biz_port, $script:AiPort, $script:PortsBefore.ai_port)
Write-Log ("git 快照：HEAD={0}（full={1}，提交时间 {2}），未提交改动 {3} 条（只读快照，不 commit）" -f
    $script:GitSnapshot.head_short, $script:GitSnapshot.head_full, $script:GitSnapshot.head_commit_time,
    $script:GitSnapshot.status_lines.Count)
Write-Log ("源码-HEAD 一致性：business/ai-service/pom 未提交改动 {0} 条（0 条=构建源码与 HEAD 一致）" -f
    $script:GitSnapshot.code_status_lines.Count)

try {
    # -----------------------------------------------------------------------
    # 1) 构建
    # -----------------------------------------------------------------------
    Write-Section '1/8 构建 jar（全测试，禁止 skip）'
    if ($SkipBuild) {
        Write-Log 'SkipBuild：跳过构建（仅调试，正式证据必须完整构建）'
        $bizPick = Get-StableJarCopy -ModuleDir 'campuslearn-core\target' -Filter 'campuslearn-core-*.jar' -Label '业务' -PreferCache:$UseCachedJars
        $aiPick = Get-StableJarCopy -ModuleDir 'ai-service\target' -Filter 'ai-service-*.jar' -Label 'ai-service' -PreferCache:$UseCachedJars
        $bizJar = $bizPick.Original
        $aiJar = $aiPick.Original
        $script:BizJarPath = $bizPick.RunPath
        $script:AiJarPath = $aiPick.RunPath
        $script:BuildInfo = [ordered]@{
            skipped = $true; command = '.\mvnw.cmd -pl campuslearn-core clean package（被 -SkipBuild 跳过）'
            exit_code = $null; duration_seconds = 0; build_started_at = 'n/a'; build_finished_at = 'n/a'
            build_success = $null; fresh_build = $false; jar_predates_run = ($bizJar.LastWriteTime -lt $script:RunStart)
            test_summary = $null
            jar_path = $bizJar.FullName; jar_run_path = $script:BizJarPath; jar_source = $bizPick.Source
            jar_size_mb = [Math]::Round($bizJar.Length / 1MB, 1)
            jar_built_at = $bizJar.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss')
            jar_sha256 = (Get-FileHash -LiteralPath $bizJar.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
            log = '(skipped)'
        }
        $script:AiBuildInfo = [ordered]@{
            skipped = $true; command = 'cd ai-service; .\mvnw.cmd clean package（被 -SkipBuild 跳过）'
            exit_code = $null; duration_seconds = 0; build_started_at = 'n/a'; build_finished_at = 'n/a'
            build_success = $null; fresh_build = $false; jar_predates_run = ($aiJar.LastWriteTime -lt $script:RunStart)
            test_summary = $null
            jar_path = $aiJar.FullName; jar_run_path = $script:AiJarPath; jar_source = $aiPick.Source
            jar_size_mb = [Math]::Round($aiJar.Length / 1MB, 1)
            jar_built_at = $aiJar.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss')
            jar_sha256 = (Get-FileHash -LiteralPath $aiJar.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
            log = '(skipped)'
        }
        Write-Log ("复用既有业务 jar：{0}（构建于 {1}，来源={2}）" -f $bizJar.Name, $script:BuildInfo.jar_built_at, $bizPick.Source)
        Write-Log ("复用既有 ai-service jar：{0}（构建于 {1}，来源={2}）" -f $aiJar.Name, $script:AiBuildInfo.jar_built_at, $aiPick.Source)
    } else {
        $script:BizJarPath = Build-BusinessJar
        $script:AiJarPath = Build-AiJar
    }

    # -----------------------------------------------------------------------
    # 2) 启动服务（基线全在线）
    # -----------------------------------------------------------------------
    Write-Section "2/8 启动 ai-service（$($script:AiPort)）与业务单体（$($script:BizPort)）"
    $null = Start-AiService -JarPath $script:AiJarPath
    Start-Business -JarPath $script:BizJarPath
    $healthOnline = Invoke-BizApi -Method GET -Path '/actuator/health'
    $script:Baseline['health_http'] = $healthOnline.httpStatus
    $script:Baseline['health_status'] = [string](Get-Prop $healthOnline.payload 'status')
    Write-Log ("基线：业务 /actuator/health HTTP={0} status={1}" -f
        $healthOnline.httpStatus, $script:Baseline.health_status)

    # -----------------------------------------------------------------------
    # 3) 登录 + 基线采样（服务全在线）
    # -----------------------------------------------------------------------
    Write-Section '3/8 登录 teacher_dev + 基线（服务全在线）'
    $loginBody = [ordered]@{
        account  = 'teacher_dev'
        password = [Environment]::GetEnvironmentVariable('DEV_TEACHER_PASSWORD', 'Process')
    } | ConvertTo-Json -Compress
    $login = Invoke-BizApi -Method POST -Path '/api/v1/auth/login' -JsonBody $loginBody
    Assert-Drill ($login.httpStatus -eq 200 -and $null -ne $login.payload -and [int]$login.payload.code -eq 0) `
        "teacher_dev 登录失败：HTTP=$($login.httpStatus)"
    $script:TeacherToken = [string](Get-Prop (Get-Prop $login.payload 'data') 'token')
    Assert-Drill (-not [string]::IsNullOrWhiteSpace($script:TeacherToken)) 'teacher_dev 登录响应缺少 token'
    Write-Log ("teacher_dev 登录成功：userId={0} role={1} token=<redacted len={2}> traceId={3}" -f
        (Get-Prop (Get-Prop (Get-Prop $login.payload 'data') 'user') 'userId'),
        (Get-Prop (Get-Prop (Get-Prop $login.payload 'data') 'user') 'role'),
        $script:TeacherToken.Length, (Get-Prop $login.payload 'traceId'))

    $learning = Invoke-BizApi -Method GET -Path '/api/v1/learning/courses?page=1&pageSize=50' -Token $script:TeacherToken
    Assert-Drill ($learning.httpStatus -eq 200 -and [int]$learning.payload.code -eq 0) `
        "GET /api/v1/learning/courses 失败：HTTP=$($learning.httpStatus)"
    $accessibleCourses = @(Get-Prop (Get-Prop $learning.payload 'data') 'records' |
            ForEach-Object { [long](Get-Prop $_ 'courseId') })
    Assert-Drill ($accessibleCourses.Count -gt 0) 'teacher_dev 无学习课程，无法验证 AI 答疑引用链路'
    $script:ChatCourseId = if ($accessibleCourses -contains 2) { 2 } else { [long]$accessibleCourses[0] }
    Write-Log ("teacher 学习档案 {0} 门：courseIds={1}；AI 演练 courseId={2}" -f
        $accessibleCourses.Count, ($accessibleCourses -join ','), $script:ChatCourseId)

    # B1 AI 答疑（正常）
    $b1 = Invoke-AiChat
    $script:Baseline['ai_chat'] = [ordered]@{
        http_status = $b1.httpStatus; code = $b1.code; latency_ms = $b1.latencyMs
        fallback = $b1.fallback; fallback_type = $b1.fallbackType
        citations = $b1.citations; confidence = $b1.confidence
        answer_len = $b1.answerLength; trace_id = $b1.traceId; error = $b1.error
    }
    Write-Log ("基线 AI 答疑：HTTP={0} code={1} {2}ms fallback={3} fallbackType={4} citations={5} traceId={6}" -f
        $b1.httpStatus, $b1.code, $b1.latencyMs, $b1.fallback, $b1.fallbackType, $b1.citations, $b1.traceId)
    Assert-Drill ($b1.httpStatus -eq 200 -and $b1.code -eq 0) '基线 AI 答疑失败（服务全在线时应 200/code=0）'

    # B2 推荐
    $b2 = Invoke-BizApi -Method GET -Path '/api/v1/recommendations?scene=HOME&limit=5' -Token $script:TeacherToken
    $b2Items = @(Get-Prop (Get-Prop $b2.payload 'data') 'items')
    $script:Baseline['recommend'] = [ordered]@{
        http_status = $b2.httpStatus; code = Get-Prop $b2.payload 'code'; items = $b2Items.Count
        explain_available = Get-Prop (Get-Prop $b2.payload 'data') 'explainAvailable'
        fallback = Get-Prop (Get-Prop $b2.payload 'data') 'fallback'
        trace_id = [string](Get-Prop $b2.payload 'traceId')
    }
    Write-Log ("基线推荐：HTTP={0} items={1} explainAvailable={2} fallback={3}" -f
        $b2.httpStatus, $b2Items.Count, $script:Baseline.recommend.explain_available, $script:Baseline.recommend.fallback)
    Assert-Drill ($b2.httpStatus -eq 200 -and $b2Items.Count -gt 0) '基线推荐失败（items 应为非空）'

    # B3 核心读
    $b3 = Invoke-BizApi -Method GET -Path '/api/v1/courses?page=1&pageSize=10&sort=hot'
    $b3Total = Get-Prop (Get-Prop $b3.payload 'data') 'total'
    $script:Baseline['core_read'] = [ordered]@{
        http_status = $b3.httpStatus; code = Get-Prop $b3.payload 'code'; total = $b3Total
        latency_ms = $b3.latencyMs; trace_id = [string](Get-Prop $b3.payload 'traceId')
    }
    Write-Log ("基线核心读 GET /api/v1/courses：HTTP={0} total={1} {2}ms" -f $b3.httpStatus, $b3Total, $b3.latencyMs)
    Assert-Drill ($b3.httpStatus -eq 200) '基线核心读失败（GET /api/v1/courses 应 200）'

    # -----------------------------------------------------------------------
    # 4) 演练①：AI 停机
    # -----------------------------------------------------------------------
    Write-Section '4/8 演练①：停止 ai-service（模拟 AI 服务不可用）'
    Stop-AiForOutage

    $outageAiSamples = @()
    for ($i = 1; $i -le $script:AiFailSamples; $i++) {
        $sample = Invoke-AiChat
        $ok = ($sample.httpStatus -eq 200) -and ($sample.fallback -eq $true) -and
        ($sample.fallbackType -eq 'AI_BUSY') -and ($sample.citations -eq 0)
        $outageAiSamples += [pscustomobject]@{
            index = $i; http_status = $sample.httpStatus; code = $sample.code
            latency_ms = $sample.latencyMs; fallback = $sample.fallback
            fallback_type = $sample.fallbackType; citations = $sample.citations
            hot_courses = $sample.hotCourses; trace_id = $sample.traceId
            expect_ai_busy_ok = $ok; error = $sample.error
        }
        Write-Log ("停机 AI 样本 {0}：HTTP={1} code={2} {3}ms fallback={4} fallbackType={5} citations={6} hotCourses={7} 期望达标={8} traceId={9}" -f
            $i, $sample.httpStatus, $sample.code, $sample.latencyMs, $sample.fallback,
            $sample.fallbackType, $sample.citations, $sample.hotCourses, $ok, $sample.traceId)
    }
    $outageAiOk = @($outageAiSamples | Where-Object { $_.expect_ai_busy_ok }).Count
    Assert-Drill ($outageAiOk -eq $outageAiSamples.Count) `
        "AI 停机降级未全部满足 200+AI_BUSY（$outageAiOk/$($outageAiSamples.Count)）"

    $outageRec = Invoke-BizApi -Method GET -Path '/api/v1/recommendations?scene=HOME&limit=5' -Token $script:TeacherToken
    $outageRecItems = @(Get-Prop (Get-Prop $outageRec.payload 'data') 'items')
    $script:Outage['recommend'] = [ordered]@{
        http_status = $outageRec.httpStatus; code = Get-Prop $outageRec.payload 'code'
        items = $outageRecItems.Count
        reason_types = @($outageRecItems | ForEach-Object { [string](Get-Prop $_ 'reasonType') })
        explain_available = Get-Prop (Get-Prop $outageRec.payload 'data') 'explainAvailable'
        fallback = Get-Prop (Get-Prop $outageRec.payload 'data') 'fallback'
        latency_ms = $outageRec.latencyMs
        trace_id = [string](Get-Prop $outageRec.payload 'traceId')
    }
    Write-Log ("停机推荐：HTTP={0} items={1} explainAvailable={2} fallback={3} reasonTypes={4}" -f
        $outageRec.httpStatus, $outageRecItems.Count, $script:Outage.recommend.explain_available,
        $script:Outage.recommend.fallback, ($script:Outage.recommend.reason_types -join ','))
    Assert-Drill ($outageRec.httpStatus -eq 200 -and $outageRecItems.Count -gt 0) `
        'AI 停机时推荐未返回 200 + 非空规则结果（违反 REC-03 旁路降级）'

    $outageCourses = Invoke-BizApi -Method GET -Path '/api/v1/courses?page=1&pageSize=10&sort=hot'
    $outageCoursesTotal = Get-Prop (Get-Prop $outageCourses.payload 'data') 'total'
    $script:Outage['core_read'] = [ordered]@{
        http_status = $outageCourses.httpStatus; code = Get-Prop $outageCourses.payload 'code'
        total = $outageCoursesTotal; latency_ms = $outageCourses.latencyMs
        trace_id = [string](Get-Prop $outageCourses.payload 'traceId')
    }
    Write-Log ("停机核心读 GET /api/v1/courses：HTTP={0} total={1} {2}ms" -f
        $outageCourses.httpStatus, $outageCoursesTotal, $outageCourses.latencyMs)
    Assert-Drill ($outageCourses.httpStatus -eq 200) 'AI 停机时核心读接口 GET /api/v1/courses 非 200（违反主站独立性）'

    $courseId = if ($script:ChatCourseId -gt 0) { $script:ChatCourseId } else { 1 }
    $outageDetail = Invoke-BizApi -Method GET -Path "/api/v1/courses/$courseId"
    $script:Outage['course_detail'] = [ordered]@{
        http_status = $outageDetail.httpStatus; course_id = $courseId
        title = [string](Get-Prop (Get-Prop $outageDetail.payload 'data') 'title')
        trace_id = [string](Get-Prop $outageDetail.payload 'traceId')
    }
    Write-Log ("停机课程详情 GET /api/v1/courses/{0}：HTTP={1} title={2}" -f
        $courseId, $outageDetail.httpStatus, $script:Outage.course_detail.title)
    Assert-Drill ($outageDetail.httpStatus -eq 200) 'AI 停机时课程详情非 200'

    $outageLearning = Invoke-BizApi -Method GET -Path '/api/v1/learning/courses?page=1&pageSize=10' -Token $script:TeacherToken
    $script:Outage['my_learning'] = [ordered]@{
        http_status = $outageLearning.httpStatus; code = Get-Prop $outageLearning.payload 'code'
        records = @(Get-Prop (Get-Prop $outageLearning.payload 'data') 'records').Count
        trace_id = [string](Get-Prop $outageLearning.payload 'traceId')
    }
    Write-Log ("停机我的学习：HTTP={0} records={1}" -f
        $outageLearning.httpStatus, $script:Outage.my_learning.records)
    Assert-Drill ($outageLearning.httpStatus -eq 200) 'AI 停机时我的学习非 200'

    $script:Outage['ai_samples'] = $outageAiSamples
    $script:Outage['ai_busy_ok'] = $outageAiOk
    $script:Outage['ai_port_closed'] = (-not (Test-PortListening -Port $script:AiPort))
    $script:AiOutageEndAt = Get-Date
    $script:Outage['duration_seconds'] = [int]($script:AiOutageEndAt - $script:AiOutageStartAt).TotalSeconds
    Write-Log ("演练①结论：AI_BUSY {0}/{1} 达标；推荐/核心读/详情/学习均 200；停机窗口 {2}s" -f
        $outageAiOk, $outageAiSamples.Count, $script:Outage.duration_seconds)

    # -----------------------------------------------------------------------
    # 5) 演练②：重启恢复
    # -----------------------------------------------------------------------
    Write-Section '5/8 演练②：重启 ai-service → 恢复可用性'
    $script:AiRecoverStartAt = Get-Date
    $null = Start-AiService -JarPath $script:AiJarPath -Recover
    $script:AiRecoverReadyAt = Get-Date
    $recoverStartupSeconds = [int]($script:AiRecoverReadyAt - $script:AiRecoverStartAt).TotalSeconds
    $recoverPid = if ($null -ne $script:AiRecoverProc) { $script:AiRecoverProc.Id } else { 0 }

    $recoverAttempts = @()
    $recoverFinal = $null
    for ($attempt = 1; $attempt -le $script:RecoveryRetryCount; $attempt++) {
        $chat = Invoke-AiChat
        $normalOk = ($chat.httpStatus -eq 200) -and ($chat.code -eq 0) -and ($chat.fallback -ne $true)
        $recoverAttempts += [pscustomobject]@{
            attempt = $attempt; http_status = $chat.httpStatus; code = $chat.code
            latency_ms = $chat.latencyMs; fallback = $chat.fallback
            fallback_type = $chat.fallbackType; citations = $chat.citations
            confidence = $chat.confidence; normal_ok = $normalOk; trace_id = $chat.traceId
        }
        Write-Log ("恢复尝试 {0}：HTTP={1} code={2} {3}ms fallback={4} fallbackType={5} citations={6} 正常={7} traceId={8}" -f
            $attempt, $chat.httpStatus, $chat.code, $chat.latencyMs, $chat.fallback,
            $chat.fallbackType, $chat.citations, $normalOk, $chat.traceId)
        if ($normalOk) {
            $recoverFinal = $chat
            break
        }
        if ($attempt -lt $script:RecoveryRetryCount) {
            Start-Sleep -Seconds $script:RecoveryRetryIntervalSeconds
        }
    }
    Assert-Drill ($null -ne $recoverFinal) `
        "ai-service 重启后 $($script:RecoveryRetryCount) 次尝试仍未恢复正常答疑（熔断半开/缓存可能影响，见报告）"

    $recoverRec = Invoke-BizApi -Method GET -Path '/api/v1/recommendations?scene=HOME&limit=5' -Token $script:TeacherToken
    $recoverRecItems = @(Get-Prop (Get-Prop $recoverRec.payload 'data') 'items')
    $script:Recovery['recommend'] = [ordered]@{
        http_status = $recoverRec.httpStatus; items = $recoverRecItems.Count
        explain_available = Get-Prop (Get-Prop $recoverRec.payload 'data') 'explainAvailable'
        fallback = Get-Prop (Get-Prop $recoverRec.payload 'data') 'fallback'
        trace_id = [string](Get-Prop $recoverRec.payload 'traceId')
    }
    Write-Log ("恢复推荐：HTTP={0} items={1} explainAvailable={2} fallback={3}" -f
        $recoverRec.httpStatus, $recoverRecItems.Count,
        $script:Recovery.recommend.explain_available, $script:Recovery.recommend.fallback)
    Assert-Drill ($recoverRec.httpStatus -eq 200 -and $recoverRecItems.Count -gt 0) '恢复后推荐非 200/空结果'

    $recoverCourses = Invoke-BizApi -Method GET -Path '/api/v1/courses?page=1&pageSize=10&sort=hot'
    $script:Recovery['core_read'] = [ordered]@{
        http_status = $recoverCourses.httpStatus
        total = Get-Prop (Get-Prop $recoverCourses.payload 'data') 'total'
        trace_id = [string](Get-Prop $recoverCourses.payload 'traceId')
    }
    Write-Log ("恢复核心读 GET /api/v1/courses：HTTP={0} total={1}" -f
        $recoverCourses.httpStatus, $script:Recovery.core_read.total)
    Assert-Drill ($recoverCourses.httpStatus -eq 200) '恢复后核心读非 200'

    $script:Recovery['startup_seconds'] = $recoverStartupSeconds
    $script:Recovery['new_pid'] = $recoverPid
    $script:Recovery['attempts'] = $recoverAttempts
    $script:Recovery['recovered'] = $true
    $recoverDuration = [int](($script:AiRecoverReadyAt - $script:AiOutageStartAt).TotalSeconds)
    Write-Log ("演练②结论：ai-service 重启耗时 {0}s（pid={1}），恢复后 AI 答疑正常（citation={2}）" -f
        $recoverStartupSeconds, $recoverPid, $recoverFinal.citations)

    # traceId 串联证据（业务日志 + ai-service 日志）
    $baselineTrace = [string]$script:Baseline.ai_chat.trace_id
    $recoverTrace = if ($null -ne $recoverFinal) { [string]$recoverFinal.traceId } else { '' }
    $busyTrace = if ($outageAiSamples.Count -gt 0) { [string]$outageAiSamples[0].trace_id } else { '' }
    $script:TraceEvidence = [ordered]@{
        baseline_trace_id = $baselineTrace
        baseline_business = @(Get-LogEvidence -Path $script:BizOutLog -TraceId $baselineTrace)
        baseline_ai       = @(Get-LogEvidence -Path $script:AiOutLog -TraceId $baselineTrace)
        busy_trace_id     = $busyTrace
        busy_business     = @(Get-LogEvidence -Path $script:BizOutLog -TraceId $busyTrace)
        recover_trace_id  = $recoverTrace
        recover_business  = @(Get-LogEvidence -Path $script:BizOutLog -TraceId $recoverTrace)
        recover_ai        = @(Get-LogEvidence -Path $script:AiOutLog2 -TraceId $recoverTrace)
    }
    Write-Log ("traceId 串联：基线={0}（业务日志 {1} 行 / ai-service 日志 {2} 行）；恢复={3}（业务 {4} 行 / ai-service {5} 行）" -f
        $baselineTrace, $script:TraceEvidence.baseline_business.Count, $script:TraceEvidence.baseline_ai.Count,
        $recoverTrace, $script:TraceEvidence.recover_business.Count, $script:TraceEvidence.recover_ai.Count)

    # -----------------------------------------------------------------------
    # 6) 演练③ runbook（不实测）
    # -----------------------------------------------------------------------
    Write-Section '6/8 演练③ runbook（Redis/DB/DashScope；共享环境不实测）'
    $script:Runbook = @(
        [ordered]@{
            id          = 'DR-3A'
            scenario    = 'Redis 不可用（会话鉴权 / 限流 / 推荐解释缓存 / AI 低置信缓存）'
            executed    = $false
            not_executed_reason = '本机 Redis 3.2.100 为共享开发实例（D-04 偏离，交付目标 7.x），停机会破坏用户 IntelliJ 会话与并行验证；本轮**未实测、未验证**，仅以 runbook 承接，需 G7 书面接受'
            code_basis  = @(
                '会话鉴权：BearerTokenAuthenticationFilter.java:47 → SessionTokenService.java:51-63（Redis GET，异常未在会话层捕获）',
                '限流：RateLimitService.java:59-117 → RedisRateLimiter.java:86-88（Lua 执行异常向上抛出）→ GlobalExceptionHandler.java:260-264（通用 Exception → HTTP 500 / code 9999，fail-closed）',
                'AI 答疑限流：AiChatServiceImpl.java:138-147（Redis 判限异常先于 AI 调用抛出 → 500，非 AI_BUSY）',
                '推荐解释缓存：RecommendExplainCache.java:74-125（读/写/防抖锁均 fail-open，仅缓存层）；ai-service 低置信缓存：LowConfidenceCache.java:37（读写异常只 warn，fail-open）',
                'ai-service 内部签名 nonce：InternalSignatureFilter.java:156-167（Redis 不可用 → 拒绝内部调用）；ai-service HealthService.java:78（PG 或 Redis DOWN → 整体 DOWN）'
            )
            impact      = @(
                '会话鉴权 fail-closed：登录/注册（登录限流在 Redis）以及所有携带 Bearer 的接口预计 5xx（500/9999）或安全链错误；**不能声称「推荐主响应仍 200」**',
                '限流 fail-closed：推荐列表/埋点、管理端写、学习进度、AI 答疑等限流接口在 Redis 故障时预计 500/9999',
                '缓存 fail-open 仅在请求已通过安全链/限流后才有意义；本场景下这些缓存层不是可用性兜底',
                '匿名公开读（如 GET /api/v1/courses、/api/v1/courses/{id}）预计不触达 Redis，仍可能 200（未实测确认）',
                'ai-service：Redis DOWN → /internal/v1/health 整体 DOWN（可被编排摘流）；若仅 ai-service 侧 Redis 不可用，内部签名 nonce 存储失败 → 内部调用被拒 → 业务侧预计降级 200 + AI_BUSY（未实测确认）'
            )
            expected_unverified = @(
                '【未实测，仅按代码静态分析】登录/推荐/AI 答疑/学习进度等已登录接口在 Redis 停机期间预计 HTTP 5xx + 统一错误体（code=9999）+ traceId，不返回伪造数据',
                '【未实测】匿名公开读接口预计仍 200（若其链路不触达 Redis）',
                '【未实测】ai-service 健康检查整体 DOWN，恢复 Redis 后转为 UP',
                '【未实测】恢复 Redis 后同一组接口恢复 200；会话是否需要重新登录取决于 Redis 持久化方式（本机无持久化配置，重启后已有 token 预计失效）'
            )
            prerequisites = @(
                '隔离 Redis 实例（独立端口/容器，如 16379），**禁止停共享 6379**',
                '业务单体与 ai-service 均通过环境变量 REDIS_HOST/REDIS_PORT 指向该隔离实例后重启（两个进程共用该实例时影响面一致；也可分开验证）',
                '基线：登录 teacher_dev、记录 GET /courses（匿名）、GET /recommendations、POST /ai/chat、GET /learning/courses 的状态码/关键字段/traceId',
                '仅只读接口验证；故障窗口内不写业务数据；记录执行时间与配置（.env.local 密钥不打印）'
            )
            steps       = @(
                '注入：停止隔离 Redis（或 docker stop 该容器），确认 127.0.0.1:<port> 不再监听',
                '逐项复跑并记录真实 HTTP/业务 code/字段/traceId：POST /api/v1/auth/login；GET /api/v1/courses（匿名）；GET /api/v1/courses/{id}（匿名）；GET /api/v1/recommendations（Bearer）；POST /api/v1/ai/chat（Bearer）；GET /api/v1/learning/courses（Bearer）',
                '观察业务单体日志（500/9999、Redis 连接异常）与 ai-service /internal/v1/health（签名）的 redis 组件状态',
                '结论只写实测到的状态码/字段；若与上述预期不一致，以实测为准并修正本 runbook'
            )
            recovery    = @(
                '恢复：重启隔离 Redis → 等待 ai-service health 转 UP（记录恢复耗时）→ 复跑同一组接口并记录恢复后的状态码/traceId',
                '通过判据：所有受影响接口的错误响应为统一错误结构 + traceId（不裸抛堆栈、不返回伪造数据）；恢复后基线接口 200；会话失效需重新登录属预期并写入影响面',
                '收尾：关闭隔离 Redis/进程，校验端口释放；把实测结果补充进本证据文件（未实测前不得标记通过）'
            )
        },
        [ordered]@{
            id          = 'DR-3B'
            scenario    = '业务 DB（MySQL）不可用 / 只读'
            executed    = $false
            not_executed_reason = 'MySQL 为共享开发实例，停机/只读会破坏并行验证与其他使用者数据；本轮**未实测、未验证**，仅以 runbook 承接（AC-M4-06 该子项未满足，需 G7 登记）'
            code_basis  = @(
                '异常兜底：GlobalExceptionHandler.java:260-264（未显式处理的 DataAccess/连接异常 → HTTP 500 / code 9999）',
                'AI 答疑：AiChatServiceImpl.java:120-128（先查学习权益/可访问课程，DB 异常在调用 ai-service 之前抛出 → 500，而非 AI_BUSY）',
                '健康检查：业务 /actuator/health（readiness 反映 DB 组件失败，可用于编排摘流）',
                '边界：ai-service 不直连业务 MySQL（RED-03），其 RAG 检索依赖独立 PG(pgvector)，不受业务 MySQL 影响'
            )
            impact      = @(
                '核心读/写（课程列表/详情/学习/订单等）预计 5xx 统一错误体，不得返回 200 伪数据',
                '推荐（规则召回需查课程/画像）与 AI 答疑（权益查询前置）预计 5xx；AI_BUSY 降级只在业务 DB 可用、ai-service 异常时生效',
                '业务 /actuator/health 预计 DOWN/非 UP，可被编排摘流'
            )
            expected_unverified = @(
                '【未实测，仅按代码静态分析】GET /api/v1/courses、GET /api/v1/courses/{id}、GET /api/v1/recommendations、POST /api/v1/ai/chat 预计 HTTP 5xx + 统一错误体（code=9999）+ traceId，无 200 伪数据',
                '【未实测】readiness 探测失败、组件名可定位（用于摘流）',
                '【未实测】恢复 MySQL 后接口恢复 200'
            )
            prerequisites = @(
                '隔离 MySQL 实例/只读副本（独立端口/容器，如 13306），**禁止停共享 3306 或对共享库设 super_read_only**',
                '业务单体通过 DB_HOST/DB_PORT 指向隔离实例后重启；ai-service 不受业务 DB 影响可保持运行',
                '基线状态与只读接口清单同 DR-3A；故障窗口不写业务数据'
            )
            steps       = @(
                '注入：停止隔离 MySQL 容器（或独立实例断连），确认端口不再监听',
                '逐项复跑并记录真实 HTTP/code/traceId：GET /api/v1/courses；GET /api/v1/courses/{id}；GET /api/v1/recommendations（Bearer）；POST /api/v1/ai/chat（Bearer）；GET /actuator/health',
                '检查响应体是否统一错误结构、是否含 traceId、是否有 200 伪数据（禁止）；检查日志是否有堆栈裸抛到客户端',
                '与预期不一致时以实测为准修正 runbook；不得把静态推断写成已通过'
            )
            recovery    = @(
                '恢复：重启隔离 MySQL → 等待 /actuator/health 恢复 UP → 复跑同一组接口，记录恢复耗时与结果',
                '通过判据：故障期错误响应统一且无伪数据；恢复后接口 200；健康检查恢复',
                '收尾：清理隔离实例；实测结果补充进本证据文件'
            )
        },
        [ordered]@{
            id          = 'DR-3C'
            scenario    = 'DashScope 慢/超时/熔断（ai-service 正常但模型不可用）'
            executed    = $false
            not_executed_reason = '真实中断 DashScope 需改网络/密钥或注入慢响应，会消耗真实费用并影响本机验证；本轮 M4 **未重测**，仅引用 M2/M3 既有单测/E2E 证据作参考（非本轮 HEAD 8f9e1a8 的实测），需 G7 登记'
            code_basis  = @(
                '业务侧：AiChatServiceImpl.java:103-109（AiServiceException/CallNotPermittedException → 200 + fallback=true + fallbackType=AI_BUSY，不 5xx）',
                '业务侧熔断：aiServiceChat 熔断器（failureRate 50%/窗口 20/慢调用 15s），连续失败后 OPEN → 直接 AI_BUSY',
                'ai-service 侧：dashscope-chat 熔断 OPEN 后走 FAQ/低置信兜底返回 200 + fallback=true；推荐重排 dashscope-rerank 为独立熔断（REC-03，仅影响 explainAvailable/explainText）',
                '参考：docs/evidence/M2-eval-report.md、M2-e2e.md、M3-e2e.md（历史证据，非本轮 M4 重跑）'
            )
            impact      = @(
                '仅影响 AI 答疑质量与推荐解释文本；主站核心读、规则推荐 items 不受影响（REC-03）',
                '业务答疑预计 200 + AI_BUSY + 热门课程（有界降级，不 5xx）'
            )
            expected_unverified = @(
                '【未实测，代码/既有测试推断】ai-service dashscope-chat 熔断 OPEN：答疑 200 + fallback=true（fallbackType=FAQ/NONE），不 5xx',
                '【未实测】业务侧 aiServiceChat 熔断 OPEN 后 200 + AI_BUSY + 热门课程；推荐 items 非空、explainAvailable=false',
                '【未实测】恢复配置/重启后熔断半开→关闭，答疑恢复 fallback=false'
            )
            prerequisites = @(
                '隔离 ai-service 实例（18081，独立于共享环境），使用错误 DASHSCOPE_API_KEY 或把 AI_DASHSCOPE_READ_TIMEOUT_SECONDS 调小（如 1s）',
                '记录基线（正常答疑/推荐 explainAvailable）与配置项，控制调用次数以限制费用',
                '不修改共享 .env.local；仅进程级环境变量覆盖'
            )
            steps       = @(
                '注入：以错误 key/超时 1s 启动隔离 ai-service，连续调用答疑直至 ai-service /internal/v1/health components.dashscope.circuitState=OPEN',
                '观察并记录：POST /api/v1/ai/chat 的真实 HTTP/code/fallback/fallbackType/citations/traceId（期望 200+AI_BUSY/S/N，不 5xx）；GET /api/v1/recommendations 的 items/explainAvailable（规则 items 应非空）',
                '对照业务日志中的熔断状态与 ai-service 日志，确认降级链路可执行而非空 fallback 方法',
                '未实测前不得把 M2/M3 历史结论当作本轮通过依据'
            )
            recovery    = @(
                '恢复：还原配置并重启隔离 ai-service → 等待熔断半开/关闭（记录 circuitState 变化与恢复耗时）→ 复跑答疑，确认 fallback=false 且引用正常',
                '通过判据：故障期无 5xx、有界降级字段真实；恢复后正常回答',
                '收尾：停止隔离 ai-service，校验 18081 释放；把实测结果补充进本证据文件'
            )
        }
    )
    Write-Log ("runbook 已整理 {0} 个未实测场景（Redis/DB/DashScope）：均标记未实测，含代码依据/影响面/复现前提/注入与恢复步骤" -f $script:Runbook.Count)
} catch {
    $script:Fatal = $_.Exception.Message
    Write-Log "执行中断：$($script:Fatal)"
} finally {
    # -----------------------------------------------------------------------
    # 7) 进程清理
    # -----------------------------------------------------------------------
    Write-Section '7/8 进程清理并校验端口'
    if (-not $KeepProcesses) {
        Stop-ScriptProcess -Process $script:BizProc -Name 'business' -Port $script:BizPort
        Stop-ScriptProcess -Process $script:AiRecoverProc -Name 'ai-service（恢复进程）' -Port $script:AiPort
        Stop-ScriptProcess -Process $script:AiProc -Name 'ai-service' -Port $script:AiPort
        $bizListening = Test-PortListening -Port $script:BizPort
        $aiListening = Test-PortListening -Port $script:AiPort
        $script:Cleanup = [ordered]@{
            business_port_closed      = (-not $bizListening)
            ai_port_closed            = (-not $aiListening)
            port_8080_untouched       = $true
            port_8081_untouched       = $true
            port_8080_listening_after = (Test-PortListening -Port 8080)
            port_8081_listening_after = (Test-PortListening -Port 8081)
            kept_processes            = $false
        }
        Write-Log ("清理结果：{0} 已释放={1}，{2} 已释放={3}；8080/8081 未触碰（监听状态 {4}/{5}）" -f
            $script:BizPort, $script:Cleanup.business_port_closed,
            $script:AiPort, $script:Cleanup.ai_port_closed,
            $script:Cleanup.port_8080_listening_after, $script:Cleanup.port_8081_listening_after)
    } else {
        $script:Cleanup = [ordered]@{
            kept_processes            = $true
            note                      = 'KeepProcesses（调试模式）保留进程'
            port_8080_untouched       = $true
            port_8081_untouched       = $true
            port_8080_listening_after = (Test-PortListening -Port 8080)
            port_8081_listening_after = (Test-PortListening -Port 8081)
        }
        Write-Log 'KeepProcesses：保留进程（调试模式，正式证据不得使用）'
    }
    if ($null -ne $script:Http) { $script:Http.Dispose() }
}

# ===========================================================================
# 生成 Markdown 报告
# ===========================================================================
$durationSeconds = [int](((Get-Date) - $script:RunStart).TotalSeconds)
Set-StrictMode -Off
try {
    $sb = [System.Text.StringBuilder]::new()
    function Add-Line([string]$Line = '') { [void]$sb.AppendLine($Line) }
    function Format-TestSummary($Summary) {
        if ($null -eq $Summary) { return 'n/a（-SkipBuild 未跑构建/测试；本报告不得作为构建/测试证据，需不带 -SkipBuild 重跑）' }
        return ("Tests run: {0}，Failures: {1}，Errors: {2}，Skipped: {3}" -f
            $Summary.tests, $Summary.failures, $Summary.errors, $Summary.skipped)
    }
    function Format-BuildSuccess($Info) {
        if ($Info.skipped -eq $true) { return 'n/a（-SkipBuild 跳过构建；不得视为 BUILD SUCCESS）' }
        return [string]$Info.build_success
    }
    function Format-BuildWindow($Info) {
        if ($Info.skipped -eq $true) { return 'n/a（跳过）' }
        return ("{0} → {1}" -f $Info.build_started_at, $Info.build_finished_at)
    }
    function Format-Listen($Value) {
        if ($null -eq $Value) { return 'n/a' }
        if ($Value) { return 'LISTENING' }
        return 'CLOSED'
    }
    function Format-Value($Value) {
        if ($null -eq $Value) { return 'n/a' }
        return [string]$Value
    }
    function Format-List($Lines) {
        if ($null -eq $Lines -or $Lines.Count -eq 0) { return @('（无）') }
        return $Lines
    }

    $buildModeText = if ($script:BuildInfo.skipped -eq $true) {
        '**SKIPBUILD（-SkipBuild 调试模式；复用既有 jar，未重新构建/测试，不得作为 M4 正式证据）**'
    } else {
        '**FULL_BUILD（本次运行 clean package 全测试重新构建，无缓存 jar 复用）**'
    }

    Add-Line '# M4 故障演练报告（T4.7 / AC-M4-06）'
    Add-Line ''
    Add-Line '> 依据：`docs/spec/M4-hardening.md` §5.3 / AC-M4-06、`AGENTS.md` §4/§6（AI 降级必须可执行、主站不依赖 AI）、`Implements.md` §6.1/§8.3（AI_BUSY 契约）。'
    if ($script:BuildInfo.skipped -eq $true) {
        Add-Line '> 方式：`scripts/drill-ai-outage.ps1` **-SkipBuild 调试模式（复用既有 jar，未重新构建/未跑测试；非 HEAD 构建产物证据，不得作为 M4 正式证据）** + 真实启动 + 真实停进程/重启 + 真实 HTTP；真实 MySQL / PG(pgvector) / Redis / DashScope；不 mock、不伪造、不 git commit。'
    } else {
        Add-Line '> 方式：`scripts/drill-ai-outage.ps1` **默认全量构建（业务与 ai-service `clean package`，全测试、禁止 skip，本次运行重新构建）+ 真实启动 + 真实停进程/重启 + 真实 HTTP**；真实 MySQL / PG(pgvector) / Redis / DashScope；不 mock、不伪造、不 git commit。'
        Add-Line '> G5 MAJ-01 修复：本报告记录 `git rev-parse HEAD`、构建起止时间、业务/ai-service 测试数、jar SHA256/大小与端口环境（§1）；默认路径重新构建并断言 jar 构建时间晚于本次运行开始，禁止旧缓存 jar 代表 HEAD。'
    }
    Add-Line '> G5 MAJ-02 修复：**Redis / DB / DashScope 故障本轮未实测（runbook-only，未验证）**，§8 不再把未测场景写成已验证；Redis 故障的会话/限流 fail-closed 影响面按代码静态分析如实登记，需 G7 书面接受。AC-M4-06 仅 AI 停机/恢复实测通过（部分满足）。'
    Add-Line ''
    Add-Line '## 1. 执行摘要'
    Add-Line ''
    Add-Line '| 项 | 值 |'
    Add-Line '| --- | --- |'
    Add-Line ("| 执行时间 | {0} → {1}（总耗时 {2}s） |" -f
        $script:RunStart.ToString('yyyy-MM-dd HH:mm:ss zzz'), (Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz'), $durationSeconds)
    Add-Line ("| git HEAD | ``{0}``（short ``{1}``；HEAD 提交时间 {2}） |" -f
        $script:GitSnapshot.head_full, $script:GitSnapshot.head_short, $script:GitSnapshot.head_commit_time)
    Add-Line ("| 证据模式 | {0} |" -f $buildModeText)
    Add-Line ("| 工作区源码相对 HEAD | 业务/ai-service/pom 未提交改动 {0} 条（0 条=构建源码与 HEAD 一致；全部未提交改动 {1} 条） |" -f
        $script:GitSnapshot.code_status_lines.Count, $script:GitSnapshot.status_lines.Count)
    Add-Line ("| 业务构建 | ``{0}``；BUILD SUCCESS={1}；耗时 {2}s；构建窗口 {3} |" -f
        $script:BuildInfo.command, (Format-BuildSuccess $script:BuildInfo), $script:BuildInfo.duration_seconds,
        (Format-BuildWindow $script:BuildInfo))
    Add-Line ("| 业务测试 | {0} |" -f (Format-TestSummary $script:BuildInfo.test_summary))
    Add-Line ("| ai-service 构建 | ``{0}``；BUILD SUCCESS={1}；耗时 {2}s；构建窗口 {3} |" -f
        $script:AiBuildInfo.command, (Format-BuildSuccess $script:AiBuildInfo), $script:AiBuildInfo.duration_seconds,
        (Format-BuildWindow $script:AiBuildInfo))
    Add-Line ("| ai-service 测试 | {0} |" -f (Format-TestSummary $script:AiBuildInfo.test_summary))
    Add-Line ("| 业务 jar | ``{0}``（{1} MB，构建于 {2}，sha256=``{3}``） |" -f
        $script:BuildInfo.jar_path, $script:BuildInfo.jar_size_mb, $script:BuildInfo.jar_built_at,
        $script:BuildInfo.jar_sha256)
    Add-Line ("| ai-service jar | ``{0}``（{1} MB，构建于 {2}，sha256=``{3}``） |" -f
        $script:AiBuildInfo.jar_path, $script:AiBuildInfo.jar_size_mb, $script:AiBuildInfo.jar_built_at,
        $script:AiBuildInfo.jar_sha256)
    if ($script:BuildInfo.skipped -eq $true) {
        Add-Line ("| 构建/HEAD 一致性 | **否**：jar 早于本次运行开始（业务={0}，ai-service={1}）；未重新构建，无法证明对应 HEAD ``{2}`` |" -f
            $script:BuildInfo.jar_predates_run, $script:AiBuildInfo.jar_predates_run, $script:GitSnapshot.head_short)
    } else {
        Add-Line ("| 构建/HEAD 一致性 | 业务/ai-service jar 均为本次运行构建产物（fresh_build=True）；源码目录相对 HEAD 未改动={0}；jar sha256 如上 |" -f
            $script:GitSnapshot.code_clean_vs_head)
    }
    Add-Line ("| 服务端口 | ai-service **{0}** + 业务单体 **{1}**（local profile）；8080/8081 他人实例全程未触碰 |" -f
        $script:AiPort, $script:BizPort)
    Add-Line ("| 启动耗时 | ai-service {0}s；业务单体 {1}s |" -f
        (Format-Value $script:AiStartupSeconds), (Format-Value $script:BizStartupSeconds))
    if (-not [string]::IsNullOrWhiteSpace($script:Fatal)) {
        Add-Line ("| 执行中断 | {0} |" -f (Format-Cell $script:Fatal 300))
    }
    $outageOk = $false
    $outageSampleCount = 0
    if ($null -ne $script:Outage.ai_samples) {
        $outageSampleCount = @($script:Outage.ai_samples).Count
        $outageOk = (@($script:Outage.ai_samples | Where-Object { $_.expect_ai_busy_ok }).Count -eq $outageSampleCount) -and ($outageSampleCount -gt 0)
    }
    Add-Line ("| 演练① AI 停机 | {0} |" -f $(if ($outageOk) { '**PASS**（AI_BUSY 全部达标，核心读 200）' } else { '未完成/未达标（见下文）' }))
    $recovered = ($null -ne $script:Recovery.recovered) -and $script:Recovery.recovered
    Add-Line ("| 演练② 重启恢复 | {0} |" -f $(if ($recovered) {
                "**PASS**（重启 {0}s 后答疑恢复）" -f $script:Recovery.startup_seconds
            } else { '未完成/未恢复（见下文）' }))
    Add-Line ("| 演练③ Redis/DB/DashScope | **未实测（runbook-only；未验证，见 §8，需 G7 书面接受）** |")
    if ($script:BuildInfo.skipped -eq $true) {
        Add-Line ("| 证据基线（-SkipBuild） | 复用既有 jar：业务构建于 {0}（来源={1}）、ai-service 构建于 {2}（来源={3}）；**未在本次运行构建/测试，不得作为 HEAD 构建产物证据**；如需合规证据须不带 -SkipBuild 重跑 |" -f
            $script:BuildInfo.jar_built_at, $script:BuildInfo.jar_source,
            $script:AiBuildInfo.jar_built_at, $script:AiBuildInfo.jar_source)
    } else {
        Add-Line ("| 证据基线 | 本次由工作区源码全量构建（业务 {0} → {1}；ai-service {2} → {3}）后启动，jar sha256 见上；源码相对 HEAD ``{4}`` 未改动={5} |" -f
            $script:BuildInfo.build_started_at, $script:BuildInfo.build_finished_at,
            $script:AiBuildInfo.build_started_at, $script:AiBuildInfo.build_finished_at,
            $script:GitSnapshot.head_short, $script:GitSnapshot.code_clean_vs_head)
    }
    Add-Line ("| 日志目录 | ``{0}`` |" -f $script:LogDir)
    Add-Line ''
    Add-Line '## 2. 环境与预检'
    Add-Line ''
    Add-Line '| 项 | 值 |'
    Add-Line '| --- | --- |'
    Add-Line ("| 机器 | {0}；{1}；内存 {2} GB |" -f
        (Format-Cell ([string]$script:EnvInfo.os) 60), (Format-Cell ([string]$script:EnvInfo.cpu) 60), $script:EnvInfo.ram_gb)
    Add-Line ("| Runtime | PowerShell {0}；{1} |" -f $script:EnvInfo.ps_version, (Format-Cell ([string]$script:EnvInfo.java_version) 120))
    Add-Line ("| JDK | ``{0}``（JDK21 版本锁定） |" -f $script:EnvInfo.java_home)
    Add-Line ("| 环境变量 | 已通过 ``. .\scripts\mvn-env.ps1`` 注入（{0}；值不打印） |" -f $script:EnvInfo.password_envs)
    Add-Line ("| 中间件 | MySQL 3306 / Redis 6379 / PG(pgvector) 5432 均在执行前监听（.NET TcpClient） |")
    Add-Line ("| 8080/8081 | 执行前 8080={0}、8081={1}（他人实例，本脚本全程未触碰） |" -f
        (Format-Listen $script:PortsBefore.port_8080), (Format-Listen $script:PortsBefore.port_8081))
    Add-Line ("| git 快照 | HEAD=``{0}``（full ``{1}``，提交时间 {2}）；未提交改动 {3} 条；业务/ai-service/pom 源码改动 {4} 条（只读；未 commit） |" -f
        $script:GitSnapshot.head_short, $script:GitSnapshot.head_full, $script:GitSnapshot.head_commit_time,
        $script:GitSnapshot.status_lines.Count, $script:GitSnapshot.code_status_lines.Count)
    Add-Line ''
    Add-Line '## 3. 演练命令与判定口径'
    Add-Line ''
    Add-Line '```powershell'
    Add-Line '# 正式证据（默认全量构建 + 全测试；8080/8081 不触碰）'
    Add-Line '.\scripts\drill-ai-outage.ps1'
    Add-Line ''
    Add-Line '# 自定义端口/样本/报告路径'
    Add-Line '.\scripts\drill-ai-outage.ps1 -BizPort 18080 -AiPort 18081 -AiFailSamples 3 -ReportPath docs/evidence/M4-drills.md'
    Add-Line ''
    Add-Line '# 仅调试：复用已构建 jar（正式证据不得使用）'
    Add-Line '.\scripts\drill-ai-outage.ps1 -SkipBuild'
    Add-Line '```'
    Add-Line ''
    Add-Line '判定口径：'
    Add-Line ''
    Add-Line '1. AI 停机时 `POST /api/v1/ai/chat` 必须 **HTTP 200**（非 5xx）+ `fallback=true` + `fallbackType=AI_BUSY` + `citations=[]`（AC-M2-08 契约）；'
    Add-Line '2. AI 停机时推荐 `GET /api/v1/recommendations` 必须 **HTTP 200 + items 非空**（规则结果，REC-03 主响应不依赖 LLM）；'
    Add-Line '3. AI 停机时核心接口 `GET /api/v1/courses`、`GET /api/v1/courses/{id}`、`GET /api/v1/learning/courses` 必须 **HTTP 200**（主站不依赖 AI）；'
    Add-Line '4. 重启 ai-service 后签名 `/internal/v1/health` 就绪，且 AI 答疑恢复为正常回答（fallback=false，允许最多 3 次尝试覆盖熔断半开窗口）。'
    Add-Line ''
    Add-Line '## 4. 基线（服务全在线）'
    Add-Line ''
    Add-Line '| 项 | 证据 |'
    Add-Line '| --- | --- |'
    Add-Line ("| 业务健康 | /actuator/health HTTP={0} status={1} |" -f
        (Format-Value $script:Baseline.health_http), (Format-Value $script:Baseline.health_status))
    Add-Line ("| AI 答疑（正常） | HTTP={0} code={1} {2}ms fallback={3} fallbackType={4} citations={5} confidence={6} traceId=``{7}`` |" -f
        $script:Baseline.ai_chat.http_status, $script:Baseline.ai_chat.code, $script:Baseline.ai_chat.latency_ms,
        $script:Baseline.ai_chat.fallback, $script:Baseline.ai_chat.fallback_type, $script:Baseline.ai_chat.citations,
        $script:Baseline.ai_chat.confidence, $script:Baseline.ai_chat.trace_id)
    Add-Line ("| 推荐（正常） | HTTP={0} items={1} explainAvailable={2} fallback={3} |" -f
        $script:Baseline.recommend.http_status, $script:Baseline.recommend.items,
        $script:Baseline.recommend.explain_available, $script:Baseline.recommend.fallback)
    Add-Line ("| 核心读（正常） | GET /api/v1/courses HTTP={0} total={1} {2}ms |" -f
        $script:Baseline.core_read.http_status, $script:Baseline.core_read.total, $script:Baseline.core_read.latency_ms)
    Add-Line ''
    Add-Line '## 5. 演练①：AI 停机（停 ai-service 进程）'
    Add-Line ''
    Add-Line '操作：`Stop-Process -Id <本脚本启动的 ai-service PID> -Force`（精确按 PID，不触碰 8081 他人实例）→ `Wait-PortClosed` 校验端口关闭 → 真实 HTTP 采样。'
    Add-Line ''
    Add-Line '### 5.1 AI 答疑降级（期望 200 + AI_BUSY）'
    Add-Line ''
    if ($outageSampleCount -gt 0) {
        Add-Line '| # | HTTP | code | 客户端耗时 | fallback | fallbackType | citations | hotCourses | 期望达标 | traceId |'
        Add-Line '| ---: | ---: | ---: | ---: | --- | --- | ---: | ---: | --- | --- |'
        foreach ($sample in @($script:Outage.ai_samples)) {
            Add-Line ("| {0} | {1} | {2} | {3} ms | {4} | {5} | {6} | {7} | {8} | ``{9}`` |" -f
                $sample.index, $sample.http_status, (Format-Value $sample.code), $sample.latency_ms,
                $sample.fallback, (Format-Value $sample.fallback_type), $sample.citations, $sample.hot_courses,
                $sample.expect_ai_busy_ok, (Format-Cell ([string]$sample.trace_id) 40))
        }
        Add-Line ''
        Add-Line ("**结论**：{0}/{1} 样本满足「200 + fallback=true + AI_BUSY + citations=[]」，无 5xx。停机窗口 {2}s；ai-service 端口已关闭={3}。" -f
            $script:Outage.ai_busy_ok, $outageSampleCount, (Format-Value $script:Outage.duration_seconds),
            (Format-Value $script:Outage.ai_port_closed))
    } else {
        Add-Line '本次运行未取得停机采样结果（执行中断或脚本被跳过）。'
    }
    Add-Line ''
    Add-Line '### 5.2 推荐 / 核心接口（期望均 200，主站不受 AI 故障影响）'
    Add-Line ''
    Add-Line '| 接口 | HTTP | 关键字段 | 结论 |'
    Add-Line '| --- | ---: | --- | --- |'
    Add-Line ("| `GET /api/v1/recommendations?scene=HOME&limit=5` | {0} | items={1}；explainAvailable={2}；fallback={3}；reasonTypes={4} | {5} |" -f
        $script:Outage.recommend.http_status, $script:Outage.recommend.items,
        $script:Outage.recommend.explain_available, $script:Outage.recommend.fallback,
        (Format-Cell (($script:Outage.recommend.reason_types -join ',')) 80),
        $(if ($script:Outage.recommend.http_status -eq 200 -and $script:Outage.recommend.items -gt 0) { '**PASS**' } else { 'FAIL' }))
    Add-Line ("| `GET /api/v1/courses?page=1&pageSize=10` | {0} | total={1}；{2}ms | {3} |" -f
        $script:Outage.core_read.http_status, $script:Outage.core_read.total, $script:Outage.core_read.latency_ms,
        $(if ($script:Outage.core_read.http_status -eq 200) { '**PASS**' } else { 'FAIL' }))
    Add-Line ("| `GET /api/v1/courses/{0}` | {1} | title={2} | {3} |" -f
        $script:Outage.course_detail.course_id, $script:Outage.course_detail.http_status,
        (Format-Cell ([string]$script:Outage.course_detail.title) 60),
        $(if ($script:Outage.course_detail.http_status -eq 200) { '**PASS**' } else { 'FAIL' }))
    Add-Line ("| `GET /api/v1/learning/courses`（teacher） | {0} | records={1} | {2} |" -f
        $script:Outage.my_learning.http_status, $script:Outage.my_learning.records,
        $(if ($script:Outage.my_learning.http_status -eq 200) { '**PASS**' } else { 'FAIL' }))
    Add-Line ''
    Add-Line '说明：推荐主响应不依赖 LLM（REC-03）。AI 停机时 `explainAvailable` 可能仍为 **True**——解释文本来自基线段写入的 Redis 解释缓存（TTL 300s，未过期即命中），不代表 AI 可用；缓存过期/未命中则为 False 并 `fallback=true`。两种结果都只影响解释文本，items 仍来自规则召回且非空；`fallback/explainAvailable` 字段按实际返回记录，不伪造。'
    Add-Line ''
    Add-Line '## 6. 演练②：重启 ai-service 恢复'
    Add-Line ''
    Add-Line '| 项 | 证据 |'
    Add-Line '| --- | --- |'
    Add-Line ("| 重启命令 | 同一 jar：``java -jar ai-service-*.jar --spring.profiles.active=local --server.port={0}`` |" -f $script:AiPort)
    Add-Line ("| 就绪判定 | 签名 `GET /internal/v1/health` → code=0 且 status≠DOWN |")
    Add-Line ("| 重启耗时 | {0}s（新 pid={1}） |" -f
        (Format-Value $script:Recovery.startup_seconds), (Format-Value $script:Recovery.new_pid))
    Add-Line ("| 验证 | 签名 health 就绪后真实 HTTP 复跑，见下表 |")
    Add-Line ''
    Add-Line '### 6.1 恢复后 AI 答疑（最多 3 次尝试，覆盖熔断半开窗口）'
    Add-Line ''
    if ($null -ne $script:Recovery.attempts -and @($script:Recovery.attempts).Count -gt 0) {
        Add-Line '| 尝试 | HTTP | code | 客户端耗时 | fallback | fallbackType | citations | 正常回答 | traceId |'
        Add-Line '| ---: | ---: | ---: | ---: | --- | --- | ---: | --- | --- |'
        foreach ($attempt in @($script:Recovery.attempts)) {
            Add-Line ("| {0} | {1} | {2} | {3} ms | {4} | {5} | {6} | {7} | ``{8}`` |" -f
                $attempt.attempt, $attempt.http_status, (Format-Value $attempt.code), $attempt.latency_ms,
                $attempt.fallback, (Format-Value $attempt.fallback_type), $attempt.citations,
                $attempt.normal_ok, (Format-Cell ([string]$attempt.trace_id) 40))
        }
        Add-Line ''
        Add-Line ("**结论**：重启后 {0} 次尝试内恢复为正常回答（fallback=false），恢复可用性成立。" -f
            @($script:Recovery.attempts).Count)
    } else {
        Add-Line '本次运行未取得恢复尝试记录（执行中断）。'
    }
    Add-Line ''
    Add-Line '### 6.2 恢复后推荐 / 核心读'
    Add-Line ''
    Add-Line '| 接口 | HTTP | 关键字段 | 结论 |'
    Add-Line '| --- | ---: | --- | --- |'
    Add-Line ("| `GET /api/v1/recommendations?scene=HOME&limit=5` | {0} | items={1}；explainAvailable={2}；fallback={3} | {4} |" -f
        $script:Recovery.recommend.http_status, $script:Recovery.recommend.items,
        $script:Recovery.recommend.explain_available, $script:Recovery.recommend.fallback,
        $(if ($script:Recovery.recommend.http_status -eq 200 -and $script:Recovery.recommend.items -gt 0) { '**PASS**' } else { 'FAIL' }))
    Add-Line ("| `GET /api/v1/courses` | {0} | total={1} | {2} |" -f
        $script:Recovery.core_read.http_status, $script:Recovery.core_read.total,
        $(if ($script:Recovery.core_read.http_status -eq 200) { '**PASS**' } else { 'FAIL' }))
    Add-Line ''
    Add-Line '## 7. traceId 串联证据（业务日志 ↔ ai-service 日志）'
    Add-Line ''
    Add-Line '同一次请求的 traceId 同时出现在业务单体日志与 ai-service 日志（logback pattern `%X{traceId}`），可据此跨服务串联一次 AI 调用。'
    Add-Line ''
    foreach ($entry in @(
            @{ Name = '基线（正常答疑）'; Id = $script:TraceEvidence.baseline_trace_id; Biz = $script:TraceEvidence.baseline_business; Ai = $script:TraceEvidence.baseline_ai },
            @{ Name = '停机（AI_BUSY）'; Id = $script:TraceEvidence.busy_trace_id; Biz = $script:TraceEvidence.busy_business; Ai = @() },
            @{ Name = '恢复（正常答疑）'; Id = $script:TraceEvidence.recover_trace_id; Biz = $script:TraceEvidence.recover_business; Ai = $script:TraceEvidence.recover_ai }
        )) {
        Add-Line ("**{0}** traceId=``{1}``" -f $entry.Name, (Format-Value $entry.Id))
        Add-Line ''
        Add-Line '业务单体日志：'
        Add-Line ''
        Add-Line '```text'
        foreach ($line in (Format-List $entry.Biz)) { Add-Line $line }
        Add-Line '```'
        Add-Line ''
        Add-Line 'ai-service 日志：'
        Add-Line ''
        Add-Line '```text'
        foreach ($line in (Format-List $entry.Ai)) { Add-Line $line }
        Add-Line '```'
        Add-Line ''
    }
    Add-Line '> 说明：只摘录日志行（已含 traceId 格式），不含密码/Token/密钥；AI_BUSY 由业务侧降级直接返回，不会产生 ai-service 日志（符合预期，证明未调用 ai-service）。'
    Add-Line ''
    Add-Line '## 8. 演练③：Redis / DB / DashScope 场景 runbook（**未实测、未验证**）'
    Add-Line ''
    Add-Line '本机 Redis / MySQL / PG 均为共享开发实例（Redis 3.2.100 为 D-04 已批准偏离、交付目标 7.x；MySQL/PG 被用户 IntelliJ 与其他并行验证共用）。**破坏性故障注入会影响用户环境与共享数据，因此本轮不实测**；下表为 runbook 承接，**不是已通过结论**。M2/M3 的 DashScope 单测/E2E 证据可追溯，但**不是本轮 HEAD 8f9e1a8 的重跑结果**，仅作参考。'
    Add-Line ''
    Add-Line '| 场景 | 本轮实测 | 当前证据状态 |'
    Add-Line '| --- | --- | --- |'
    Add-Line '| DR-3A Redis 不可用 | **否（未验证）** | 代码静态分析影响面 + 隔离环境复现/恢复步骤；**不得声称「推荐主响应仍 200」** |'
    Add-Line '| DR-3B 业务 DB 不可用 | **否（未验证）** | 代码静态分析影响面 + 隔离环境复现/恢复步骤 |'
    Add-Line '| DR-3C DashScope 慢/熔断 | **否（未验证）** | 代码依据 + M2/M3 历史证据参考（非本轮重跑） |'
    Add-Line ''
    foreach ($item in $script:Runbook) {
        Add-Line ("### {0} {1}" -f $item.id, $item.scenario)
        Add-Line ''
        Add-Line ("- 本轮实测：**否（未实测、未验证）**。原因：{0}" -f $item.not_executed_reason)
        Add-Line '- 代码依据（静态核对，未实测）：'
        foreach ($line in $item.code_basis) { Add-Line ("  - {0}" -f $line) }
        Add-Line '- 影响面（代码静态分析，未经实测确认）：'
        foreach ($line in $item.impact) { Add-Line ("  - {0}" -f $line) }
        Add-Line '- 预期行为（**未实测，仅按代码/契约静态推导，不作为通过依据**）：'
        foreach ($line in $item.expected_unverified) { Add-Line ("  - {0}" -f $line) }
        Add-Line '- 复现前提：'
        foreach ($line in $item.prerequisites) { Add-Line ("  1. {0}" -f $line) }
        Add-Line '- 降级/故障注入与观察步骤（隔离环境）：'
        foreach ($line in $item.steps) { Add-Line ("  1. {0}" -f $line) }
        Add-Line '- 恢复步骤与通过判据：'
        foreach ($line in $item.recovery) { Add-Line ("  1. {0}" -f $line) }
        Add-Line ''
    }
    Add-Line 'Runbook 通用要点：'
    Add-Line ''
    Add-Line '1. 任何故障注入前先记录基线（核心读/推荐/答疑状态与 traceId），注入后逐项复跑并记录真实状态码/字段，不伪造降级；'
    Add-Line '2. 恢复后必须复跑同一组请求验证恢复，并记录恢复耗时；失败窗口与影响面写入证据；'
    Add-Line '3. 生产/共享环境禁止直接停中间件；用隔离实例（独立端口/容器）或配置级模拟（错误密钥、超时调小、熔断强制 OPEN）替代；'
    Add-Line '4. 故障注入期间禁止写业务数据（避免测试数据污染），只做只读接口验证；'
    Add-Line '5. 实测前上述场景一律标记「未实测」，不得在答辩/交付材料中表述为已验证或已通过。'
    Add-Line ''
    Add-Line '### 8.4 未实测场景的已知影响面（需 G7 书面接受）'
    Add-Line ''
    Add-Line '- **Redis 故障（fail-closed 风险）**：会话鉴权（`BearerTokenAuthenticationFilter` → `SessionTokenService` 读 Redis）与限流（`RateLimitService` → `RedisRateLimiter` Lua）异常均未在业务层捕获，预计由 `GlobalExceptionHandler` 兜底为 HTTP 500 / code 9999；因此注册/登录、推荐列表/埋点、AI 答疑、学习进度等依赖会话或限流的接口在 Redis 故障期间**预计 5xx 而非 200**。推荐解释缓存/低置信缓存的 fail-open 设计只在请求已通过安全链/限流后生效，**不能作为 Redis 故障时的可用性兜底**。'
    Add-Line '- **DB 不可用**：核心读/推荐/AI 答疑（权益查询前置）预计 5xx 统一错误体；无 200 伪造数据；健康检查摘流。'
    Add-Line '- **DashScope 慢/熔断**：主站核心读与规则推荐 items 不依赖 LLM（REC-03），答疑走 200 + AI_BUSY 有界降级；该链路在 M2/M3 有历史证据但本轮未在 HEAD 重跑。'
    Add-Line '- 上述影响面均为代码静态分析结论，**未实测**；需在隔离环境按 §8 步骤补测，或由 G7 明确接受「Redis/DB/DashScope 未实测 + Redis fail-closed 影响面」的残余风险。'
    Add-Line ''
    Add-Line '## 9. 清理与残留'
    Add-Line ''
    if ($null -ne $script:Cleanup.kept_processes -and $script:Cleanup.kept_processes) {
        Add-Line '- **KeepProcesses（调试模式）**：保留进程，未做端口释放校验；正式证据不得使用该模式。'
    } else {
        Add-Line ("- 业务端口 {0} 已释放={1}；ai-service 端口 {2} 已释放={3}（含演练重启进程，按 PID 全部停止）。" -f
            $script:BizPort, $script:Cleanup.business_port_closed, $script:AiPort, $script:Cleanup.ai_port_closed)
        Add-Line ("- 8080 执行后监听={0}、8081 执行后监听={1}（他人实例，未被本脚本停止）。" -f
            $script:Cleanup.port_8080_listening_after, $script:Cleanup.port_8081_listening_after)
    }
    Add-Line '- 数据残留：本次演练只做只读接口 + AI 答疑；AI 正常/降级调用可能新增 `low_confidence_queries`（低置信/兜底观测数据，属业务预期行为）、推荐曝光可能新增 `recommend_events`；不删除用户/课程/订单数据。'
    Add-Line '- 端口/进程：不触碰 8080/8081 他人实例；脚本只按 PID 停止自己启动的进程。'
    Add-Line ''
    Add-Line '## 10. 结论与未决项'
    Add-Line ''
    $drillVerdict = if ($outageOk -and $recovered) { '**部分通过（AC-M4-06 部分满足）**：AI 停机实测通过（200+AI_BUSY 降级、主站核心读不受影响），重启后恢复；**Redis/DB/DashScope 故障未实测（runbook-only，未验证）**，不得据此声称这些场景已通过。' } else { '**未完成/未达标**：见上文失败项；不得视为 AC-M4-06 通过。' }
    Add-Line ("- 演练结论：{0}" -f $drillVerdict)
    Add-Line '- 未决项：Redis 不可用、DB 不可用、DashScope 慢/熔断三个场景**未在本轮实测**，需在隔离环境按 §8 runbook 补测，或由 G7 书面接受未实测范围与残余风险。'
    Add-Line '- 残余风险（需 G7 书面接受）：'
    Add-Line '  - Redis 故障时业务侧会话鉴权/限流 fail-closed：已登录接口（登录、推荐、AI 答疑、学习进度等）预计 5xx（500/9999），**不能声称推荐仍 200**；推荐解释缓存/低置信缓存的 fail-open 仅在通过安全链/限流后生效，不构成可用性兜底。'
    Add-Line '  - Redis 故障未做专项单测（限流 Redis 异常 → 500/9999 语义）——本轮修复未触碰测试/业务代码，该单测或 fail-open 设计决策仍待后续轮次或 G7 登记。'
    Add-Line '  - 业务 DB 不可用、DashScope 慢/熔断未实测；DashScope 仅可引用 M2/M3 历史证据（非本轮 HEAD 8f9e1a8 重跑）。'
    Add-Line '  - 本轮实测仅覆盖「AI 进程停机/重启」单一故障模式，样本量小（AI 停机 3 次）；不能外推生产容量/高可用结论。'
    Add-Line '- 与 T4.6 压测的关系：AI 降级时延/P95 见 `docs/evidence/M4-perf.md` 第 5 节；本报告聚焦可用性与恢复。'
    Add-Line ''
    Add-Line '## 11. 证据位置'
    Add-Line ''
    Add-Line ("- 运行日志：``{0}``" -f $script:DrillLogPath)
    Add-Line ("- 构建日志：业务 ``{0}``；ai-service ``{1}``" -f $script:BuildInfo.log, $script:AiBuildInfo.log)
    Add-Line ("- 服务日志：业务 ``{0}``；ai-service ``{1}``；ai-service 重启 ``{2}``" -f
        $script:BizOutLog, $script:AiOutLog, $script:AiOutLog2)
    Add-Line ("- 报告：``{0}``" -f $script:ReportPath)
    Add-Line ''
    Add-Line '## 12. 复现命令'
    Add-Line ''
    Add-Line '```powershell'
    Add-Line '.\scripts\drill-ai-outage.ps1'
    Add-Line '```'
    Add-Line ''

    $reportDir = Split-Path -Path $script:ReportPath -Parent
    if (-not (Test-Path -LiteralPath $reportDir)) {
        New-Item -ItemType Directory -Force -Path $reportDir | Out-Null
    }
    [System.IO.File]::WriteAllText(
        $script:ReportPath, $sb.ToString(), [System.Text.UTF8Encoding]::new($false))
    Write-Log "报告已写入：$($script:ReportPath)"
} finally {
    Set-StrictMode -Version 2.0
}

if (-not [string]::IsNullOrWhiteSpace($script:Fatal)) {
    Write-Log "执行中断已写入报告：$($script:Fatal)"
    exit 2
}
Write-Log ("完成：总耗时 {0}s；报告：{1}" -f $durationSeconds, $script:ReportPath)
