#requires -Version 7.0
<#
.SYNOPSIS
  M4 T4.6 性能压测（普通读接口 + 轻并发 + AI 答疑/降级有限采样），真实构建、真实启动、真实 HTTP，不 mock、不跳过测试。

.DESCRIPTION
  链路（对齐 docs/spec/M4-hardening.md §5.3 / AC-M4-05、AGENTS.md §7、PRD §7）：
    1. dot-source scripts/mvn-env.ps1（JDK21 + .env.local；密码/密钥不打印）；
    2. 默认全量构建业务 jar（.\mvnw.cmd -pl campuslearn-core clean package，全测试，禁止 skip）
       与 ai-service jar（cd ai-service; .\mvnw.cmd clean package，全测试，禁止 skip），记录 Tests run；
    3. 启动 ai-service（-AiPort 18081）与业务单体（-BizPort 18080；8080/8081 被他人实例占用，全程不触碰）；
       业务通过进程内 AI_SERVICE_BASE_URL 指向本次 ai-service；
    4. 数据量采样（MySQL/PG 只读计数：用户/课程/订单/学习档案/RAG 文档与 chunk）；
    5. 普通读采样（可配置次数/并发；默认串行 30 次×4 接口 + 4 并发×40 次课程列表），记录
       min/P50/P95/max/均值/错误率；目标：普通读 P95 < 300ms（AC-M4-05）；
    6. AI 答疑有限采样（默认 5 次，真实 DashScope，控制费用；记录 fallback/citations/confidence/traceId）；
    7. AI 降级链路采样：停 ai-service → AI 答疑 5 次（期望 HTTP 200 + fallbackType=AI_BUSY，不 5xx），
       同时验证核心读接口 GET /api/v1/courses 仍 200（主站不受 AI 故障影响）；
    8. 输出 docs/evidence/M4-perf.md（环境、数据量、并发、样本数、P50/P95、目标对比、AI/降级如实记录、
       限制与残留风险）；
    9. finally 停止本次启动的进程（按 PID）并校验端口释放，不触碰 8080/8081。

  分位数口径：nearest-rank（P95 = 升序第 ceil(0.95*n) 个样本），与 M2/M3 证据口径一致；
  时延为客户端（同机 loopback）从发出请求到读完响应体的耗时，单位为毫秒，未扣除客户端开销。
  错误样本（HTTP 非 200 或异常）计入错误率，不计入 P50/P95（报告中单独列出）。

.PARAMETER BizPort
  业务单体端口，默认 18080（8080 有他人实例，禁止触碰）。

.PARAMETER AiPort
  ai-service 端口，默认 18081（8081 有他人实例，禁止触碰）。

.PARAMETER Samples
  每个普通读接口的串行采样次数，默认 30（允许 20–50）。

.PARAMETER ConcurrentRequests
  轻并发阶段课程列表总请求数，默认 40。

.PARAMETER Concurrency
  轻并发阶段并发数，默认 4。

.PARAMETER AiSamples
  真实 AI 答疑采样次数，默认 5（控制 DashScope 费用）。

.PARAMETER AiBusySamples
  AI 降级（停 ai-service）采样次数，默认 5。

.PARAMETER ReportPath
  证据报告输出路径，默认 docs/evidence/M4-perf.md。

.PARAMETER SkipBuild
  仅调试用：复用已构建 jar（正式证据必须完整构建，不跳过测试）。

.PARAMETER KeepProcesses
  仅调试用：保留进程（正式证据不得使用）。

.PARAMETER SkipAiDegraded
  跳过「停 ai-service 的降级采样」（正常证据不跳过）。

.NOTES
  只写 scripts/perf-smoke.ps1、docs/evidence/M4-perf.md 与 $env:TEMP\m4-perf 日志；
  不打印密码/Token/密钥；不 git commit；不触碰 8080/8081；不修改任何后端/业务代码。
#>
[CmdletBinding()]
param(
    [int]$BizPort = 18080,
    [int]$AiPort = 18081,
    [int]$Samples = 30,
    [int]$ConcurrentRequests = 40,
    [int]$Concurrency = 4,
    [int]$AiSamples = 5,
    [int]$AiBusySamples = 5,
    [int]$StartupTimeoutSeconds = 240,
    [int]$HttpTimeoutSeconds = 90,
    [string]$RepoRoot = '',
    [string]$ReportPath = '',
    [switch]$SkipBuild,
    [switch]$UseCachedJars,
    [switch]$KeepProcesses,
    [switch]$SkipAiDegraded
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
$script:Samples = $Samples
$script:ConcurrentRequests = $ConcurrentRequests
$script:Concurrency = $Concurrency
$script:AiSamples = $AiSamples
$script:AiBusySamples = $AiBusySamples
$script:StartupTimeoutSeconds = $StartupTimeoutSeconds
$script:HttpTimeoutSeconds = $HttpTimeoutSeconds
$script:LogDir = Join-Path $env:TEMP 'm4-perf'
New-Item -ItemType Directory -Force -Path $script:LogDir | Out-Null
$script:PerfLogPath = Join-Path $script:LogDir ("perf-$($script:RunStamp).log")
$script:BuildLog = Join-Path $script:LogDir ("build-business-$($script:RunStamp).log")
$script:AiBuildLog = Join-Path $script:LogDir ("build-ai-service-$($script:RunStamp).log")
$script:AiOutLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).out.log")
$script:AiErrLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).err.log")
$script:BizOutLog = Join-Path $script:LogDir ("business-$($script:RunStamp).out.log")
$script:BizErrLog = Join-Path $script:LogDir ("business-$($script:RunStamp).err.log")
$script:RawSamplesPath = Join-Path $script:LogDir ("samples-$($script:RunStamp).json")
if ([string]::IsNullOrWhiteSpace($ReportPath)) {
    $ReportPath = Join-Path $script:RepoRoot 'docs\evidence\M4-perf.md'
}
$script:ReportPath = $ReportPath

$script:AiProc = $null
$script:BizProc = $null
$script:AiStartedByScript = $false
$script:BizStartedByScript = $false
$script:AiStoppedForDegraded = $false
$script:Http = $null
$script:TeacherToken = ''
$script:CourseIds = @()
$script:ChatCourseId = 0
$script:AiQuestion = '二叉树的层序遍历如何实现？如果需要按层处理，应该怎样改造队列循环？'
$script:EnvInfo = [ordered]@{}
$script:GitSnapshot = [ordered]@{}
$script:SchemaInfo = [ordered]@{}
$script:BuildInfo = [ordered]@{}
$script:AiBuildInfo = [ordered]@{}
$script:AiStartupSeconds = $null
$script:BizStartupSeconds = $null
$script:PortsBefore = [ordered]@{}
$script:PortsAfter = [ordered]@{}
$script:Phases = @()
$script:AiSamplesDetail = @()
$script:AiBusySamplesDetail = @()
$script:AiBusyCoreReadStats = $null
$script:Cleanup = [ordered]@{}
$script:Fatal = ''
$script:RunNotes = @()

# ---------------------------------------------------------------------------
# 基础函数
# ---------------------------------------------------------------------------
function Write-Log {
    param([string]$Message)
    $line = "[perf] $Message"
    Write-Host $line
    try {
        [System.IO.File]::AppendAllText(
            $script:PerfLogPath, $line + "`n", [System.Text.UTF8Encoding]::new($false))
    } catch { }
}

function Write-Section {
    param([string]$Title)
    Write-Log ''
    Write-Log "==== $Title ===="
}

function Assert-Perf {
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
    <# 通用 HTTP 客户端（复用连接）；返回 { httpStatus; payload; text; latencyMs; error }，不抛业务异常。 #>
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
    <# ai-service 内部签名 GET（健康检查用；密钥只来自环境变量，不打印）。 #>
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

# ---------------------------------------------------------------------------
# 统计函数（nearest-rank 分位）
# ---------------------------------------------------------------------------
function Get-Percentile {
    param([double[]]$Values, [double]$Percentile)
    if ($null -eq $Values -or $Values.Count -eq 0) { return $null }
    $sorted = @($Values | Sort-Object)
    $rank = [int][Math]::Ceiling($Percentile * $sorted.Count) - 1
    if ($rank -lt 0) { $rank = 0 }
    if ($rank -ge $sorted.Count) { $rank = $sorted.Count - 1 }
    return [double]$sorted[$rank]
}

function Get-Stats {
    param([object[]]$Samples)
    $list = @($Samples)
    $ok = @($list | Where-Object { [int]$_.status -eq 200 })
    $okLatency = [double[]]@($ok | ForEach-Object { [double]$_.elapsedMs })
    $errors = $list.Count - $ok.Count
    $errorRate = if ($list.Count -gt 0) { [Math]::Round(100.0 * $errors / $list.Count, 2) } else { 100.0 }
    return [ordered]@{
        count      = $list.Count
        ok         = $ok.Count
        errors     = $errors
        error_rate = $errorRate
        min_ms     = if ($okLatency.Count -gt 0) { [double]($okLatency | Measure-Object -Minimum).Minimum } else { $null }
        p50_ms     = Get-Percentile -Values $okLatency -Percentile 0.50
        p95_ms     = Get-Percentile -Values $okLatency -Percentile 0.95
        max_ms     = if ($okLatency.Count -gt 0) { [double]($okLatency | Measure-Object -Maximum).Maximum } else { $null }
        mean_ms    = if ($okLatency.Count -gt 0) { [Math]::Round([double]($okLatency | Measure-Object -Average).Average, 1) } else { $null }
        error_detail = @($list | Where-Object { [int]$_.status -ne 200 } |
                ForEach-Object { [ordered]@{ index = $_.index; status = $_.status; error = $_.error; elapsed_ms = $_.elapsedMs } })
    }
}

# ---------------------------------------------------------------------------
# 并发 GET 采样器（C# 内存编译；每样本独立计时，含读响应体）
# ---------------------------------------------------------------------------
$harnessSource = @'
using System;
using System.Diagnostics;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Threading;
using System.Threading.Tasks;

namespace CampusLearnPerf
{
    public class PerfSample
    {
        public int Index;
        public int Status;
        public long ElapsedMs;
        public int BodyLength;
        public string Error = "";
    }

    public class PerfHarness
    {
        public static PerfSample[] RunGet(string[] urls, int count, int concurrency, int timeoutMs, string bearerToken)
        {
            if (urls == null || urls.Length == 0) throw new ArgumentException("urls empty");
            int conc = Math.Max(1, concurrency);
            var handler = new HttpClientHandler();
            handler.UseProxy = false;
            handler.MaxConnectionsPerServer = conc;
            var client = new HttpClient(handler);
            client.Timeout = TimeSpan.FromMilliseconds(timeoutMs);
            if (!string.IsNullOrEmpty(bearerToken))
            {
                client.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", bearerToken);
            }
            var results = new PerfSample[count];
            var sem = new SemaphoreSlim(conc, conc);
            var tasks = new Task[count];
            for (int i = 0; i < count; i++)
            {
                int idx = i;
                string url = urls[idx % urls.Length];
                tasks[idx] = Task.Run(async () =>
                {
                    await sem.WaitAsync().ConfigureAwait(false);
                    var sample = new PerfSample { Index = idx };
                    var sw = Stopwatch.StartNew();
                    try
                    {
                        using (var resp = await client.GetAsync(url).ConfigureAwait(false))
                        {
                            var body = await resp.Content.ReadAsByteArrayAsync().ConfigureAwait(false);
                            sample.Status = (int)resp.StatusCode;
                            sample.BodyLength = body.Length;
                        }
                    }
                    catch (Exception ex)
                    {
                        sample.Status = 0;
                        sample.Error = ex.GetType().Name +
                            (ex.InnerException != null ? ":" + ex.InnerException.GetType().Name : "");
                    }
                    finally
                    {
                        sw.Stop();
                        sample.ElapsedMs = sw.ElapsedMilliseconds;
                        sem.Release();
                    }
                    results[idx] = sample;
                });
            }
            Task.WaitAll(tasks);
            client.Dispose();
            handler.Dispose();
            return results;
        }
    }
}
'@
if (-not ('CampusLearnPerf.PerfHarness' -as [type])) {
    Add-Type -TypeDefinition $harnessSource -ErrorAction Stop
}

function Invoke-SamplePhase {
    <# 调用 C# 采样器；返回结构化阶段结果（含统计）。 #>
    param(
        [Parameter(Mandatory)][string]$Id,
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][string[]]$Urls,
        [Parameter(Mandatory)][int]$Count,
        [Parameter(Mandatory)][int]$Concurrency,
        [string]$Token = '',
        [double]$TargetP95Ms = 0,
        [string]$Note = '',
        [string]$Auth = '公开'
    )
    # 预热 1 次（不计入样本；建立连接池）
    $warmup = Invoke-Http -Method GET -Url $Urls[0] -Token $Token
    Write-Log ("阶段 {0} 预热：HTTP={1} {2}ms（不计入样本）" -f $Id, $warmup.httpStatus, $warmup.latencyMs)
    Assert-Perf ($warmup.httpStatus -eq 200) "阶段 $Id 预热请求失败：HTTP=$($warmup.httpStatus)"
    $swPhase = [System.Diagnostics.Stopwatch]::StartNew()
    $raw = [CampusLearnPerf.PerfHarness]::RunGet(
        [string[]]$Urls, $Count, $Concurrency, ($script:HttpTimeoutSeconds * 1000), $Token)
    $swPhase.Stop()
    $samples = @()
    foreach ($item in $raw) {
        $samples += [pscustomobject]@{
            index     = [int]$item.Index
            status    = [int]$item.Status
            elapsedMs = [int]$item.ElapsedMs
            error     = [string]$item.Error
            bodyLen   = [int]$item.BodyLength
        }
    }
    $stats = Get-Stats -Samples $samples
    $stats['id'] = $Id
    $stats['name'] = $Name
    $stats['urls'] = $Urls
    $stats['concurrency'] = $Concurrency
    $stats['target_p95_ms'] = $TargetP95Ms
    $stats['note'] = $Note
    $stats['auth'] = $Auth
    $stats['wall_ms'] = [int]$swPhase.ElapsedMilliseconds
    $stats['samples'] = $samples
    $verdict = if ($TargetP95Ms -gt 0) {
        if ($null -ne $stats.p95_ms -and [double]$stats.p95_ms -lt $TargetP95Ms -and $stats.error_rate -eq 0) { 'PASS' } else { 'FAIL' }
    } else { 'N/A' }
    $stats['verdict'] = $verdict
    $script:Phases += $stats
    Write-Log ("阶段 {0}：n={1} 并发={2} 错误={3} min={4}ms P50={5}ms P95={6}ms max={7}ms 墙钟={8}ms → {9}" -f
        $Id, $stats.count, $Concurrency, $stats.errors, $stats.min_ms, $stats.p50_ms, $stats.p95_ms,
        $stats.max_ms, $stats.wall_ms, $verdict)
    return $stats
}

# ---------------------------------------------------------------------------
# 只读数据库计数（密码只经环境变量，不打印）
# ---------------------------------------------------------------------------
function Invoke-MySqlScalar {
    param([Parameter(Mandatory)][string]$Sql)
    $mysqlCmd = Get-Command 'mysql' -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($null -eq $mysqlCmd) { throw '未找到 mysql CLI' }
    $env:MYSQL_PWD = $env:DB_PASSWORD
    try {
        $raw = & $mysqlCmd.Source -h $env:DB_HOST -P $env:DB_PORT -u $env:DB_USER -D $env:DB_NAME `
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
    if ($lines.Count -eq 0) { return '' }
    return [string]$lines[0]
}

function Invoke-PgScalar {
    param([Parameter(Mandatory)][string]$Sql)
    $psqlPath = 'D:\PostgreSQL18\bin\psql.exe'
    if (-not (Test-Path -LiteralPath $psqlPath)) {
        $cmd = Get-Command 'psql' -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($null -eq $cmd) { throw '未找到 psql' }
        $psqlPath = $cmd.Source
    }
    $pgUri = [uri]($env:PG_URL -replace '^jdbc:postgresql://', 'postgresql://')
    $dbPort = if ($pgUri.Port -gt 0) { $pgUri.Port } else { 5432 }
    $env:PGPASSWORD = $env:PG_PASSWORD
    try {
        $raw = & $psqlPath -h $pgUri.Host -p $dbPort -d $pgUri.AbsolutePath.TrimStart('/') `
            -U $env:PG_USER -t -A --no-psqlrc -c $Sql 2>&1
        $exitCode = $LASTEXITCODE
    } finally {
        Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    }
    $lines = @($raw | ForEach-Object { ([string]$_).Trim() } | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
    if ($exitCode -ne 0) {
        throw "psql 查询失败（exit=$exitCode）：$(Format-Cell (($lines -join ' / ')) 300)"
    }
    if ($lines.Count -eq 0) { return '' }
    return [string]$lines[0]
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
    Assert-Perf (Test-Path -LiteralPath $mvnwCmd) "缺少 mvnw.cmd：$mvnwCmd"
    $mvnArgs = @('-pl', 'campuslearn-core', 'clean', 'package')
    Write-Log "构建命令: `"$mvnwCmd`" $($mvnArgs -join ' ')"
    $buildStart = Get-Date
    $buildLines = & $mvnwCmd @mvnArgs 2>&1 | Tee-Object -FilePath $script:BuildLog
    $buildExit = $LASTEXITCODE
    $buildEnd = Get-Date
    $duration = [int]($buildEnd - $buildStart).TotalSeconds
    $buildText = ($buildLines | Out-String)
    $buildOk = ($buildExit -eq 0) -and $buildText.Contains('BUILD SUCCESS')
    $jarFile = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'campuslearn-core\target') `
        -Filter 'campuslearn-core-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    Assert-Perf $buildOk "业务构建失败（exit=$buildExit，见 $($script:BuildLog)）"
    Assert-Perf ($null -ne $jarFile) '未找到构建产物 campuslearn-core-*.jar'
    $testSummary = Invoke-ParseSurefire -LogPath $script:BuildLog
    Assert-Perf ($null -ne $testSummary) '未能从业务构建日志解析 Tests run 汇总（不得以 n/a 充当测试证据）'
    # G5 MAJ-01：默认模式必须使用本次运行重新构建的 jar，禁止旧缓存 jar 冒充 HEAD 产物
    $freshBuild = ($jarFile.LastWriteTime -ge $buildStart.AddSeconds(-10))
    Assert-Perf $freshBuild ("业务 jar 非本次构建产物（jar 构建于 {0}，本次构建开始于 {1}）；默认模式禁止复用旧 jar" -f
        $jarFile.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'), $buildStart.ToString('yyyy-MM-dd HH:mm:ss'))
    $script:BuildInfo = [ordered]@{
        skipped          = $false
        command          = '.\mvnw.cmd -pl campuslearn-core clean package（全测试，禁止 skip）'
        exit_code        = $buildExit
        duration_seconds = $duration
        build_started_at = $buildStart.ToString('yyyy-MM-dd HH:mm:ss zzz')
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
    Assert-Perf (Test-Path -LiteralPath $aiMvnw) "缺少 ai-service mvnw.cmd：$aiMvnw"
    Write-Log "构建命令: cd ai-service; `"$aiMvnw`" clean package"
    $buildStart = Get-Date
    Push-Location (Join-Path $script:RepoRoot 'ai-service')
    try {
        $buildLines = & $aiMvnw clean package 2>&1 | Tee-Object -FilePath $script:AiBuildLog
        $buildExit = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    $buildEnd = Get-Date
    $duration = [int]($buildEnd - $buildStart).TotalSeconds
    $buildText = ($buildLines | Out-String)
    $buildOk = ($buildExit -eq 0) -and $buildText.Contains('BUILD SUCCESS')
    $jarFile = Get-ChildItem -LiteralPath (Join-Path $script:RepoRoot 'ai-service\target') `
        -Filter 'ai-service-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|original' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    Assert-Perf $buildOk "ai-service 构建失败（exit=$buildExit，见 $($script:AiBuildLog)）"
    Assert-Perf ($null -ne $jarFile) '未找到构建产物 ai-service-*.jar'
    $testSummary = Invoke-ParseSurefire -LogPath $script:AiBuildLog
    Assert-Perf ($null -ne $testSummary) '未能从 ai-service 构建日志解析 Tests run 汇总（不得以 n/a 充当测试证据）'
    $freshBuild = ($jarFile.LastWriteTime -ge $buildStart.AddSeconds(-10))
    Assert-Perf $freshBuild ("ai-service jar 非本次构建产物（jar 构建于 {0}，本次构建开始于 {1}）；默认模式禁止复用旧 jar" -f
        $jarFile.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'), $buildStart.ToString('yyyy-MM-dd HH:mm:ss'))
    $script:AiBuildInfo = [ordered]@{
        skipped          = $false
        command          = 'cd ai-service; .\mvnw.cmd clean package（全测试，禁止 skip）'
        exit_code        = $buildExit
        duration_seconds = $duration
        build_started_at = $buildStart.ToString('yyyy-MM-dd HH:mm:ss zzz')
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
    <# -SkipBuild 时取 target jar → 复制到缓存与本次运行目录，避免并行 Agent 的 clean 构建中途替换/删除 jar 导致启动失败。
       -PreferCache：优先使用缓存目录中已固定（HEAD 构建）的 jar，避免被并行构建产物污染。 #>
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
    if ($null -eq $jar) {
        $jar = Get-ExistingJar -ModuleDir $ModuleDir -Filter $Filter
    }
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
    param([string]$JarPath)
    $javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
    $argLine = '-jar "' + $JarPath + '" --spring.profiles.active=local --server.port=' + $script:AiPort
    Write-Log "启动 ai-service: `"$javaExe`" $argLine"
    $script:AiProc = Start-Process -FilePath $javaExe -ArgumentList $argLine `
        -WorkingDirectory $script:RepoRoot `
        -RedirectStandardOutput $script:AiOutLog -RedirectStandardError $script:AiErrLog `
        -PassThru -WindowStyle Hidden
    $script:AiStartedByScript = $true
    Write-Log "ai-service 已启动 pid=$($script:AiProc.Id)，日志: $($script:AiOutLog)"
    $start = Get-Date
    $deadline = (Get-Date).AddSeconds($script:StartupTimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if ($script:AiProc.HasExited) {
            throw "ai-service 进程提前退出 exitCode=$($script:AiProc.ExitCode)"
        }
        if (Test-PortListening -Port $script:AiPort) {
            $probe = Invoke-SignedGet -Path '/internal/v1/health' -TraceId "m4-perf-health-$($script:RunStamp)"
            if ($probe.httpStatus -eq 200 -and $null -ne $probe.payload -and
                [int]$probe.payload.code -eq 0 -and
                [string](Get-Prop (Get-Prop $probe.payload 'data') 'status') -ne 'DOWN') {
                $script:AiStartupSeconds = [int]((Get-Date) - $start).TotalSeconds
                Write-Log ("ai-service 就绪（{0}s）：签名 health status={1}，dashscope configured={2}，circuitState={3}" -f
                    $script:AiStartupSeconds,
                    (Get-Prop (Get-Prop $probe.payload 'data') 'status'),
                    (Get-Prop (Get-Prop (Get-Prop (Get-Prop $probe.payload 'data') 'components') 'dashscope') 'configured'),
                    (Get-Prop (Get-Prop (Get-Prop (Get-Prop $probe.payload 'data') 'components') 'dashscope') 'circuitState'))
                return $probe
            }
        }
        Start-Sleep -Milliseconds 800
    }
    throw "ai-service 在 $($script:StartupTimeoutSeconds)s 内未就绪"
}

function Wait-BizReady {
    $deadline = (Get-Date).AddSeconds($script:StartupTimeoutSeconds)
    $start = Get-Date
    while ((Get-Date) -lt $deadline) {
        if ($null -ne $script:BizProc -and $script:BizProc.HasExited) {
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
                Write-Log ("业务单体就绪（{0}s）：/actuator/health status=UP；公网地址 http://127.0.0.1:{1}" -f
                    $script:BizStartupSeconds, $script:BizPort)
                return $probe
            }
        }
        Start-Sleep -Milliseconds 800
    }
    throw "业务单体在 $($script:StartupTimeoutSeconds)s 内未就绪"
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
    return (Wait-BizReady)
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
# AI 答疑采样（真实 DashScope；解析 fallback/citations/confidence/traceId）
# ---------------------------------------------------------------------------
function Invoke-AiChatSample {
    param([int]$Index, [switch]$ExpectBusy)
    $body = [ordered]@{
        question = $script:AiQuestion
        courseId = $script:ChatCourseId
        stream   = $false
    } | ConvertTo-Json -Compress -Depth 5
    $response = Invoke-Http -Method POST -Url "http://127.0.0.1:$($script:BizPort)/api/v1/ai/chat" `
        -Token $script:TeacherToken -JsonBody $body
    $data = Get-Prop $response.payload 'data'
    $citations = @(Get-Prop $data 'citations')
    $record = [ordered]@{
        index         = $Index
        http_status   = $response.httpStatus
        code          = Get-Prop $response.payload 'code'
        latency_ms    = $response.latencyMs
        fallback      = Get-Prop $data 'fallback'
        fallback_type = Get-Prop $data 'fallbackType'
        confidence    = Get-Prop $data 'confidence'
        citations     = $citations.Count
        answer_len    = if ($null -ne (Get-Prop $data 'answer')) { ([string](Get-Prop $data 'answer')).Length } else { 0 }
        trace_id      = [string](Get-Prop $response.payload 'traceId')
        error         = $response.error
    }
    if ($ExpectBusy) {
        $record['expect_ai_busy_ok'] =
        ($response.httpStatus -eq 200) -and ($record.fallback -eq $true) -and
        ($record.fallback_type -eq 'AI_BUSY') -and ($citations.Count -eq 0)
    }
    return [pscustomobject]$record
}

# ===========================================================================
# 主流程
# ===========================================================================
Write-Section '0/9 环境预检'
$mvnEnv = Join-Path $script:RepoRoot 'scripts\mvn-env.ps1'
Assert-Perf (Test-Path -LiteralPath $mvnEnv) "缺少环境脚本：$mvnEnv"
. $mvnEnv | Out-Null
$requiredEnvNames = @(
    'DEV_TEACHER_PASSWORD', 'INTERNAL_SIGN_SECRET', 'DASHSCOPE_API_KEY',
    'DB_HOST', 'DB_PORT', 'DB_NAME', 'DB_USER', 'DB_PASSWORD',
    'REDIS_HOST', 'REDIS_PORT', 'PG_URL', 'PG_USER', 'PG_PASSWORD'
)
foreach ($name in $requiredEnvNames) {
    $value = [Environment]::GetEnvironmentVariable($name, 'Process')
    Assert-Perf (-not [string]::IsNullOrWhiteSpace($value)) "环境变量 $name 未注入（.env.local）"
}
$javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
Assert-Perf (Test-Path -LiteralPath $javaExe) "未找到 java：$javaExe"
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
Assert-Perf (-not $script:PortsBefore.biz_port) "端口 $($script:BizPort) 已被占用；请先停止残留业务实例（本脚本不会杀未知进程）"
Assert-Perf (-not $script:PortsBefore.ai_port) "端口 $($script:AiPort) 已被占用；请先停止残留 ai-service"
Assert-Perf $script:PortsBefore.mysql 'MySQL 3306 未监听'
Assert-Perf $script:PortsBefore.redis 'Redis 6379 未监听'
Assert-Perf $script:PortsBefore.pg 'PG 5432 未监听'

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
    ps_version        = $PSVersionTable.PSVersion.ToString()
    os                = if ($null -ne $osInfo) { [string]$osInfo.Caption } else { '' }
    cpu               = if ($null -ne $cpuInfo) { [string]$cpuInfo } else { '' }
    ram_gb            = $ramGb
    java_home         = $env:JAVA_HOME
    java_version      = [string]$javaVersion
    repo_root         = $script:RepoRoot
    biz_port          = $script:BizPort
    ai_port           = $script:AiPort
    custom_ai_base_url = "http://127.0.0.1:$($script:AiPort)"
    password_envs     = 'DEV_TEACHER_PASSWORD / DB_PASSWORD / PG_PASSWORD / INTERNAL_SIGN_SECRET / DASHSCOPE_API_KEY（已注入，不打印）'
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

# ---------------------------------------------------------------------------
# 1) 构建 jar
# ---------------------------------------------------------------------------
try {
Write-Section '1/9 构建 jar（全测试，禁止 skip）'
$bizJarPath = ''
$aiJarPath = ''
if ($SkipBuild) {
    Write-Log 'SkipBuild：跳过构建（仅调试，正式证据必须完整构建）'
    $bizJarPick = Get-StableJarCopy -ModuleDir 'campuslearn-core\target' -Filter 'campuslearn-core-*.jar' -Label '业务' -PreferCache:$UseCachedJars
    $aiJarPick = Get-StableJarCopy -ModuleDir 'ai-service\target' -Filter 'ai-service-*.jar' -Label 'ai-service' -PreferCache:$UseCachedJars
    $bizJar = $bizJarPick.Original
    $aiJar = $aiJarPick.Original
    $bizJarPath = $bizJarPick.RunPath
    $aiJarPath = $aiJarPick.RunPath
    $script:BuildInfo = [ordered]@{
        skipped          = $true
        command          = '.\mvnw.cmd -pl campuslearn-core clean package（被 -SkipBuild 跳过）'
        exit_code        = $null
        duration_seconds = 0
        build_started_at = 'n/a'
        build_finished_at = 'n/a'
        build_success    = $null
        fresh_build      = $false
        jar_predates_run = ($bizJar.LastWriteTime -lt $script:RunStart)
        test_summary     = $null
        jar_path         = $bizJar.FullName
        jar_run_path     = $bizJarPath
        jar_source       = $bizJarPick.Source
        jar_size_mb      = [Math]::Round($bizJar.Length / 1MB, 1)
        jar_built_at     = $bizJar.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss')
        jar_sha256       = (Get-FileHash -LiteralPath $bizJar.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        log              = '(skipped)'
    }
    $script:AiBuildInfo = [ordered]@{
        skipped          = $true
        command          = 'cd ai-service; .\mvnw.cmd clean package（被 -SkipBuild 跳过）'
        exit_code        = $null
        duration_seconds = 0
        build_started_at = 'n/a'
        build_finished_at = 'n/a'
        build_success    = $null
        fresh_build      = $false
        jar_predates_run = ($aiJar.LastWriteTime -lt $script:RunStart)
        test_summary     = $null
        jar_path         = $aiJar.FullName
        jar_run_path     = $aiJarPath
        jar_source       = $aiJarPick.Source
        jar_size_mb      = [Math]::Round($aiJar.Length / 1MB, 1)
        jar_built_at     = $aiJar.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss')
        jar_sha256       = (Get-FileHash -LiteralPath $aiJar.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        log              = '(skipped)'
    }
    Write-Log ("复用既有业务 jar：{0}（构建于 {1}）" -f $bizJar.Name, $script:BuildInfo.jar_built_at)
    Write-Log ("复用既有 ai-service jar：{0}（构建于 {1}）" -f $aiJar.Name, $script:AiBuildInfo.jar_built_at)
} else {
    $bizJarPath = Build-BusinessJar
    $aiJarPath = Build-AiJar
}

# ---------------------------------------------------------------------------
# 2) 数据量（只读）
# ---------------------------------------------------------------------------
Write-Section '2/9 数据量采样（MySQL/PG 只读计数）'
try {
    $counts = (Invoke-MySqlScalar -Sql @"
SELECT CONCAT(
  (SELECT COUNT(*) FROM users), '|',
  (SELECT COUNT(*) FROM courses), '|',
  (SELECT COUNT(*) FROM courses WHERE status='ON_SHELF'), '|',
  (SELECT COUNT(*) FROM orders), '|',
  (SELECT COUNT(*) FROM learning_enrollments), '|',
  (SELECT COUNT(*) FROM learning_chapter_progress)
);
"@)
    $parts = ([string]$counts).Split('|')
    $script:SchemaInfo['mysql'] = [ordered]@{
        users                    = [int]$parts[0]
        courses                  = [int]$parts[1]
        courses_on_shelf         = [int]$parts[2]
        orders                   = [int]$parts[3]
        learning_enrollments     = [int]$parts[4]
        learning_chapter_progress = [int]$parts[5]
    }
    Write-Log ("MySQL 数据量：users={0} courses={1}（上架 {2}）orders={3} enrollments={4} progress={5}" -f
        $parts[0], $parts[1], $parts[2], $parts[3], $parts[4], $parts[5])
} catch {
    $script:SchemaInfo['mysql'] = [ordered]@{ error = (Format-Cell $_.Exception.Message 300) }
    Write-Log "MySQL 数据量采样失败：$(Format-Cell $_.Exception.Message 200)"
}
try {
    $pgCounts = (Invoke-PgScalar -Sql @"
SELECT CONCAT(
  (SELECT COUNT(*) FROM rag_documents), '|',
  (SELECT COUNT(*) FROM rag_chunks), '|',
  (SELECT COUNT(*) FROM faq_entries), '|',
  (SELECT COUNT(*) FROM low_confidence_queries)
);
"@)
    $pgParts = ([string]$pgCounts).Split('|')
    $script:SchemaInfo['pg'] = [ordered]@{
        rag_documents          = [int]$pgParts[0]
        rag_chunks             = [int]$pgParts[1]
        faq_entries            = [int]$pgParts[2]
        low_confidence_queries = [int]$pgParts[3]
    }
    Write-Log ("PG 数据量：rag_documents={0} rag_chunks={1} faq_entries={2} low_confidence_queries={3}" -f
        $pgParts[0], $pgParts[1], $pgParts[2], $pgParts[3])
} catch {
    $script:SchemaInfo['pg'] = [ordered]@{ error = (Format-Cell $_.Exception.Message 300) }
    Write-Log "PG 数据量采样失败：$(Format-Cell $_.Exception.Message 200)"
}

# ---------------------------------------------------------------------------
# 3) 启动服务
# ---------------------------------------------------------------------------
Write-Section "3/9 启动 ai-service（$($script:AiPort)）与业务单体（$($script:BizPort)）"
    $null = Start-AiService -JarPath $aiJarPath
    $null = Start-Business -JarPath $bizJarPath

    # -----------------------------------------------------------------------
    # 4) 登录 + 取采样 URL 集合
    # -----------------------------------------------------------------------
    Write-Section '4/9 登录 teacher_dev + 生成采样 URL 集合'
    $loginBody = [ordered]@{
        account  = 'teacher_dev'
        password = [Environment]::GetEnvironmentVariable('DEV_TEACHER_PASSWORD', 'Process')
    } | ConvertTo-Json -Compress
    $login = Invoke-Http -Method POST -Url "http://127.0.0.1:$($script:BizPort)/api/v1/auth/login" -JsonBody $loginBody
    Assert-Perf ($login.httpStatus -eq 200 -and $null -ne $login.payload -and [int]$login.payload.code -eq 0) `
        "teacher_dev 登录失败：HTTP=$($login.httpStatus)"
    $script:TeacherToken = [string](Get-Prop (Get-Prop $login.payload 'data') 'token')
    Assert-Perf (-not [string]::IsNullOrWhiteSpace($script:TeacherToken)) 'teacher_dev 登录响应缺少 token'
    Write-Log ("teacher_dev 登录成功：userId={0} role={1} token=<redacted len={2}> traceId={3}" -f
        (Get-Prop (Get-Prop (Get-Prop $login.payload 'data') 'user') 'userId'),
        (Get-Prop (Get-Prop (Get-Prop $login.payload 'data') 'user') 'role'),
        $script:TeacherToken.Length, (Get-Prop $login.payload 'traceId'))

    # 课程列表（匿名公开）- 取 ON_SHELF 课程 id 供详情采样
    $courseList = Invoke-Http -Method GET -Url "http://127.0.0.1:$($script:BizPort)/api/v1/courses?page=1&pageSize=20&sort=hot"
    Assert-Perf ($courseList.httpStatus -eq 200 -and [int]$courseList.payload.code -eq 0) `
        "GET /api/v1/courses 失败：HTTP=$($courseList.httpStatus)"
    $courseRecords = @(Get-Prop (Get-Prop $courseList.payload 'data') 'records')
    Assert-Perf ($courseRecords.Count -gt 0) '课程列表为空，无法采样课程详情'
    $script:CourseIds = @($courseRecords | ForEach-Object { [long](Get-Prop $_ 'courseId') } |
            Select-Object -First 5)
    $courseTotal = Get-Prop (Get-Prop $courseList.payload 'data') 'total'
    Write-Log ("课程列表：total={0}，采样详情 courseIds={1}" -f $courseTotal, ($script:CourseIds -join ','))

    # 我的学习（需登录）
    $learning = Invoke-Http -Method GET -Url "http://127.0.0.1:$($script:BizPort)/api/v1/learning/courses?page=1&pageSize=10" -Token $script:TeacherToken
    Assert-Perf ($learning.httpStatus -eq 200 -and [int]$learning.payload.code -eq 0) `
        "GET /api/v1/learning/courses 失败：HTTP=$($learning.httpStatus)"
    $learningRecords = @(Get-Prop (Get-Prop $learning.payload 'data') 'records')
    $accessible = @($learningRecords | ForEach-Object { [long](Get-Prop $_ 'courseId') })
    $script:ChatCourseId = if ($accessible -contains 2) { 2 } elseif ($accessible.Count -gt 0) { [long]$accessible[0] } else { 0 }
    Write-Log ("teacher 学习档案 {0} 门：courseIds={1}；AI 采样 courseId={2}" -f
        $accessible.Count, ($accessible -join ','), $script:ChatCourseId)

    # 推荐（需登录）
    $recommend = Invoke-Http -Method GET -Url "http://127.0.0.1:$($script:BizPort)/api/v1/recommendations?scene=HOME&limit=5" -Token $script:TeacherToken
    Assert-Perf ($recommend.httpStatus -eq 200 -and [int]$recommend.payload.code -eq 0) `
        "GET /api/v1/recommendations 失败：HTTP=$($recommend.httpStatus)"
    $recItems = @(Get-Prop (Get-Prop $recommend.payload 'data') 'items')
    Write-Log ("推荐可用：items={0}，explainAvailable={1}" -f
        $recItems.Count, (Get-Prop (Get-Prop $recommend.payload 'data') 'explainAvailable'))

    # -----------------------------------------------------------------------
    # 5) 普通读采样（串行 + 轻并发）
    # -----------------------------------------------------------------------
    Write-Section '5/9 普通读采样（串行 + 轻并发；目标 P95 < 300ms）'
    $biz = "http://127.0.0.1:$($script:BizPort)"
    $courseUrls = @($script:CourseIds | ForEach-Object { "$biz/api/v1/courses/$_" })
    Assert-Perf ($courseUrls.Count -gt 0) '课程详情 URL 为空'

    $null = Invoke-SamplePhase -Id 'R1' -Name '课程列表 GET /api/v1/courses' `
        -Urls @("$biz/api/v1/courses?page=1&pageSize=10&sort=hot") `
        -Count $script:Samples -Concurrency 1 -TargetP95Ms 300 `
        -Note '公开读；串行采样（并发=1）' -Auth '公开'
    $null = Invoke-SamplePhase -Id 'R2' -Name '课程详情 GET /api/v1/courses/{id}' `
        -Urls $courseUrls -Count $script:Samples -Concurrency 1 -TargetP95Ms 300 `
        -Note "公开读；轮询 courseIds $($script:CourseIds -join ',')（串行）" -Auth '公开'
    $null = Invoke-SamplePhase -Id 'R3' -Name '我的学习 GET /api/v1/learning/courses' `
        -Urls @("$biz/api/v1/learning/courses?page=1&pageSize=10") `
        -Count $script:Samples -Concurrency 1 -TargetP95Ms 300 -Token $script:TeacherToken `
        -Note '需登录（teacher_dev）；串行采样' -Auth '登录(teacher_dev)'
    $null = Invoke-SamplePhase -Id 'R4' -Name '推荐 GET /api/v1/recommendations?scene=HOME' `
        -Urls @("$biz/api/v1/recommendations?scene=HOME&limit=5") `
        -Count $script:Samples -Concurrency 1 -TargetP95Ms 300 -Token $script:TeacherToken `
        -Note '需登录；主响应不等待 LLM（异步解释缓存，M3 REC-03）' -Auth '登录(teacher_dev)'
    $null = Invoke-SamplePhase -Id 'R5' -Name "轻并发 GET /api/v1/courses（并发 $($script:Concurrency)）" `
        -Urls @("$biz/api/v1/courses?page=1&pageSize=10&sort=hot") `
        -Count $script:ConcurrentRequests -Concurrency $script:Concurrency -TargetP95Ms 300 `
        -Note "轻并发采样：并发 $($script:Concurrency)，总请求 $($script:ConcurrentRequests)" -Auth '公开'

    # -----------------------------------------------------------------------
    # 6) AI 答疑有限采样（真实 DashScope）
    # -----------------------------------------------------------------------
    Write-Section "6/9 AI 答疑有限采样（$($script:AiSamples) 次；真实 DashScope，控制费用）"
    for ($i = 1; $i -le $script:AiSamples; $i++) {
        $sample = Invoke-AiChatSample -Index $i
        $script:AiSamplesDetail += $sample
        Write-Log ("AI 样本 {0}：HTTP={1} {2}ms fallback={3} fallbackType={4} citations={5} confidence={6} traceId={7}" -f
            $i, $sample.http_status, $sample.latency_ms, $sample.fallback, $sample.fallback_type,
            $sample.citations, $sample.confidence, $sample.trace_id)
    }
    $aiLatency = [double[]]@($script:AiSamplesDetail | Where-Object { $_.http_status -eq 200 } |
            ForEach-Object { [double]$_.latency_ms })
    $aiStats = [ordered]@{
        count        = $script:AiSamplesDetail.Count
        ok           = @($script:AiSamplesDetail | Where-Object { $_.http_status -eq 200 }).Count
        p50_ms       = Get-Percentile -Values $aiLatency -Percentile 0.50
        p95_ms       = Get-Percentile -Values $aiLatency -Percentile 0.95
        fallback_cnt = @($script:AiSamplesDetail | Where-Object { $_.fallback -eq $true }).Count
        citation_cnt = @($script:AiSamplesDetail | Where-Object { $_.citations -gt 0 }).Count
    }
    Write-Log ("AI 答疑统计：n={0} P50={1}ms P95={2}ms 兜底={3} 有引用={4}" -f
        $aiStats.count, $aiStats.p50_ms, $aiStats.p95_ms, $aiStats.fallback_cnt, $aiStats.citation_cnt)

    # -----------------------------------------------------------------------
    # 7) AI 降级链路（停 ai-service）：AI_BUSY + 核心读不受影响
    # -----------------------------------------------------------------------
    if (-not $SkipAiDegraded) {
        Write-Section '7/9 AI 降级采样（停 ai-service → AI_BUSY；核心读接口仍 200）'
        Stop-ScriptProcess -Process $script:AiProc -Name 'ai-service（降级演练）' -Port $script:AiPort
        $script:AiStoppedForDegraded = $true
        Start-Sleep -Seconds 2
        for ($i = 1; $i -le $script:AiBusySamples; $i++) {
            $sample = Invoke-AiChatSample -Index $i -ExpectBusy
            $script:AiBusySamplesDetail += $sample
            Write-Log ("AI 降级样本 {0}：HTTP={1} {2}ms fallback={3} fallbackType={4} citations={5} expect_ok={6} traceId={7}" -f
                $i, $sample.http_status, $sample.latency_ms, $sample.fallback, $sample.fallback_type,
                $sample.citations, $sample.expect_ai_busy_ok, $sample.trace_id)
        }
        $coreRead = Invoke-SamplePhase -Id 'R6' -Name 'AI 停机期间核心读 GET /api/v1/courses' `
            -Urls @("$biz/api/v1/courses?page=1&pageSize=10&sort=hot") `
            -Count 10 -Concurrency 1 -TargetP95Ms 300 `
            -Note '验证主站核心 API 不受 AI 故障影响（AC-M4-06）' -Auth '公开'
        $script:AiBusyCoreReadStats = $coreRead
    } else {
        Write-Log 'SkipAiDegraded：跳过 AI 降级采样（仅调试，正式证据不跳过）'
    }
} catch {
    $script:Fatal = $_.Exception.Message
    Write-Log "执行中断：$($script:Fatal)"
} finally {
    # -----------------------------------------------------------------------
    # 9) 进程清理
    # -----------------------------------------------------------------------
    Write-Section '9/9 进程清理并校验端口'
    if (-not $KeepProcesses) {
        Stop-ScriptProcess -Process $script:BizProc -Name 'business' -Port $script:BizPort
        Stop-ScriptProcess -Process $script:AiProc -Name 'ai-service' -Port $script:AiPort
        $script:PortsAfter = [ordered]@{
            biz_port  = (Test-PortListening -Port $script:BizPort)
            ai_port   = (Test-PortListening -Port $script:AiPort)
            port_8080 = (Test-PortListening -Port 8080)
            port_8081 = (Test-PortListening -Port 8081)
        }
        $script:Cleanup = [ordered]@{
            business_port_closed    = (-not $script:PortsAfter.biz_port)
            ai_port_closed          = (-not $script:PortsAfter.ai_port)
            port_8080_untouched     = $true
            port_8081_untouched     = $true
            port_8080_listening_after = $script:PortsAfter.port_8080
            port_8081_listening_after = $script:PortsAfter.port_8081
            kept_processes          = $false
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
    function Format-Ms($Value) {
        if ($null -eq $Value) { return 'n/a' }
        return ('{0:0.0}' -f [double]$Value)
    }
    function Format-Listen($Value) {
        if ($null -eq $Value) { return 'n/a' }
        if ($Value) { return 'LISTENING' }
        return 'CLOSED'
    }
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
    function Format-Num($Value) {
        if ($null -eq $Value) { return 'n/a' }
        return [string]$Value
    }

    $buildModeText = if ($script:BuildInfo.skipped -eq $true) {
        '**SKIPBUILD（-SkipBuild 调试模式；复用既有 jar，未重新构建/测试，不得作为 M4 正式证据）**'
    } else {
        '**FULL_BUILD（本次运行 clean package 全测试重新构建，无缓存 jar 复用）**'
    }

    # 原始样本落盘（JSON，便于二次分析；不含 Token/密码）
    $rawPayload = [ordered]@{
        generated_at = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz')
        command      = '.\scripts\perf-smoke.ps1'
        note         = 'Token/密码/密钥不落报告；AI 答案文本不落盘（仅记录长度/引用数）'
        git          = [ordered]@{
            head_full          = $script:GitSnapshot.head_full
            head_short         = $script:GitSnapshot.head_short
            head_commit_time   = $script:GitSnapshot.head_commit_time
            code_clean_vs_head = $script:GitSnapshot.code_clean_vs_head
        }
        builds       = [ordered]@{
            business = [ordered]@{
                skipped = $script:BuildInfo.skipped; build_success = $script:BuildInfo.build_success
                fresh_build = $script:BuildInfo.fresh_build
                build_started_at = $script:BuildInfo.build_started_at
                build_finished_at = $script:BuildInfo.build_finished_at
                tests = $script:BuildInfo.test_summary
                jar_sha256 = $script:BuildInfo.jar_sha256; jar_size_mb = $script:BuildInfo.jar_size_mb
                jar_built_at = $script:BuildInfo.jar_built_at
            }
            ai_service = [ordered]@{
                skipped = $script:AiBuildInfo.skipped; build_success = $script:AiBuildInfo.build_success
                fresh_build = $script:AiBuildInfo.fresh_build
                build_started_at = $script:AiBuildInfo.build_started_at
                build_finished_at = $script:AiBuildInfo.build_finished_at
                tests = $script:AiBuildInfo.test_summary
                jar_sha256 = $script:AiBuildInfo.jar_sha256; jar_size_mb = $script:AiBuildInfo.jar_size_mb
                jar_built_at = $script:AiBuildInfo.jar_built_at
            }
        }
        ports        = $script:PortsBefore
        phases       = @($script:Phases | ForEach-Object {
                [ordered]@{
                    id = $_.id; name = $_.name; concurrency = $_.concurrency; samples = $_.samples
                }
            })
        ai_samples      = $script:AiSamplesDetail
        ai_busy_samples = $script:AiBusySamplesDetail
    }
    [System.IO.File]::WriteAllText(
        $script:RawSamplesPath,
        (($rawPayload | ConvertTo-Json -Depth 12) + "`n"),
        [System.Text.UTF8Encoding]::new($false))

    Add-Line '# M4 性能压测报告（T4.6 / AC-M4-05）'
    Add-Line ''
    Add-Line '> 依据：`docs/spec/M4-hardening.md` §5.3 / AC-M4-05、`AGENTS.md` §7、`CampusLearn_AI_PRD.md` §7（普通读 P95 < 300ms；AI 答疑按 PRD 口径如实记录）。'
    if ($script:BuildInfo.skipped -eq $true) {
        Add-Line '> 方式：`scripts/perf-smoke.ps1` **-SkipBuild 调试模式（复用既有 jar，未重新构建/未跑测试；非 HEAD 构建产物证据，不得作为 M4 正式证据）** + 真实启动 + 真实 HTTP 采样；真实 MySQL 8 / PG(pgvector) / Redis / DashScope；不 mock、不伪造数据、不 git commit。'
    } else {
        Add-Line '> 方式：`scripts/perf-smoke.ps1` **默认全量构建（业务 `clean package` 与 ai-service `clean package`，全测试、禁止 skip，本次运行重新构建）+ 真实启动 ai-service/业务单体 + 真实 HTTP 采样**；真实 MySQL 8 / PG(pgvector) / Redis / DashScope；不 mock、不伪造数据、不 git commit。'
        Add-Line '> G5 MAJ-01 修复：本报告一律记录 `git rev-parse HEAD`、构建起止时间、业务/ai-service 测试数、jar SHA256/大小与端口环境（§1）；默认路径重新构建并断言 jar 构建时间晚于本次运行开始，禁止旧缓存 jar 代表 HEAD。'
    }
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
        (Format-Num $script:AiStartupSeconds), (Format-Num $script:BizStartupSeconds))
    Add-Line ("| 采样配置 | 普通读每接口 {0} 次（串行）+ 轻并发 {1} 次 / 并发 {2}；AI 答疑 {3} 次；AI 降级 {4} 次 |" -f
        $script:Samples, $script:ConcurrentRequests, $script:Concurrency, $script:AiSamples, $script:AiBusySamples)
    if (-not [string]::IsNullOrWhiteSpace($script:Fatal)) {
        Add-Line ("| 执行中断 | {0} |" -f (Format-Cell $script:Fatal 300))
    }
    if ($script:BuildInfo.skipped -eq $true) {
        Add-Line ("| 证据基线（-SkipBuild） | 复用既有 jar：业务构建于 {0}（来源={1}）、ai-service 构建于 {2}（来源={3}）；**未在本次运行构建/测试，不得作为 HEAD 构建产物证据**；如需合规证据须不带 -SkipBuild 重跑 |" -f
            $script:BuildInfo.jar_built_at, $script:BuildInfo.jar_source,
            $script:AiBuildInfo.jar_built_at, $script:AiBuildInfo.jar_source)
    }
    Add-Line ("| 原始样本/日志 | ``{0}``；日志目录 ``{1}`` |" -f $script:RawSamplesPath, $script:LogDir)
    Add-Line ''
    Add-Line '## 2. 环境与数据量'
    Add-Line ''
    Add-Line '| 项 | 值 |'
    Add-Line '| --- | --- |'
    Add-Line ("| 机器 | {0}；{1}；内存 {2} GB；本机同机 loopback 采样（未含网络/浏览器渲染） |" -f
        (Format-Cell ([string]$script:EnvInfo.os) 60), (Format-Cell ([string]$script:EnvInfo.cpu) 60), $script:EnvInfo.ram_gb)
    Add-Line ("| Runtime | PowerShell {0}；{1} |" -f $script:EnvInfo.ps_version, (Format-Cell ([string]$script:EnvInfo.java_version) 120))
    Add-Line ("| JDK | ``{0}``（JDK21 版本锁定） |" -f $script:EnvInfo.java_home)
    Add-Line ("| git 快照 | HEAD=``{0}``（full ``{1}``，提交时间 {2}）；未提交改动 {3} 条；业务/ai-service/pom 源码改动 {4} 条（只读；未 commit） |" -f
        $script:GitSnapshot.head_short, $script:GitSnapshot.head_full, $script:GitSnapshot.head_commit_time,
        $script:GitSnapshot.status_lines.Count, $script:GitSnapshot.code_status_lines.Count)
    if ($null -ne $script:SchemaInfo.mysql -and -not $script:SchemaInfo.mysql.Contains('error')) {
        $m = $script:SchemaInfo.mysql
        Add-Line ("| MySQL 业务数据量 | users={0}；courses={1}（上架 {2}）；orders={3}；learning_enrollments={4}；learning_chapter_progress={5} |" -f
            $m.users, $m.courses, $m.courses_on_shelf, $m.orders, $m.learning_enrollments, $m.learning_chapter_progress)
    } elseif ($null -ne $script:SchemaInfo.mysql) {
        Add-Line ("| MySQL 业务数据量 | 采样失败：{0} |" -f $script:SchemaInfo.mysql.error)
    }
    if ($null -ne $script:SchemaInfo.pg -and -not $script:SchemaInfo.pg.Contains('error')) {
        $p = $script:SchemaInfo.pg
        Add-Line ("| PG RAG 数据量 | rag_documents={0}；rag_chunks={1}；faq_entries={2}；low_confidence_queries={3} |" -f
            $p.rag_documents, $p.rag_chunks, $p.faq_entries, $p.low_confidence_queries)
    } elseif ($null -ne $script:SchemaInfo.pg) {
        Add-Line ("| PG RAG 数据量 | 采样失败：{0} |" -f $script:SchemaInfo.pg.error)
    }
    Add-Line ("| 中间件 | MySQL 3306 / Redis 6379 / PG(pgvector) 5432 均在执行前监听（.NET TcpClient 探测） |")
    Add-Line ("| 8080/8081 | 执行前 8080={0}、8081={1}（他人实例，本脚本全程未触碰） |" -f
        (Format-Listen $script:PortsBefore.port_8080), (Format-Listen $script:PortsBefore.port_8081))
    Add-Line ''
    Add-Line '## 3. 普通读接口结果（目标：P95 < 300ms）'
    Add-Line ''
    Add-Line '口径：客户端（同机 loopback）从发请求到读完响应体的耗时；nearest-rank 分位（P95 = 升序第 ⌈0.95·n⌉ 个样本）；错误样本（非 200/异常）计入错误率、不计入分位。'
    Add-Line ''
    Add-Line '| 阶段 | 接口 | 认证 | 样本数 | 并发 | 错误率 | min | **P50** | **P95** | max | 均值 | 墙钟耗时 | 目标 | 结论 |'
    Add-Line '| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |'
    $readPhases = @($script:Phases | Where-Object { $_.id -match '^R[1-6]$' })
    foreach ($phase in $readPhases) {
        $target = if ([double]$phase.target_p95_ms -gt 0) { "< $([int]$phase.target_p95_ms) ms" } else { '—' }
        Add-Line ("| {0} | {1} | {2} | {3} | {4} | {5}% | {6} | **{7}** | **{8}** | {9} | {10} | {11}ms | {12} | {13} |" -f
            $phase.id, (Format-Cell ([string]$phase.name) 60), $phase.auth, $phase.count, $phase.concurrency,
            $phase.error_rate, (Format-Ms $phase.min_ms), (Format-Ms $phase.p50_ms), (Format-Ms $phase.p95_ms),
            (Format-Ms $phase.max_ms), (Format-Ms $phase.mean_ms), $phase.wall_ms, $target, $phase.verdict)
    }
    if ($readPhases.Count -eq 0) {
        Add-Line '| — | 无普通读采样结果 | — | — | — | — | — | — | — | — | — | — | — | — |'
    }
    Add-Line ''
    $targetPhases = @($readPhases | Where-Object { [double]$_.target_p95_ms -gt 0 })
    $targetPass = @($targetPhases | Where-Object { $_.verdict -eq 'PASS' }).Count
    if ($targetPhases.Count -gt 0) {
        $overall = if ($targetPass -eq $targetPhases.Count) { 'PASS' } else { 'FAIL（如实记录）' }
        Add-Line ("**目标对比（AC-M4-05）**：{0}/{1} 个普通读阶段 P95 < 300ms 且错误率 0% → **{2}**。" -f
            $targetPass, $targetPhases.Count, $overall)
    }
    if ($readPhases.Count -gt 0) {
        $worst = ($readPhases | Sort-Object -Property { [double]$_.p95_ms } -Descending | Select-Object -First 1)
        if ($null -ne $worst) {
            Add-Line ("普通读最差 P95 = {0} ms（{1} / {2}）。" -f
                (Format-Ms $worst.p95_ms), $worst.id, (Format-Cell ([string]$worst.name) 60))
        }
    }
    Add-Line ''
    foreach ($phase in $readPhases) {
        $errorDetail = @($phase.error_detail)
        if ($errorDetail.Count -gt 0) {
            Add-Line ("- 阶段 {0} 错误样本：{1}" -f $phase.id,
                (Format-Cell (($errorDetail | ConvertTo-Json -Compress -Depth 5)) 500))
        }
    }
    Add-Line ''
    Add-Line '## 4. AI 答疑实测（真实 DashScope；有限采样，控制费用）'
    Add-Line ''
    Add-Line ("采样问题：``{0}``（courseId={1}，teacher_dev 已开通）；每样本为业务 `POST /api/v1/ai/chat` 非流式完整链路（业务 → ai-service → 检索 → DashScope）。" -f
        (Format-Cell $script:AiQuestion 120), $script:ChatCourseId)
    Add-Line ''
    Add-Line '| # | HTTP | code | 客户端耗时 | fallback | fallbackType | citations | confidence | 答案长度 | traceId |'
    Add-Line '| ---: | ---: | ---: | ---: | --- | --- | ---: | ---: | ---: | --- |'
    foreach ($sample in $script:AiSamplesDetail) {
        Add-Line ("| {0} | {1} | {2} | {3} ms | {4} | {5} | {6} | {7} | {8} | ``{9}`` |" -f
            $sample.index, $sample.http_status, (Format-Num $sample.code), $sample.latency_ms,
            $sample.fallback, (Format-Num $sample.fallback_type), $sample.citations,
            (Format-Num $sample.confidence), $sample.answer_len, (Format-Cell ([string]$sample.trace_id) 40))
    }
    Add-Line ''
    Add-Line ("**AI 答疑汇总**：n={0}，成功 {1}，P50={2} ms，P95={3} ms（nearest-rank）；兜底 {4} 次，有引用 {5} 次。" -f
        $aiStats.count, $aiStats.ok, (Format-Ms $aiStats.p50_ms), (Format-Ms $aiStats.p95_ms),
        $aiStats.fallback_cnt, $aiStats.citation_cnt)
    Add-Line ''
    Add-Line 'AI 口径说明（如实记录，不粉饰）：'
    Add-Line ''
    Add-Line '- PRD §7 原型目标为「AI 答疑首 token < 3s」，但 M2 阶段 SSE 流式列为 P1 未实现，当前为非流式一次性返回；因此本节时延是「完整答案生成 + 检索 + 传输」的端到端耗时，不能与首 token 目标直接比较（M2 评测 P50≈7.3s / P95≈11.4s，同样口径）。'
    Add-Line '- 单次耗时主要来自 DashScope qwen-plus 生成（非本机业务代码）；业务侧对 ai-service 的 read 超时 25s、ai-service 对 DashScope read 超时 20s 是分层保护，不是性能目标。'
    Add-Line '- 兜底/低置信路径（FAQ/AI_BUSY）在业务侧立即返回，时延远低于正常生成路径，见第 5 节。'
    Add-Line ''
    Add-Line '## 5. AI 降级链路采样（停 ai-service；AC-M4-06）'
    Add-Line ''
    if ($script:AiBusySamplesDetail.Count -gt 0) {
        Add-Line '操作：`Stop-Process` 停止本次启动的 ai-service（PID 由脚本记录）→ 等待端口关闭 → 对业务 `POST /api/v1/ai/chat` 采样。'
        Add-Line ''
        Add-Line '| # | HTTP | code | 客户端耗时 | fallback | fallbackType | citations | 期望（200+AI_BUSY） | traceId |'
        Add-Line '| ---: | ---: | ---: | ---: | --- | --- | ---: | --- | --- |'
        foreach ($sample in $script:AiBusySamplesDetail) {
            Add-Line ("| {0} | {1} | {2} | {3} ms | {4} | {5} | {6} | {7} | ``{8}`` |" -f
                $sample.index, $sample.http_status, (Format-Num $sample.code), $sample.latency_ms,
                $sample.fallback, (Format-Num $sample.fallback_type), $sample.citations,
                $sample.expect_ai_busy_ok, (Format-Cell ([string]$sample.trace_id) 40))
        }
        Add-Line ''
        $busyOk = @($script:AiBusySamplesDetail | Where-Object { $_.expect_ai_busy_ok -eq $true }).Count
        $busyP95 = Get-Percentile -Values ([double[]]@($script:AiBusySamplesDetail |
                Where-Object { $_.http_status -eq 200 } | ForEach-Object { [double]$_.latency_ms })) -Percentile 0.95
        Add-Line ("**降级结论**：{0}/{1} 样本满足「HTTP 200 + fallback=true + fallbackType=AI_BUSY + citations=0」，P95={2} ms；业务未抛 5xx（AC-M2-08 / AC-M4-06）。" -f
            $busyOk, $script:AiBusySamplesDetail.Count, (Format-Ms $busyP95))
        if ($null -ne $script:AiBusyCoreReadStats) {
            $core = $script:AiBusyCoreReadStats
            Add-Line ("**主站核心 API 不受 AI 故障影响**：`GET /api/v1/courses` 在 ai-service 停机期间 n={0}，错误率 {1}%，P50={2} ms，P95={3} ms → {4}。" -f
                $core.count, $core.error_rate, (Format-Ms $core.p50_ms), (Format-Ms $core.p95_ms), $core.verdict)
        }
    } else {
        Add-Line '本次运行跳过 AI 降级采样（-SkipAiDegraded 或执行中断）。'
    }
    Add-Line ''
    Add-Line '## 6. 结论、限制与残留风险'
    Add-Line ''
    if ($targetPhases.Count -gt 0) {
        Add-Line ("1. **性能目标（AC-M4-05）**：普通读 {0}/{1} 阶段 P95 < 300ms{2}。" -f
            $targetPass, $targetPhases.Count, $(if ($targetPass -eq $targetPhases.Count) { '，通过' } else { '，存在未达标（如实记录）' }))
    } else {
        Add-Line '1. **性能目标（AC-M4-05）**：本次未取得普通读采样结果（执行中断），不得视为通过。'
    }
    Add-Line ("2. **采样口径限制**：单机 loopback、客户端侧计时、原型数据量（见 §2）；不覆盖网络抖动、浏览器渲染、多机分布式与长时间稳定性（未做 soak/持续压测）。")
    Add-Line ("3. **并发规模限制**：轻并发仅 {0} 并发 × {1} 请求，用于暴露明显锁/池化问题，不代表生产容量；Hikari 连接池 maximum-pool-size=10、Tomcat 默认线程池均为本机共享。" -f
        $script:Concurrency, $script:ConcurrentRequests)
    Add-Line ("4. **AI 成本限制**：真实 DashScope 采样仅 {0} 次（避免费用）；结论只能说明量级，不构成统计显著的质量评测（质量评测见 ``docs/evidence/M2-eval-report.md``）。" -f
        $script:AiSamples)
    Add-Line '5. **Redis/DB 降级场景**不在本脚本范围（避免破坏环境，且**未实测**）：AI 降级与 Redis/DB/DashScope 故障语义见 `scripts/drill-ai-outage.ps1` / `docs/evidence/M4-drills.md` 的 runbook（runbook-only，不得视为已验证）。'
    Add-Line '6. **8080/8081 保护**：本次仅在 18080/18081 启动；脚本按 PID 停止自己启动的进程，不触碰他人实例。'
    if ($script:BuildInfo.skipped -eq $true) {
        Add-Line ("7. **证据基线（-SkipBuild）**：本次复用既有 jar（业务构建于 {0}，来源={1}；ai-service 构建于 {2}，来源={3}），**未重新构建、未跑测试，不得作为 HEAD 构建/测试证据**；运行副本已复制到 ``{4}``。合规证据须不带 -SkipBuild 重跑。" -f
            $script:BuildInfo.jar_built_at, $script:BuildInfo.jar_source,
            $script:AiBuildInfo.jar_built_at, $script:AiBuildInfo.jar_source,
            (Split-Path -Path $script:BuildInfo.jar_run_path -Parent))
    } else {
        Add-Line ("7. **证据基线**：本次由工作区源码全量构建（业务 {0} → {1}；ai-service {2} → {3}），构建时业务/ai-service 测试汇总见 §1，jar sha256 见 §1；源码目录相对 HEAD ``{4}`` 未改动={5}。" -f
            $script:BuildInfo.build_started_at, $script:BuildInfo.build_finished_at,
            $script:AiBuildInfo.build_started_at, $script:AiBuildInfo.build_finished_at,
            $script:GitSnapshot.head_short, $script:GitSnapshot.code_clean_vs_head)
    }
    Add-Line ''
    Add-Line '## 7. 清理与证据位置'
    Add-Line ''
    if ($null -ne $script:Cleanup.kept_processes -and $script:Cleanup.kept_processes) {
        Add-Line ('- **KeepProcesses（调试模式）**：保留进程，未做端口释放校验；正式证据不得使用该模式。')
    } else {
        Add-Line ("- 业务端口 {0} 已释放={1}；ai-service 端口 {2} 已释放={3}。" -f
            $script:BizPort, $script:Cleanup.business_port_closed, $script:AiPort, $script:Cleanup.ai_port_closed)
        Add-Line ("- 8080 执行后监听={0}、8081 执行后监听={1}（他人实例，未被本脚本停止）。" -f
            $script:Cleanup.port_8080_listening_after, $script:Cleanup.port_8081_listening_after)
    }
    Add-Line ("- 原始样本：``{0}``" -f $script:RawSamplesPath)
    Add-Line ("- 运行日志：``{0}``" -f $script:PerfLogPath)
    Add-Line ("- 构建日志：业务 ``{0}``；ai-service ``{1}``" -f $script:BuildInfo.log, $script:AiBuildInfo.log)
    Add-Line ("- 服务日志：业务 ``{0}`` / ai-service ``{1}``" -f $script:BizOutLog, $script:AiOutLog)
    Add-Line ''
    Add-Line '## 8. 复现命令'
    Add-Line ''
    Add-Line '```powershell'
    Add-Line '# 正式证据（默认全量构建 + 全测试；8080/8081 不触碰）'
    Add-Line '.\scripts\perf-smoke.ps1'
    Add-Line ''
    Add-Line '# 自定义端口/采样规模/报告路径'
    Add-Line '.\scripts\perf-smoke.ps1 -BizPort 18080 -AiPort 18081 -Samples 20 -Concurrency 4 -ConcurrentRequests 40 -AiSamples 5 -ReportPath docs/evidence/M4-perf.md'
    Add-Line ''
    Add-Line '# 仅调试：复用已构建 jar（正式证据不得使用，必须在报告中注明）'
    Add-Line '.\scripts\perf-smoke.ps1 -SkipBuild'
    Add-Line '```'
    Add-Line ''

    $reportDir = Split-Path -Path $script:ReportPath -Parent
    if (-not (Test-Path -LiteralPath $reportDir)) {
        New-Item -ItemType Directory -Force -Path $reportDir | Out-Null
    }
    [System.IO.File]::WriteAllText(
        $script:ReportPath, $sb.ToString(), [System.Text.UTF8Encoding]::new($false))
    Write-Log "报告已写入：$($script:ReportPath)"
} catch {
    Write-Log "报告生成失败：$($_.Exception.Message)"
    throw
} finally {
    Set-StrictMode -Version 2.0
}

if (-not [string]::IsNullOrWhiteSpace($script:Fatal)) {
    Write-Log "执行中断已写入报告：$($script:Fatal)"
    exit 2
}
Write-Log ("完成：总耗时 {0}s；报告：{1}" -f $durationSeconds, $script:ReportPath)
