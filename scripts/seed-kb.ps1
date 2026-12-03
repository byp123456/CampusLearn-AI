#requires -Version 7.0
<#
.SYNOPSIS
  M2 T2.10 local seed —— 将 docs/kb 6 篇 Markdown 经 ai-service 内部签名接口真实入库到开发库。

.DESCRIPTION
  链路（对齐 docs/kb/README.md §2.2、docs/spec/M2-ai-chat.md §3.3/§8.1、Implements.md §2/§11.4-§11.7.2）：
    1. 读取 .env.local（dot-source scripts/mvn-env.ps1 → JDK21 + PG/Redis/DashScope/签名密钥）；
    2. 启动 jwebserver 服务 docs/kb（127.0.0.1:8099，后台进程 + PID，日志入 $env:TEMP\m2-seed\*.log）；
    3. 启动 ai-service jar（local profile、8081；仅本进程 CLI 打开
       --app.ai.rag.ingest.allow-private-addresses=true 以允许下载 localhost 源文件，
       application.yml 保持安全默认 false），等待 /actuator/health=UP（隐含 Flyway V1–V3 完成）；
    4. 按 docs/kb/seed-manifest.json 逐篇计算文件字节 sha256（裸 64 位小写 hex）→
       POST /internal/v1/rag/ingest（签名 §2）→ 轮询 GET /internal/v1/rag/ingest/{taskId}
       到 SUCCESS/FAILED（FAILED 且 retryable 时原地重试一次）→ POST /internal/v1/rag/course-status；
    5. 幂等验证：对 course-5 重复 ingest，断言同一 taskId 且 DB 不新增 version/chunk；
    6. 签名 POST /internal/v1/rag/search 验证检索，psql 核对 4 张表计数/逐课程 chunkCount/标题；
    7. finally 停止本次启动的 ai-service 与 jwebserver（按 PID），**不清理已 seed 的开发库数据**。

  可重复执行：同 hash 已入库时服务端返回原 taskId + SUCCESS（严格幂等），脚本记录为幂等回放。

.PARAMETER RepoRoot
  仓库根目录，默认 scripts/ 的上级目录。

.PARAMETER AiPort
  ai-service 端口，默认 8081（不得占用正在运行的 8080 业务实例）。

.PARAMETER KbPort
  jwebserver 端口，默认 8099。

.NOTES
  只调用既有内部接口，不修改 ai-service / 契约；不打印任何密钥/密码；不 git commit。
#>
[CmdletBinding()]
param(
    [string]$RepoRoot = (Split-Path -Path $PSScriptRoot -Parent),
    [int]$AiPort = 8081,
    [int]$KbPort = 8099,
    [int]$StartupTimeoutSeconds = 180,
    [int]$IngestTimeoutSeconds = 300
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Set-StrictMode -Version 2.0

# ---------------------------------------------------------------------------
# 全局状态 / 日志（写 $env:TEMP\m2-seed，不污染工作区）
# ---------------------------------------------------------------------------
$script:RunStamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$script:LogDir = Join-Path -Path $env:TEMP -ChildPath 'm2-seed'
New-Item -ItemType Directory -Force -Path $script:LogDir | Out-Null
$script:SeedLogPath = Join-Path $script:LogDir ("seed-kb-$($script:RunStamp).log")
$script:AiOutLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).out.log")
$script:AiErrLog = Join-Path $script:LogDir ("ai-service-$($script:RunStamp).err.log")
$script:JwOutLog = Join-Path $script:LogDir ("jwebserver-$($script:RunStamp).out.log")
$script:JwErrLog = Join-Path $script:LogDir ("jwebserver-$($script:RunStamp).err.log")
$script:ResultJsonPath = Join-Path $script:LogDir ("seed-result-$($script:RunStamp).json")

$script:AiProc = $null
$script:KbProc = $null
$script:KbDir = $null
$script:JarPath = $null
$script:JwebserverPath = $null
$script:PsqlPath = $null
$script:DbHost = $null
$script:DbPort = 5432
$script:DbName = $null
$script:DbUser = $null
$script:AiPort = $AiPort
$script:KbPort = $KbPort
$script:StartupTimeoutSeconds = $StartupTimeoutSeconds
$script:IngestTimeoutSeconds = $IngestTimeoutSeconds
$script:Entries = @()
$script:ContentHashes = @{}
$script:Results = @()
$script:Idempotency = $null
$script:DbSnapshot = $null
$script:SearchResult = @()

# ---------------------------------------------------------------------------
# 输出 / 断言工具（Write-Host 不进入管道，避免污染函数返回值；同时落日志文件）
# ---------------------------------------------------------------------------
function Write-Log {
    param([string]$Message)
    $line = "[seed] $Message"
    Write-Host $line
    try {
        [System.IO.File]::AppendAllText(
            $script:SeedLogPath, $line + "`n", [System.Text.UTF8Encoding]::new($false))
    } catch {
        # 日志文件写失败不影响主流程（控制台仍有输出）
    }
}

function Write-Ok {
    param([string]$Message)
    $line = "[ok]   $Message"
    Write-Host $line
    try {
        [System.IO.File]::AppendAllText(
            $script:SeedLogPath, $line + "`n", [System.Text.UTF8Encoding]::new($false))
    } catch { }
}

function Write-WarnLine {
    param([string]$Message)
    $line = "[warn] $Message"
    Write-Host $line
    try {
        [System.IO.File]::AppendAllText(
            $script:SeedLogPath, $line + "`n", [System.Text.UTF8Encoding]::new($false))
    } catch { }
}

function Write-Section {
    param([string]$Title)
    Write-Log ""
    Write-Log "==== $Title ===="
}

function Assert-Seed {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) {
        throw "断言失败：$Message"
    }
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
# 内部签名（Implements.md §2.1/§2.2）
#   signString = METHOD \n PATH \n sortedQuery \n sha256Hex(UTF8 body) \n timestamp \n nonce
#   X-Internal-Sign = HMAC-SHA256(signString, INTERNAL_SIGN_SECRET) 小写 hex
# ---------------------------------------------------------------------------
function Get-Sha256Hex {
    param([byte[]]$Bytes)
    if ($null -eq $Bytes) {
        $Bytes = [byte[]]::new(0)
    }
    return [System.Convert]::ToHexString(
        [System.Security.Cryptography.SHA256]::HashData($Bytes)).ToLowerInvariant()
}

function Get-Md5Hex {
    param([string]$Text)
    return [System.Convert]::ToHexString(
        [System.Security.Cryptography.MD5]::HashData(
            [System.Text.Encoding]::UTF8.GetBytes($Text))).ToLowerInvariant()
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
    if ($null -eq $Pairs -or $Pairs.Count -eq 0) {
        return ''
    }
    $keys = @($Pairs.Keys) | Sort-Object
    $parts = foreach ($key in $keys) {
        "$key=$($Pairs[$key])"
    }
    return ($parts -join '&')
}

function Get-ResponseTextUtf8 {
    param($Response)
    try {
        $stream = $Response.RawContentStream
        if ($null -ne $stream) {
            $bytes = $stream.ToArray()
            if ($bytes.Length -gt 0) {
                return [System.Text.Encoding]::UTF8.GetString($bytes)
            }
        }
    } catch {
        # 回退到 Content（正常响应通常已被 PowerShell 解码）
    }
    return [string]$Response.Content
}

function Invoke-InternalApi {
    <#
      调用 http://127.0.0.1:$AiPort 的内部签名接口；返回统一响应体 data；非 200/code!=0 抛错。
      成功响应遵循 Implements.md §1.2：{code,message,data,traceId}。
      签名 body 与发送 body 使用同一份 UTF-8 字节，保证 sha256 一致。
    #>
    [CmdletBinding()]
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
    if (-not [string]::IsNullOrEmpty($sortedQuery)) {
        $uri = "$uri`?$sortedQuery"
    }

    $requestParams = @{
        Method             = $Method
        Uri                = $uri
        Headers            = $headers
        NoProxy            = $true
        SkipHttpErrorCheck = $true
        TimeoutSec         = 180
        UserAgent          = 'campuslearn-seed-kb/1.0'
    }
    if ($Method -eq 'POST') {
        $requestParams['Body'] = $bodyBytes
        $requestParams['ContentType'] = 'application/json; charset=utf-8'
    }

    $stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
    $response = Invoke-WebRequest @requestParams
    $stopwatch.Stop()
    $statusCode = [int]$response.StatusCode
    $text = Get-ResponseTextUtf8 -Response $response

    $payload = $null
    try {
        $payload = $text | ConvertFrom-Json
    } catch {
        throw "内部接口响应非 JSON：$Method $Path HTTP=$statusCode body=$($text.Substring(0, [Math]::Min(300, $text.Length)))"
    }

    $code = [int]$payload.code
    Write-Log ("HTTP {0} {1} -> {2} code={3} {4}ms traceId={5}" -f
        $Method, $Path, $statusCode, $code, $stopwatch.ElapsedMilliseconds, $TraceId)

    if ($statusCode -ne 200 -or $code -ne 0) {
        throw "内部接口失败：$Method $Path HTTP=$statusCode code=$code message=$($payload.message) traceId=$($payload.traceId)"
    }
    return $payload.data
}

# ---------------------------------------------------------------------------
# psql（.env.local 的 PG_*；密码只经 PGPASSWORD 环境变量，不上命令行/不打印）
#   注意：Windows PowerShell 向原生程序传参按 ANSI（GBK）编码，含中文的 SQL 必须走
#   UTF-8 文件（-f）而不是 -c 参数；输出用 -o 落 UTF-8 文件后按 UTF-8 读取。
# ---------------------------------------------------------------------------
function Invoke-Psql {
    param([Parameter(Mandatory)][string]$Sql)
    $token = [guid]::NewGuid().ToString('N')
    $sqlFile = Join-Path $script:LogDir "psql-$token.sql"
    $outFile = Join-Path $script:LogDir "psql-$token.out"
    [System.IO.File]::WriteAllText(
        $sqlFile, $Sql + "`n", [System.Text.UTF8Encoding]::new($false))

    $psqlArgs = @(
        '-h', $script:DbHost,
        '-p', "$($script:DbPort)",
        '-U', $script:DbUser,
        '-d', $script:DbName,
        '-v', 'ON_ERROR_STOP=1',
        '-t', '-A', '-F', '|',
        '-f', $sqlFile,
        '-o', $outFile
    )
    try {
        $errText = (& $script:PsqlPath @psqlArgs 2>&1) | Out-String
        if ($LASTEXITCODE -ne 0) {
            throw "psql 执行失败（exit=$LASTEXITCODE）：$($errText.Trim())"
        }
        if (-not (Test-Path -LiteralPath $outFile)) {
            return , @()
        }
        $raw = Get-Content -LiteralPath $outFile -Raw -Encoding utf8
        if ([string]::IsNullOrWhiteSpace($raw)) {
            return , @()
        }
        $lines = @($raw -split "\r?\n" | Where-Object { $_ -ne '' })
        # 逗号包裹避免 PowerShell 对单元素数组/单行结果做展开（调用方统一按数组取 [0]）
        return , $lines
    } finally {
        Remove-Item -LiteralPath $sqlFile -Force -ErrorAction SilentlyContinue
        Remove-Item -LiteralPath $outFile -Force -ErrorAction SilentlyContinue
    }
}

function Get-SeedDbCounts {
    $row = (Invoke-Psql @"
SELECT (SELECT count(*) FROM rag_documents) || '|' ||
       (SELECT count(*) FROM rag_chunks) || '|' ||
       (SELECT count(*) FROM ingest_tasks) || '|' ||
       (SELECT count(*) FROM rag_course_status)
"@)[0]
    $parts = $row -split '\|'
    if ($parts.Count -ne 4) {
        throw "DB 计数解析失败：$row"
    }
    return [pscustomobject]@{
        Documents      = [int]$parts[0]
        Chunks         = [int]$parts[1]
        Tasks          = [int]$parts[2]
        CourseStatuses = [int]$parts[3]
    }
}

function New-IngestBody {
    param($Entry, [string]$ContentHash, [string]$TraceId)
    return [ordered]@{
        documentId    = [long]$Entry.documentId
        fileId        = [long]$Entry.fileId
        courseId      = [long]$Entry.courseId
        title         = [string]$Entry.title
        sourceUrl     = "http://127.0.0.1:$($script:KbPort)/$($Entry.file)"
        contentHash   = $ContentHash
        fileType      = 'MARKDOWN'
        chunkStrategy = [ordered]@{ size = 800; overlap = 100 }
        traceId       = $TraceId
    }
}

function Wait-IngestTask {
    param([string]$TaskId, [string]$TraceId)
    $deadline = (Get-Date).AddSeconds($script:IngestTimeoutSeconds)
    $lastSignature = ''
    while ((Get-Date) -lt $deadline) {
        $task = Invoke-InternalApi -Method GET -Path "/internal/v1/rag/ingest/$TaskId" -TraceId $TraceId
        $signature = "$($task.status)|$($task.chunkCount)|$($task.version)|$($task.failCode)|$($task.retryable)"
        if ($signature -ne $lastSignature) {
            Write-Log ("task={0} status={1} version={2} chunkCount={3} failCode={4} retryable={5} updatedAt={6}" -f
                $task.taskId, $task.status, $task.version, $task.chunkCount,
                $task.failCode, $task.retryable, $task.updatedAt)
            $lastSignature = $signature
        }
        if ($task.status -eq 'SUCCESS' -or $task.status -eq 'FAILED') {
            return $task
        }
        Start-Sleep -Milliseconds 500
    }
    throw "入库任务 $TaskId 在 $($script:IngestTimeoutSeconds)s 内未到终态（最后：$lastSignature）"
}

# ---------------------------------------------------------------------------
# 主流程
# ---------------------------------------------------------------------------
try {
    # =====================================================================
    Write-Section "1/9 环境加载（scripts/mvn-env.ps1 → JDK21 + .env.local）"
    # =====================================================================
    if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
        $RepoRoot = Split-Path -Path $PSScriptRoot -Parent
    }
    $script:RepoRoot = (Resolve-Path -Path $RepoRoot).Path
    $script:KbDir = Join-Path $script:RepoRoot 'docs\kb'
    $mvnEnv = Join-Path $script:RepoRoot 'scripts\mvn-env.ps1'
    if (-not (Test-Path -LiteralPath $mvnEnv)) {
        throw "未找到 $mvnEnv"
    }
    . $mvnEnv
    Write-Log "仓库根目录: $($script:RepoRoot)"
    Write-Log "JAVA_HOME: $($env:JAVA_HOME)"
    Write-Log "执行时间: $($script:RunStamp)（日志目录 $($script:LogDir)）"

    # DashScope 密钥：优先 .env.local（经 mvn-env 注入 Process）；若为空则回退本机 User 级环境变量。
    $dashscopeSource = '.env.local'
    if ([string]::IsNullOrWhiteSpace($env:DASHSCOPE_API_KEY)) {
        $userKey = [Environment]::GetEnvironmentVariable('DASHSCOPE_API_KEY', 'User')
        if (-not [string]::IsNullOrWhiteSpace($userKey)) {
            $env:DASHSCOPE_API_KEY = $userKey
            $dashscopeSource = 'User 级环境变量（.env.local 为空，回退；值不打印）'
        }
    }
    if ([string]::IsNullOrWhiteSpace($env:DASHSCOPE_API_KEY)) {
        throw 'DASHSCOPE_API_KEY 未配置（.env.local 与 User 环境变量均为空），无法执行真实 embedding'
    }
    Write-Log "DASHSCOPE_API_KEY 已配置，来源=$dashscopeSource"

    foreach ($name in @('PG_URL', 'PG_USER', 'PG_PASSWORD', 'INTERNAL_SIGN_SECRET')) {
        $value = [Environment]::GetEnvironmentVariable($name, 'Process')
        if ([string]::IsNullOrWhiteSpace($value)) {
            throw "环境变量缺失：$name（检查 .env.local / scripts/mvn-env.ps1）"
        }
    }
    Write-Log 'PG_URL/PG_USER/PG_PASSWORD/INTERNAL_SIGN_SECRET 已注入（值不打印）'

    $pgUri = [uri]($env:PG_URL -replace '^jdbc:postgresql://', 'postgresql://')
    $script:DbHost = $pgUri.Host
    $script:DbPort = if ($pgUri.Port -gt 0) { $pgUri.Port } else { 5432 }
    $script:DbName = $pgUri.AbsolutePath.TrimStart('/')
    $script:DbUser = $env:PG_USER
    $env:PGPASSWORD = $env:PG_PASSWORD
    $env:PGCLIENTENCODING = 'UTF8'
    $env:PGCONNECT_TIMEOUT = '5'
    Write-Log "PG 目标库: $($script:DbHost):$($script:DbPort)/$($script:DbName)（用户 $($script:DbUser)，密码不打印）"

    # =====================================================================
    Write-Section '2/9 预检（jar / jwebserver / psql / 清单 / 端口）'
    # =====================================================================
    $targetDir = Join-Path $script:RepoRoot 'ai-service\target'
    $jar = Get-ChildItem -LiteralPath $targetDir -Filter 'ai-service-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc' } |
        Sort-Object -Property LastWriteTime -Descending |
        Select-Object -First 1
    if ($null -eq $jar) {
        throw "未找到 ai-service jar：$targetDir\ai-service-*.jar（请先构建 ai-service）"
    }
    $script:JarPath = $jar.FullName
    Write-Log ("ai-service jar: {0}（{1:N1} MB, 构建于 {2:yyyy-MM-dd HH:mm:ss}）" -f
        $script:JarPath, ($jar.Length / 1MB), $jar.LastWriteTime)

    $script:JwebserverPath = Join-Path $env:JAVA_HOME 'bin\jwebserver.exe'
    if (-not (Test-Path -LiteralPath $script:JwebserverPath)) {
        $cmd = Get-Command 'jwebserver' -ErrorAction SilentlyContinue
        if ($null -eq $cmd) {
            throw '未找到 jwebserver（JDK 21 bin 下应有 jwebserver.exe）'
        }
        $script:JwebserverPath = $cmd.Source
    }
    Write-Log "jwebserver: $($script:JwebserverPath)"

    $script:PsqlPath = 'D:\PostgreSQL18\bin\psql.exe'
    if (-not (Test-Path -LiteralPath $script:PsqlPath)) {
        $cmd = Get-Command 'psql' -ErrorAction SilentlyContinue
        if ($null -eq $cmd) {
            throw '未找到 psql（期望 D:\PostgreSQL18\bin\psql.exe）'
        }
        $script:PsqlPath = $cmd.Source
    }
    Write-Log "psql: $($script:PsqlPath)"

    $manifestPath = Join-Path $script:KbDir 'seed-manifest.json'
    if (-not (Test-Path -LiteralPath $manifestPath)) {
        throw "未找到 seed 清单：$manifestPath"
    }
    $manifest = @(Get-Content -LiteralPath $manifestPath -Raw -Encoding utf8 | ConvertFrom-Json)
    Assert-Seed ($manifest.Count -eq 6) "seed-manifest.json 应为 6 条，实际 $($manifest.Count)"
    Write-Log "seed 清单: $manifestPath（$($manifest.Count) 条）"

    foreach ($port in @($script:AiPort, $script:KbPort)) {
        if (Test-PortListening -Port $port) {
            throw "端口 $port 已被占用；请先确认没有残留 ai-service/jwebserver 进程（本脚本不会杀未知进程）"
        }
    }
    Write-Log ("端口预检: 8081={0} 8099={1}（空闲）；8080={2}（业务单体，本脚本不触碰）" -f
        (Test-PortListening -Port 8081), (Test-PortListening -Port 8099), (Test-PortListening -Port 8080))
    Write-Log ("中间件端口: 5432={0} 6379={1} 3306={2}" -f
        (Test-PortListening -Port 5432), (Test-PortListening -Port 6379), (Test-PortListening -Port 3306))

    # DB 预检：开发库首次启动时无表，由 Flyway V1–V3 建表。
    $tableProbe = (Invoke-Psql "SELECT COALESCE(to_regclass('public.rag_documents')::text, 'NONE')")[0]
    if ($tableProbe -eq 'NONE') {
        Write-Log 'DB 预检: 开发库尚无 rag_* 表（首次启动将由 Flyway V1–V3 自动迁移）'
    } else {
        $preCounts = Get-SeedDbCounts
        Write-Log ("DB 预检: 已有数据 documents={0} chunks={1} tasks={2} courseStatus={3}（脚本将幂等回放）" -f
            $preCounts.Documents, $preCounts.Chunks, $preCounts.Tasks, $preCounts.CourseStatuses)
    }

    # =====================================================================
    Write-Section '3/9 启动 jwebserver（docs/kb → 127.0.0.1:8099）'
    # =====================================================================
    $jwArgLine = "-b 127.0.0.1 -p $($script:KbPort) -d `"$($script:KbDir)`""
    $script:KbProc = Start-Process -FilePath $script:JwebserverPath -ArgumentList $jwArgLine `
        -RedirectStandardOutput $script:JwOutLog -RedirectStandardError $script:JwErrLog `
        -PassThru -WindowStyle Hidden
    Write-Log "jwebserver 已启动 pid=$($script:KbProc.Id)，日志: $($script:JwOutLog) / $($script:JwErrLog)"

    $kbDeadline = (Get-Date).AddSeconds($script:StartupTimeoutSeconds)
    $kbReady = $false
    while ((Get-Date) -lt $kbDeadline) {
        if ($script:KbProc.HasExited) {
            throw "jwebserver 进程提前退出 exitCode=$($script:KbProc.ExitCode)"
        }
        try {
            $probe = Invoke-WebRequest -Uri "http://127.0.0.1:$($script:KbPort)/README.md" `
                -NoProxy -TimeoutSec 3 -SkipHttpErrorCheck
            if ([int]$probe.StatusCode -eq 200) {
                $kbReady = $true
                Write-Log "jwebserver 就绪: GET /README.md -> 200（$($probe.RawContentLength) bytes）"
                break
            }
        } catch {
            # 尚未监听，继续等待
        }
        Start-Sleep -Milliseconds 500
    }
    Assert-Seed $kbReady "jwebserver 在 $($script:StartupTimeoutSeconds)s 内未就绪"

    # =====================================================================
    Write-Section '4/9 启动 ai-service（local profile / 8081 / allow-private-addresses=true）'
    # =====================================================================
    $javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
    $aiArgLine = '-jar "' + $script:JarPath + '" ' +
        '--spring.profiles.active=local ' +
        "--server.port=$($script:AiPort) " +
        '--app.ai.rag.ingest.allow-private-addresses=true'
    Write-Log "启动命令: `"$javaExe`" $aiArgLine"
    Write-Log '（仅本次进程 CLI 打开 allow-private-addresses，允许下载 127.0.0.1 的 jwebserver 语料；application.yml 保持默认 false）'
    $script:AiProc = Start-Process -FilePath $javaExe -ArgumentList $aiArgLine `
        -WorkingDirectory $script:RepoRoot `
        -RedirectStandardOutput $script:AiOutLog -RedirectStandardError $script:AiErrLog `
        -PassThru -WindowStyle Hidden
    Write-Log "ai-service 已启动 pid=$($script:AiProc.Id)，日志: $($script:AiOutLog) / $($script:AiErrLog)"

    $healthUri = "http://127.0.0.1:$($script:AiPort)/actuator/health"
    $aiDeadline = (Get-Date).AddSeconds($script:StartupTimeoutSeconds)
    $aiReady = $false
    while ((Get-Date) -lt $aiDeadline) {
        if ($script:AiProc.HasExited) {
            throw "ai-service 进程提前退出 exitCode=$($script:AiProc.ExitCode)（详见 $($script:AiOutLog) / $($script:AiErrLog)）"
        }
        try {
            $probe = Invoke-WebRequest -Uri $healthUri -NoProxy -TimeoutSec 3 -SkipHttpErrorCheck
            if ([int]$probe.StatusCode -eq 200) {
                $healthJson = Get-ResponseTextUtf8 -Response $probe | ConvertFrom-Json
                if ($healthJson.status -eq 'UP') {
                    $aiReady = $true
                    break
                }
            }
        } catch {
            # 尚未监听，继续等待
        }
        Start-Sleep -Milliseconds 800
    }
    Assert-Seed $aiReady "ai-service 在 $($script:StartupTimeoutSeconds)s 内未就绪（$healthUri 未返回 UP）"
    Write-Log 'ai-service /actuator/health = UP（Flyway 迁移已完成）'

    $flywayRows = Invoke-Psql "SELECT version || '|' || description || '|' || success FROM flyway_schema_history ORDER BY installed_rank"
    Assert-Seed ($flywayRows.Count -ge 3) "Flyway 迁移记录应 >=3 条，实际 $($flywayRows.Count)"
    foreach ($row in $flywayRows) {
        Assert-Seed ($row -match '\|(t|true)$') "Flyway 迁移未成功：$row"
        Write-Log "Flyway: $row"
    }

    $startupLines = Select-String -Path $script:AiOutLog -Pattern 'Flyway|Migrating|Successfully applied|Started AiServiceApplication|Tomcat started' -CaseSensitive:$false |
        Select-Object -First 20
    if ($null -ne $startupLines) {
        foreach ($line in $startupLines) {
            Write-Log ("ai-service log: " + $line.Line.Trim())
        }
    }

    # 签名 GET smoke：验证 §2 签名实现（健康接口同样强制内部签名）
    $healthTrace = "seed-health-$($script:RunStamp)"
    $healthData = Invoke-InternalApi -Method GET -Path '/internal/v1/health' -TraceId $healthTrace
    Write-Log ("签名 GET /internal/v1/health -> status={0} postgres={1} redis={2} dashscope={3}(configured={4})" -f
        $healthData.status,
        $healthData.components.postgres.status,
        $healthData.components.redis.status,
        $healthData.components.dashscope.status,
        $healthData.components.dashscope.configured)
    Assert-Seed ($healthData.status -ne 'DOWN') "ai-service 健康状态 DOWN，停止 seed"

    # =====================================================================
    Write-Section '5/9 读取清单 + 计算 contentHash（文件字节 sha256，裸 64 位小写 hex）'
    # =====================================================================
    $readmeText = Get-Content -LiteralPath (Join-Path $script:KbDir 'README.md') -Raw -Encoding utf8
    $script:Entries = @()
    foreach ($entry in @($manifest | Sort-Object -Property courseId)) {
        $courseId = [int]$entry.courseId
        $filePath = Join-Path $script:KbDir ([string]$entry.file)
        Assert-Seed (Test-Path -LiteralPath $filePath) "语料文件不存在：$filePath"
        Assert-Seed ([string]$entry.fileType -eq 'MARKDOWN') "fileType 必须为 MARKDOWN（courseId=$courseId）"
        Assert-Seed ([long]$entry.documentId -eq (90000 + $courseId)) "documentId 应为 90000+courseId（courseId=$courseId）"
        Assert-Seed ([long]$entry.fileId -eq (80000 + $courseId)) "fileId 应为 80000+courseId（courseId=$courseId）"
        Assert-Seed ($readmeText.Contains([string]$entry.title)) "清单 title 与 docs/kb/README.md §1 不一致（courseId=$courseId）：$($entry.title)"
        Assert-Seed (([string]$entry.title).Length -le 255) "title 超过 255（courseId=$courseId）"

        $bytes = [System.IO.File]::ReadAllBytes($filePath)
        $hash = Get-Sha256Hex -Bytes $bytes
        $script:ContentHashes[$courseId] = $hash
        $script:Entries += [pscustomobject]@{
            courseId    = $courseId
            documentId  = [long]$entry.documentId
            fileId      = [long]$entry.fileId
            file        = [string]$entry.file
            title       = [string]$entry.title
            fileType    = [string]$entry.fileType
            bytes       = $bytes.Length
            contentHash = $hash
        }
        Write-Log ("courseId={0} file={1} bytes={2} sha256={3}" -f
            $courseId, $entry.file, $bytes.Length, $hash)
    }
    Assert-Seed ($script:Entries.Count -eq 6) '有效清单条目应为 6 条'

    # =====================================================================
    Write-Section '6/9 逐篇入库（签名 POST ingest → 轮询任务 → course-status）'
    # =====================================================================
    foreach ($entry in $script:Entries) {
        $courseId = [int]$entry.courseId
        $hash = $script:ContentHashes[$courseId]
        Write-Log ""
        Write-Log ("-- 入库 courseId={0} documentId={1} fileId={2} title={3}" -f
            $courseId, $entry.documentId, $entry.fileId, $entry.title)

        $traceId = "seed-ing-$($script:RunStamp)-$courseId"
        $body = New-IngestBody -Entry $entry -ContentHash $hash -TraceId $traceId
        $register = Invoke-InternalApi -Method POST -Path '/internal/v1/rag/ingest' -BodyObject $body -TraceId $traceId
        Write-Log "ingest 登记: taskId=$($register.taskId) status=$($register.status)"
        if ($register.status -eq 'SUCCESS') {
            Write-Log "已有同 hash ACTIVE 版本 → 服务端幂等回放（同 taskId，不重复执行）"
        }

        $retried = $false
        $firstFailCode = $null
        $task = Wait-IngestTask -TaskId $register.taskId -TraceId $traceId
        if ($task.status -eq 'FAILED') {
            Write-WarnLine ("courseId={0} 首次入库 FAILED failCode={1} retryable={2}（按 Implements.md §11.4 原地重试一次）" -f
                $courseId, $task.failCode, $task.retryable)
            $firstFailCode = [string]$task.failCode
            if (-not [bool]$task.retryable) {
                throw "courseId=$courseId 入库 FAILED 且 retryable=false（failCode=$($task.failCode)），需人工检查语料/源文件"
            }
            $retried = $true
            $retryTraceId = "seed-retry-$($script:RunStamp)-$courseId"
            $retryBody = New-IngestBody -Entry $entry -ContentHash $hash -TraceId $retryTraceId
            $retryRegister = Invoke-InternalApi -Method POST -Path '/internal/v1/rag/ingest' -BodyObject $retryBody -TraceId $retryTraceId
            Assert-Seed ($retryRegister.taskId -eq $register.taskId) "原地重试返回了不同 taskId：$($retryRegister.taskId) != $($register.taskId)"
            $task = Wait-IngestTask -TaskId $register.taskId -TraceId $retryTraceId
            Assert-Seed ($task.status -eq 'SUCCESS') "courseId=$courseId 重试后仍 FAILED（failCode=$($task.failCode)）"
        }
        Assert-Seed ($task.status -eq 'SUCCESS') "courseId=$courseId 入库任务未 SUCCESS"
        Assert-Seed ([long]$task.documentId -eq [long]$entry.documentId) "任务 documentId 与清单不一致"
        Assert-Seed ([int]$task.chunkCount -gt 0) "courseId=$courseId chunkCount 必须 >0"
        Write-Ok ("courseId={0} 入库成功 taskId={1} version={2} chunkCount={3}" -f
            $courseId, $task.taskId, $task.version, $task.chunkCount)

        $csTraceId = "seed-cs-$($script:RunStamp)-$courseId"
        $csBody = [ordered]@{
            courseId = [long]$entry.courseId
            onShelf  = $true
            traceId  = $csTraceId
        }
        $courseStatus = Invoke-InternalApi -Method POST -Path '/internal/v1/rag/course-status' -BodyObject $csBody -TraceId $csTraceId
        Assert-Seed ([long]$courseStatus.courseId -eq [long]$entry.courseId) 'course-status 回显 courseId 不一致'
        Assert-Seed ([bool]$courseStatus.onShelf) 'course-status 回显 onShelf 应为 true'
        Write-Ok "courseId=$courseId course-status onShelf=true（回显一致）"

        $script:Results += [pscustomobject]@{
            courseId    = $courseId
            documentId  = [long]$entry.documentId
            fileId      = [long]$entry.fileId
            file        = $entry.file
            title       = $entry.title
            contentHash = $hash
            bytes       = $entry.bytes
            taskId      = [string]$task.taskId
            status      = [string]$task.status
            version     = [int]$task.version
            chunkCount  = [int]$task.chunkCount
            retried     = $retried
            firstFailCode = $firstFailCode
            courseOnShelf = [bool]$courseStatus.onShelf
            updatedAt   = [string]$task.updatedAt
        }
    }

    Assert-Seed ($script:Results.Count -eq 6) '应完成 6 条入库'

    $summaryTable = $script:Results |
        Select-Object courseId, documentId, taskId, version, chunkCount, status, retried |
        Format-Table -AutoSize | Out-String
    foreach ($line in ($summaryTable -split "\r?\n")) {
        Write-Log "SUMMARY $line"
    }

    # =====================================================================
    Write-Section '7/9 DB 验证（rag_documents / rag_chunks / ingest_tasks / rag_course_status）'
    # =====================================================================
    $counts = Get-SeedDbCounts
    Write-Log ("DB 计数: rag_documents={0} rag_chunks={1} ingest_tasks={2} rag_course_status={3}" -f
        $counts.Documents, $counts.Chunks, $counts.Tasks, $counts.CourseStatuses)
    Assert-Seed ($counts.Documents -eq 6) "rag_documents 应 6 行，实际 $($counts.Documents)"
    Assert-Seed ($counts.Chunks -gt 0) 'rag_chunks 必须 >0'
    Assert-Seed ($counts.Tasks -eq 6) "ingest_tasks 应 6 行，实际 $($counts.Tasks)"
    Assert-Seed ($counts.CourseStatuses -eq 6) "rag_course_status 应 6 行，实际 $($counts.CourseStatuses)"

    $activeDocs = Invoke-Psql @"
SELECT course_id || '|' || document_id || '|' || COALESCE(file_id, 0) || '|' || version || '|' ||
       chunk_count || '|' || md5(title)
FROM rag_documents WHERE status = 'ACTIVE' ORDER BY course_id
"@
    Assert-Seed ($activeDocs.Count -eq 6) "ACTIVE 文档应 6 行，实际 $($activeDocs.Count)"
    $dbDocs = @()
    for ($i = 0; $i -lt 6; $i++) {
        $entry = $script:Entries[$i]
        $parts = $activeDocs[$i] -split '\|'
        Assert-Seed ($parts.Count -eq 6) "rag_documents 行解析失败：$($activeDocs[$i])"
        $dbCourseId = [int]$parts[0]
        $dbDocumentId = [long]$parts[1]
        $dbFileId = [long]$parts[2]
        $dbVersion = [int]$parts[3]
        $dbChunkCount = [int]$parts[4]
        $dbTitleMd5 = [string]$parts[5]
        Assert-Seed ($dbCourseId -eq [int]$entry.courseId) "DB course_id 不一致：$dbCourseId != $($entry.courseId)"
        Assert-Seed ($dbDocumentId -eq [long]$entry.documentId) "DB document_id 不一致（courseId=$dbCourseId）"
        Assert-Seed ($dbFileId -eq [long]$entry.fileId) "DB file_id 不一致（courseId=$dbCourseId）"
        Assert-Seed ($dbVersion -ge 1) "DB version 必须 >=1（courseId=$dbCourseId）"
        $expectedChunkCount = [int](($script:Results | Where-Object { $_.courseId -eq $dbCourseId }).chunkCount)
        Assert-Seed ($dbChunkCount -eq $expectedChunkCount) "DB chunk_count 与任务返回不一致（courseId=$dbCourseId）"
        Assert-Seed ($dbTitleMd5 -eq (Get-Md5Hex -Text ([string]$entry.title))) "DB title 与清单不一致（courseId=$dbCourseId，md5 不匹配）"
        $dbDocs += [pscustomobject]@{
            courseId    = $dbCourseId
            documentId  = $dbDocumentId
            fileId      = $dbFileId
            version     = $dbVersion
            chunkCount  = $dbChunkCount
        }
        Write-Log ("DB rag_documents: courseId={0} documentId={1} fileId={2} version={3} chunkCount={4} status=ACTIVE titleMd5={5}" -f
            $dbCourseId, $dbDocumentId, $dbFileId, $dbVersion, $dbChunkCount, $dbTitleMd5)
    }
    $activeDuplicates = (Invoke-Psql "SELECT count(*) FROM (SELECT document_id FROM rag_documents WHERE status = 'ACTIVE' GROUP BY document_id HAVING count(*) > 1) t")[0]
    Assert-Seed ([int]$activeDuplicates -eq 0) "存在同一 documentId 的多 ACTIVE 版本（$activeDuplicates）"

    # 逐课程 chunkCount（与 rag_documents.chunk_count 对照）
    $chunkRows = Invoke-Psql @"
SELECT course_id || '|' || count(*) || '|' || count(embedding)
FROM rag_chunks GROUP BY course_id ORDER BY course_id
"@
    Assert-Seed ($chunkRows.Count -eq 6) "rag_chunks 课程数应 6，实际 $($chunkRows.Count)"
    $dbChunkStats = @()
    $totalChunks = 0
    for ($i = 0; $i -lt 6; $i++) {
        $entry = $script:Entries[$i]
        $parts = $chunkRows[$i] -split '\|'
        $dbCourseId = [int]$parts[0]
        $chunkCount = [int]$parts[1]
        $embeddedCount = [int]$parts[2]
        Assert-Seed ($dbCourseId -eq [int]$entry.courseId) "rag_chunks course_id 不一致"
        Assert-Seed ($chunkCount -gt 0) "courseId=$dbCourseId chunk 数必须 >0"
        Assert-Seed ($embeddedCount -eq $chunkCount) "courseId=$dbCourseId 存在 embedding 为 NULL 的 chunk（$embeddedCount/$chunkCount）"
        Assert-Seed ($chunkCount -eq [int]($dbDocs[$i].chunkCount)) "courseId=$dbCourseId rag_chunks 计数与 rag_documents.chunk_count 不一致"
        $totalChunks += $chunkCount
        $dbChunkStats += [pscustomobject]@{ courseId = $dbCourseId; chunkCount = $chunkCount; embeddedCount = $embeddedCount }
        Write-Log "DB rag_chunks: courseId=$dbCourseId chunkCount=$chunkCount（embedding 非空 $embeddedCount）"
    }
    Write-Ok "rag_chunks 合计 $totalChunks 个 chunk（6 篇，全量 embedding 非空）"

    # ingest_tasks 终态
    $taskRows = Invoke-Psql @"
SELECT document_id || '|' || task_id || '|' || status || '|' || chunk_count || '|' || version
FROM ingest_tasks ORDER BY document_id
"@
    Assert-Seed ($taskRows.Count -eq 6) "ingest_tasks 应 6 行，实际 $($taskRows.Count)"
    for ($i = 0; $i -lt 6; $i++) {
        $entry = $script:Entries[$i]
        $parts = $taskRows[$i] -split '\|'
        Assert-Seed ([long]$parts[0] -eq [long]$entry.documentId) "ingest_tasks document_id 不一致"
        Assert-Seed ([string]$parts[1] -eq [string]($script:Results[$i].taskId)) "ingest_tasks task_id 与登记返回不一致"
        Assert-Seed ([string]$parts[2] -eq 'SUCCESS') "ingest_tasks 存在非 SUCCESS 任务：$($taskRows[$i])"
        Assert-Seed ([int]$parts[3] -eq [int]($script:Results[$i].chunkCount)) "ingest_tasks chunk_count 不一致"
        Assert-Seed ([int]$parts[4] -eq [int]($script:Results[$i].version)) "ingest_tasks version 不一致"
    }
    Write-Ok 'ingest_tasks: 6 条任务全部 SUCCESS，chunkCount/version 与接口返回一致'

    # 课程上架标记
    $courseStatusRows = Invoke-Psql "SELECT course_id || '|' || on_shelf FROM rag_course_status ORDER BY course_id"
    Assert-Seed ($courseStatusRows.Count -eq 6) "rag_course_status 应 6 行，实际 $($courseStatusRows.Count)"
    for ($i = 0; $i -lt 6; $i++) {
        $parts = $courseStatusRows[$i] -split '\|'
        Assert-Seed ([int]$parts[0] -eq ($i + 1)) "rag_course_status course_id 应覆盖 1–6"
        Assert-Seed ([string]$parts[1] -match '^(t|true)$') "rag_course_status courseId=$($parts[0]) 应为 on_shelf=true"
    }
    Write-Ok 'rag_course_status: courseId 1–6 全部 on_shelf=true'

    # 标题可读性证据（UTF-8 文件读取，避免控制台编码问题）
    $titleRows = Invoke-Psql "SELECT course_id || '|' || title FROM rag_documents WHERE status = 'ACTIVE' ORDER BY course_id"
    foreach ($row in $titleRows) {
        Write-Log "DB title: $row"
    }

    $script:DbSnapshot = [pscustomobject]@{
        counts       = $counts
        activeDocs   = $dbDocs
        chunkStats   = $dbChunkStats
        totalChunks  = $totalChunks
        courseStatus = @($courseStatusRows)
        flyway       = @($flywayRows)
        titles       = @($titleRows)
    }

    # =====================================================================
    Write-Section '8/9 幂等验证（course-5 重复 ingest：同一 taskId，DB 不新增 version/chunk）'
    # =====================================================================
    $idemEntry = $script:Entries | Where-Object { $_.courseId -eq 5 } | Select-Object -First 1
    $idemResult = $script:Results | Where-Object { $_.courseId -eq 5 } | Select-Object -First 1
    $idemHash = $script:ContentHashes[5]
    $before = Get-SeedDbCounts
    $beforeTaskRow = (Invoke-Psql "SELECT version || '|' || chunk_count || '|' || status FROM ingest_tasks WHERE task_id = '$($idemResult.taskId)'")[0]
    Write-Log ("幂等前: taskId={0} DB 计数 documents={1} chunks={2} tasks={3} courseStatus={4} 任务行={5}" -f
        $idemResult.taskId, $before.Documents, $before.Chunks, $before.Tasks, $before.CourseStatuses, $beforeTaskRow)

    $idemTraceId = "seed-idem-$($script:RunStamp)-5"
    $idemBody = New-IngestBody -Entry $idemEntry -ContentHash $idemHash -TraceId $idemTraceId
    $idemRegister = Invoke-InternalApi -Method POST -Path '/internal/v1/rag/ingest' -BodyObject $idemBody -TraceId $idemTraceId
    Write-Log "重复 ingest courseId=5 -> taskId=$($idemRegister.taskId) status=$($idemRegister.status)（原 taskId=$($idemResult.taskId)）"
    Assert-Seed ([string]$idemRegister.taskId -eq [string]$idemResult.taskId) "幂等失败：重复 ingest 返回了不同 taskId"
    $idemTask = Wait-IngestTask -TaskId $idemRegister.taskId -TraceId $idemTraceId
    Assert-Seed ([string]$idemTask.taskId -eq [string]$idemResult.taskId) '幂等失败：任务查询 taskId 不一致'
    Assert-Seed ([string]$idemTask.status -eq 'SUCCESS') '幂等失败：重复 ingest 任务状态非 SUCCESS'

    $after = Get-SeedDbCounts
    $afterTaskRow = (Invoke-Psql "SELECT version || '|' || chunk_count || '|' || status FROM ingest_tasks WHERE task_id = '$($idemResult.taskId)'")[0]
    $docVersionCount = (Invoke-Psql "SELECT count(*) FROM rag_documents WHERE document_id = 90005")[0]
    $docChunkCount = (Invoke-Psql "SELECT COALESCE(sum(chunk_count), 0) FROM rag_documents WHERE document_id = 90005")[0]
    Write-Log ("幂等后: DB 计数 documents={0} chunks={1} tasks={2} courseStatus={3} 任务行={4} 文档版本数={5} 累计 chunk={6}" -f
        $after.Documents, $after.Chunks, $after.Tasks, $after.CourseStatuses, $afterTaskRow, $docVersionCount, $docChunkCount)

    Assert-Seed ($before.Documents -eq $after.Documents) "幂等失败：rag_documents 计数变化 $($before.Documents)->$($after.Documents)"
    Assert-Seed ($before.Chunks -eq $after.Chunks) "幂等失败：rag_chunks 计数变化 $($before.Chunks)->$($after.Chunks)"
    Assert-Seed ($before.Tasks -eq $after.Tasks) "幂等失败：ingest_tasks 计数变化"
    Assert-Seed ($before.CourseStatuses -eq $after.CourseStatuses) '幂等失败：rag_course_status 计数变化'
    Assert-Seed ($beforeTaskRow -eq $afterTaskRow) "幂等失败：任务 version/chunkCount 变化 $beforeTaskRow -> $afterTaskRow"
    Assert-Seed ([int]$docVersionCount -eq 1) "幂等失败：documentId=90005 版本数应为 1，实际 $docVersionCount"

    $script:Idempotency = [pscustomobject]@{
        courseId        = 5
        originalTaskId  = [string]$idemResult.taskId
        replayTaskId    = [string]$idemRegister.taskId
        replayStatus    = [string]$idemRegister.status
        sameTaskId      = ([string]$idemRegister.taskId -eq [string]$idemResult.taskId)
        before          = $before
        after           = $after
        beforeTaskRow   = $beforeTaskRow
        afterTaskRow    = $afterTaskRow
        documentVersions = [int]$docVersionCount
        passed          = $true
    }
    Write-Ok '幂等验证通过：重复 ingest 返回同一 taskId，DB 未新增 version/chunk'

    # =====================================================================
    Write-Section '9/9 签名检索验证（POST /internal/v1/rag/search）'
    # =====================================================================
    $searchSpecs = @(
        [pscustomobject]@{
            courseId = 5
            query    = 'RAG 文档切分与 embedding 入库流程是怎样的？'
            topK     = 5
            note     = 'course-5 主样例'
        },
        [pscustomobject]@{
            courseId = 1
            query    = 'Spring Boot 自动配置与事务失效场景有哪些？'
            topK     = 3
            note     = '跨课程过滤对照'
        }
    )
    $searchNo = 0
    foreach ($spec in $searchSpecs) {
        $searchNo++
        $traceId = "seed-search-$($script:RunStamp)-$($spec.courseId)-$searchNo"
        $searchBody = [ordered]@{
            courseId = [long]$spec.courseId
            query    = [string]$spec.query
            topK     = [int]$spec.topK
            traceId  = $traceId
        }
        $searchData = Invoke-InternalApi -Method POST -Path '/internal/v1/rag/search' -BodyObject $searchBody -TraceId $traceId
        $chunks = @($searchData.chunks)
        Write-Log ("search#{0} courseId={1} topK={2} query='{3}' -> hits={4}（{5}）" -f
            $searchNo, $spec.courseId, $spec.topK, $spec.query, $chunks.Count, $spec.note)
        Assert-Seed ($chunks.Count -gt 0) "检索无命中（courseId=$($spec.courseId)），seed 可能未生效"
        $entry = $script:Entries | Where-Object { $_.courseId -eq $spec.courseId } | Select-Object -First 1
        $searchRecord = [pscustomobject]@{
            courseId = [int]$spec.courseId
            query    = [string]$spec.query
            topK     = [int]$spec.topK
            hits     = $chunks.Count
            chunks   = @()
        }
        for ($rank = 0; $rank -lt $chunks.Count; $rank++) {
            $chunk = $chunks[$rank]
            Assert-Seed ([long]$chunk.courseId -eq [long]$spec.courseId) "检索返回跨课程 chunk（courseId=$($chunk.courseId)）"
            Assert-Seed ([string]$chunk.title -eq [string]$entry.title) '检索返回的 title 与清单不一致'
            $content = ([string]$chunk.content) -replace '\s+', ' '
            $preview = if ($content.Length -gt 120) { $content.Substring(0, 120) + '...' } else { $content }
            Write-Log ("  #{0} similarity={1} chunkId={2} documentId={3} chunkNo={4} title={5} content={6}" -f
                ($rank + 1), $chunk.similarity, $chunk.chunkId, $chunk.documentId, $chunk.chunkNo, $chunk.title, $preview)
            $searchRecord.chunks += [pscustomobject]@{
                rank       = $rank + 1
                chunkId    = [long]$chunk.chunkId
                documentId = [long]$chunk.documentId
                courseId   = [long]$chunk.courseId
                chunkNo    = [int]$chunk.chunkNo
                similarity = $chunk.similarity
                title      = [string]$chunk.title
                preview    = $preview
            }
        }
        $script:SearchResult += $searchRecord
        Write-Ok ("search#{0} 全部命中 courseId={1}（跨课程不可见）" -f $searchNo, $spec.courseId)
    }

    # =====================================================================
    Write-Section 'SEED 汇总'
    # =====================================================================
    Write-Log ("真实 embedding: 已调用 DashScope text-embedding-v3（1024 维），6 篇共 {0} chunk 全部 embedding 非空" -f $totalChunks)
    foreach ($result in $script:Results) {
        Write-Log ("courseId={0} documentId={1} taskId={2} version={3} chunkCount={4} status={5}" -f
            $result.courseId, $result.documentId, $result.taskId, $result.version, $result.chunkCount, $result.status)
    }
    Write-Log ("幂等: course-5 重复 ingest -> sameTaskId={0}，DB 计数 {1} -> {2}" -f
        $script:Idempotency.sameTaskId,
        ($script:Idempotency.before | ConvertTo-Json -Compress),
        ($script:Idempotency.after | ConvertTo-Json -Compress))
    Write-Log "SEED RESULT: SUCCESS"

    # 结果 JSON（$env:TEMP\m2-seed 下，供证据引用；不属于交付文件）
    $summaryObject = [ordered]@{
        runStamp          = $script:RunStamp
        generatedAt       = (Get-Date).ToString('o')
        repoRoot          = $script:RepoRoot
        aiPort            = $script:AiPort
        kbPort            = $script:KbPort
        jarPath           = $script:JarPath
        jarBuiltAt        = (Get-Item -LiteralPath $script:JarPath).LastWriteTime.ToString('o')
        javaHome          = $env:JAVA_HOME
        pgTarget          = "$($script:DbHost):$($script:DbPort)/$($script:DbName)"
        dashscopeKeySource = $dashscopeSource
        allowPrivateAddressesCli = '--app.ai.rag.ingest.allow-private-addresses=true'
        courses           = @($script:Results)
        db                = $script:DbSnapshot
        idempotency       = $script:Idempotency
        search            = @($script:SearchResult)
        logs              = [ordered]@{
            seed   = $script:SeedLogPath
            aiOut  = $script:AiOutLog
            aiErr  = $script:AiErrLog
            jwOut  = $script:JwOutLog
            jwErr  = $script:JwErrLog
        }
    }
    [System.IO.File]::WriteAllText(
        $script:ResultJsonPath,
        ($summaryObject | ConvertTo-Json -Depth 12),
        [System.Text.UTF8Encoding]::new($false))
    Write-Log "结果 JSON: $($script:ResultJsonPath)"
    Write-Log "seed 日志: $($script:SeedLogPath)"
    Write-Log "ai-service 日志: $($script:AiOutLog)"
    Write-Log "jwebserver 日志: $($script:JwOutLog)"
}
finally {
    Write-Section '清理（finally：停止本次启动的进程，保留开发库已 seed 数据）'
    foreach ($proc in @($script:AiProc, $script:KbProc)) {
        if ($null -eq $proc) {
            continue
        }
        try {
            if (-not $proc.HasExited) {
                Write-Log "停止进程 pid=$($proc.Id) name=$($proc.ProcessName)"
                Stop-Process -Id $proc.Id -Force -ErrorAction Stop
                $proc.WaitForExit(10000) | Out-Null
            } else {
                Write-Log "进程已退出 pid=$($proc.Id) name=$($proc.ProcessName)"
            }
        } catch {
            Write-WarnLine "停止进程 pid=$($proc.Id) 失败：$($_.Exception.Message)"
        }
    }
    Start-Sleep -Milliseconds 800
    Write-Log ("清理后端口: 8080={0} 8081={1} 8099={2}（8080 为既有业务实例，全程未触碰）" -f
        (Test-PortListening -Port 8080), (Test-PortListening -Port 8081), (Test-PortListening -Port 8099))
    Write-Log '开发库 campuslearn_ai 已 seed 的 rag_* 数据保留（脚本不清理）'
}
