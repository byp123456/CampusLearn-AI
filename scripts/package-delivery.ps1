<#
.SYNOPSIS
    CampusLearn AI 里程碑交付打包 / 只读校验脚本（M4 T4.1 / 决策 D-M4-01）。

.DESCRIPTION
    从 git HEAD + 白名单工作区交付文件生成里程碑交付 zip，或只读校验已发布交付包：

      delivery/CampusLearn-AI-<milestone>-<yyyyMMdd>.zip

    里程碑配置（$script:MilestoneProfiles）：
      - M1.8 / M2 / M3：**已冻结发布**（2026-12-05 G7，同批快照 HEAD ebbafa8）。
        这三个包的内容与 SHA256 已写入发布证据，**禁止重打包**（重打包会改变已发布
        SHA256 并使发布证据失效）；仅允许 `-VerifyOnly` 只读校验其完整性/SHA256。
      - M4：**可打包**（当前 HEAD 8f9e1a8 全量工作树；G7 前候选交付包）。内容 = git
        HEAD 提交内容 + 白名单工作区交付文件（见下）；M4 G6/G7 完成后可用于发布。

    内容来源与边界（M4）：
      - 主体：git HEAD 提交内容（已跟踪文件，含全部 M4 已提交改动）。工作区未提交的
        用户改动（CampusLearn_AI_PRD.md 修改、docs/resume/ 删除）一律不进入交付包；
      - 追加白名单工作区交付文件（交付物本身，可能尚未提交）：
          scripts/package-delivery.ps1、delivery/README.md、
          docs/demo/M4-demo-script.md、docs/demo/M4-defense-outline.md、
          docs/evidence/M4-g4-verification.md、docs/reviews/M4-review.md
        （不存在的可选文件跳过并告警；delivery/README.md 必须存在）；
      - 排除：.env*（含 .env.local）、.git/、target/、node_modules/、dist/、logs/、
        delivery/*.zip、docs/resume/、*.log、*.pid、IDE/临时文件；
      - 每个 zip 内置 BUILD-INFO.md（里程碑 / HEAD / 日期 / 测试基线 / 契约版本 /
        Flyway 版本 / 发布门禁与已知限制）与 MANIFEST.sha256（相对路径 + SHA256，可离线校验）。

    生成后自校验（任一失败即报错退出，不产出"看似成功"的包）：
      1. zip 条目数量 / 压缩前总大小 / zip 文件 SHA256；
      2. 禁止项 = 0（.env*、target、node_modules、dist、logs、docs/resume、.git、delivery/*.zip）；
      3. MANIFEST.sha256 与 zip 内容逐文件一致（缺失 / 多余 / 哈希不一致统计）；
      4. 密钥明文抽查（扫描打包的文本内容，命中数 = 0；只输出计数与文件名，不打印值）。

    只读校验模式（-VerifyOnly）：
      对已存在 zip 校验禁止项 / MANIFEST / 密钥 / 必需条目；M1.8/M2/M3 额外比对发布证据
      记录的 SHA256/大小/条目数（不一致即失败），M4 输出实际 SHA256/大小/条目数。

.PARAMETER Milestones
    里程碑列表，默认 M4。可取值：M4（打包）；M1.8 / M2 / M3（仅 -VerifyOnly 校验）。

.PARAMETER Date
    交付日期 yyyyMMdd（可选，默认当天），用于 zip 文件名与 BUILD-INFO.md。

.PARAMETER OutputDirectory
    输出目录（可选，默认 <仓库根>/delivery）。

.PARAMETER Force
    覆盖已存在的 M4 交付包（重新生成/确定性验证用）。已冻结发布的 M1.8/M2/M3
    任何情况下都不允许重打包。

.PARAMETER VerifyOnly
    只读校验已存在的交付包，不生成/不覆盖任何 zip，也不写 staging。

.PARAMETER KeepStaging
    保留临时 staging 目录用于排障（默认校验后清理）。

.EXAMPLE
    pwsh -NoProfile -File scripts/package-delivery.ps1 -Milestones M4 -Date 20261205

.EXAMPLE
    pwsh -NoProfile -File scripts/package-delivery.ps1 -VerifyOnly -Milestones M1.8,M2,M3,M4

.EXAMPLE
    pwsh -NoProfile -File scripts/package-delivery.ps1 -Milestones M4 -Date 20261205 -Force

.NOTES
    发布基线常量（测试数 / 发布门禁 / 环境红门禁）按里程碑维护在 $script:MilestoneProfiles；
    后续里程碑发布时新增 profile 并同步 delivery/README.md 与 docs/evidence/release-delivery.md。
    脚本不执行 git commit，也不修改任何源码 / 契约 / 用户文件。
#>
#Requires -Version 7.0
[CmdletBinding()]
param(
    [string[]]$Milestones = @('M4'),
    [string]$Date = (Get-Date -Format 'yyyyMMdd'),
    [string]$OutputDirectory = 'delivery',
    [switch]$Force,
    [switch]$VerifyOnly,
    [switch]$KeepStaging
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# ==========================================================================================
# 常量
# ==========================================================================================

$script:ProjectName = 'CampusLearn AI'
$script:RepoRoot = if ($PSScriptRoot) { Split-Path -Parent $PSScriptRoot } else { (Get-Location).Path }
$script:RepoRoot = (Resolve-Path -LiteralPath $script:RepoRoot).Path
$script:TempRoot = [System.IO.Path]::GetTempPath()

# ==========================================================================================
# 里程碑配置（发布基线 / 冻结包元数据 / 工作区白名单）
# ==========================================================================================

# 已冻结发布的 M1.8/M2/M3 元数据（2026-12-05 G7 同批发布，快照 HEAD ebbafa8；
# 与 docs/evidence/release-delivery.md §3、delivery/README.md §2 保持一致）。
# 冻结包禁止重打包；-VerifyOnly 会逐项比对下列期望值。
$script:PublishedPackages = [ordered]@{
    'M1.8' = [pscustomobject]@{
        ZipFileName       = 'CampusLearn-AI-M1.8-20261205.zip'
        SizeBytes         = [long]2548350
        Sha256            = '6cb8dfae52eb7d953f56b467c06c3ba6d0b616a09c34fb266e2d14ac6fa6333f'
        EntryCount        = 911
        ManifestLines     = 910
        UncompressedBytes = [long]6378319
    }
    'M2'   = [pscustomobject]@{
        ZipFileName       = 'CampusLearn-AI-M2-20261205.zip'
        SizeBytes         = [long]2548345
        Sha256            = '4a1da901c2069240cd017b1ca3c26f4678a485eafd372c9a1228c27147551470'
        EntryCount        = 911
        ManifestLines     = 910
        UncompressedBytes = [long]6378315
    }
    'M3'   = [pscustomobject]@{
        ZipFileName       = 'CampusLearn-AI-M3-20261205.zip'
        SizeBytes         = [long]2548349
        Sha256            = '0e0c0d952388c992f82cfb7abd37ac4a2057b28b8bc3d3d4e4d2c6b4e382669a'
        EntryCount        = 911
        ManifestLines     = 910
        UncompressedBytes = [long]6378315
    }
}

# 里程碑 profile：Frozen=true 的里程碑只读校验；Frozen=false 的里程碑可打包（-Milestones）。
# 发布基线常量口径：M4 = 2026-12-05 M4 G4/G5 后实测；M1.8/M2/M3 = 2026-12-05 G7 发布基线。
$script:CurrentHeadShort = (git -C $script:RepoRoot rev-parse --short HEAD).Trim()
$script:CurrentHeadFull = (git -C $script:RepoRoot rev-parse HEAD).Trim()

$script:MilestoneProfiles = @{
    'M1.8' = [pscustomobject]@{
        Frozen               = $true
        CodeBaseline         = 'git HEAD ebbafa8（M1.8/M2/M3 同批 G7 发布快照；不含 M4 硬化改动，属发布基线）'
        BusinessTests        = '558 tests（M1.8/M2/M3 G6 发布基线：0 fail / 0 error / 0 skip）'
        AiServiceTests       = '319 tests（M3 G6 发布基线：0 fail / 0 error / 0 skip）'
        FrontendTests        = '63 个测试文件 / 491 tests（Vitest）'
        E2E                  = 'M3 E2E 8/8；M2 E2E 5/5；M1.8 E2E smoke 51/51'
        ReleaseStatus        = 'M1.8 / M2 / M3 已于 2026-12-05 获 G7 批准发布（同批，HEAD ebbafa8）'
        EnvGates             = 'Docker/Testcontainers、Redis 7.x、Playwright 环境红门禁已由 G7 书面接受（D-M4-02 / D-M4-03 / D-M4-06）'
        WorkingTreeOverrides = @('scripts/package-delivery.ps1', 'delivery/README.md')
    }
    'M2' = [pscustomobject]@{
        Frozen               = $true
        CodeBaseline         = 'git HEAD ebbafa8（M1.8/M2/M3 同批 G7 发布快照；不含 M4 硬化改动，属发布基线）'
        BusinessTests        = '558 tests（M1.8/M2/M3 G6 发布基线：0 fail / 0 error / 0 skip）'
        AiServiceTests       = '319 tests（M3 G6 发布基线：0 fail / 0 error / 0 skip）'
        FrontendTests        = '63 个测试文件 / 491 tests（Vitest）'
        E2E                  = 'M3 E2E 8/8；M2 E2E 5/5；M1.8 E2E smoke 51/51'
        ReleaseStatus        = 'M1.8 / M2 / M3 已于 2026-12-05 获 G7 批准发布（同批，HEAD ebbafa8）'
        EnvGates             = 'Docker/Testcontainers、Redis 7.x、Playwright 环境红门禁已由 G7 书面接受（D-M4-02 / D-M4-03 / D-M4-06）'
        WorkingTreeOverrides = @('scripts/package-delivery.ps1', 'delivery/README.md')
    }
    'M3' = [pscustomobject]@{
        Frozen               = $true
        CodeBaseline         = 'git HEAD ebbafa8（M1.8/M2/M3 同批 G7 发布快照；不含 M4 硬化改动，属发布基线）'
        BusinessTests        = '558 tests（M1.8/M2/M3 G6 发布基线：0 fail / 0 error / 0 skip）'
        AiServiceTests       = '319 tests（M3 G6 发布基线：0 fail / 0 error / 0 skip）'
        FrontendTests        = '63 个测试文件 / 491 tests（Vitest）'
        E2E                  = 'M3 E2E 8/8；M2 E2E 5/5；M1.8 E2E smoke 51/51'
        ReleaseStatus        = 'M1.8 / M2 / M3 已于 2026-12-05 获 G7 批准发布（同批，HEAD ebbafa8）'
        EnvGates             = 'Docker/Testcontainers、Redis 7.x、Playwright 环境红门禁已由 G7 书面接受（D-M4-02 / D-M4-03 / D-M4-06）'
        WorkingTreeOverrides = @('scripts/package-delivery.ps1', 'delivery/README.md')
    }
    'M4' = [pscustomobject]@{
        Frozen               = $false
        CodeBaseline         = "git HEAD $script:CurrentHeadShort 全量工作树（含 M4 安全硬化/Playwright/压测演练/交付脚本等全部已提交改动）"
        BusinessTests        = '622 tests（M4 G4 在 8f9e1a8 实测：连续 5 轮 622 / 0 fail / 0 error / 0 skip）'
        AiServiceTests       = '319 tests（M4 G4 实测：319 / 0 / 0 / 0；54 个测试类）'
        FrontendTests        = '63 个测试文件 / 491 tests（Vitest；type-check 与 build 通过）'
        E2E                  = 'Playwright 5/5（系统 Microsoft Edge msedge channel 23.0s；chromium 二进制环境阻塞已登记）'
        ReleaseStatus        = "M4 G1 已批准；G4 PASS（WITH RISKS）；G5 r2 APPROVE WITH FINDINGS（r1 5 major 闭环，文档/证据修复中）；G6/G7 尚未完成——本包为 G7 前候选交付包，不代表已发布"
        EnvGates             = 'Docker/Testcontainers、Redis 7.x、Playwright chromium 环境红门禁已由用户书面接受（D-M4-02/03/06）；G7 需逐项签收残余风险'
        WorkingTreeOverrides = @(
            'scripts/package-delivery.ps1',
            'delivery/README.md',
            'docs/demo/M4-demo-script.md',
            'docs/demo/M4-defense-outline.md',
            'docs/evidence/M4-g4-verification.md',
            'docs/reviews/M4-review.md'
        )
    }
}

# 工作区白名单文件（交付物本身可能尚未提交）：按里程碑 profile 取列表，原样追加；
# delivery/README.md 为硬性要求，其余文件缺失时告警跳过。
$script:RequiredWorkingTreeOverrides = @('delivery/README.md')

# 全局排除规则（白名单之前的硬排除；同时用于生成后的禁止项校验）
$script:ExcludeRegexes = @(
    '(^|/)\.git(/|$)',
    '(^|/)\.env(\.|$)',
    '(^|/)target(/|$)',
    '(^|/)node_modules(/|$)',
    '(^|/)dist(/|$)',
    '(^|/)logs(/|$)',
    '(^|/)\.idea(/|$)',
    '(^|/)\.vscode(/|$)',
    '^docs/resume(/|$)',
    '^delivery(/|$)',
    '\.(iml|ipr|iws|log|pid|tmp|swp)$'
)

# 生成后校验用的禁止项分类（与任务书排除清单一一对应）
$script:ForbiddenCategories = [ordered]@{
    '.env*（含 .env.local）' = '(^|/)\.env(\.|$)'
    'target/'                = '(^|/)target(/|$)'
    'node_modules/'          = '(^|/)node_modules(/|$)'
    'dist/'                  = '(^|/)dist(/|$)'
    'logs/'                  = '(^|/)logs(/|$)'
    'docs/resume/'           = '(^|/)docs/resume(/|$)'
    '.git/'                  = '(^|/)\.git(/|$)'
    'delivery/*.zip'         = '^delivery/.*\.zip$'
    '*.log / *.pid'          = '\.(log|pid)$'
}

# 密钥明文抽查模式（只报计数与文件名，不打印匹配值）
$script:SecretPatterns = @(
    [pscustomobject]@{ Name = 'DashScope/API Key 明文（sk- 长串）'; Regex = '\bsk-[A-Za-z0-9_-]{16,}\b' },
    [pscustomobject]@{ Name = 'AWS AccessKey（AKIA）'; Regex = '\bAKIA[0-9A-Z]{16}\b' },
    [pscustomobject]@{ Name = 'PEM 私钥块'; Regex = '-----BEGIN [A-Z ]*PRIVATE KEY-----' }
)

# 不当作文本扫描的二进制扩展名
$script:BinaryExtensions = @(
    '.jar', '.zip', '.png', '.jpg', '.jpeg', '.gif', '.webp', '.ico', '.bmp',
    '.pdf', '.mp4', '.webm', '.woff', '.woff2', '.ttf', '.otf', '.eot',
    '.class', '.so', '.dll', '.exe', '.bin', '.gz', '.tar'
)

# ==========================================================================================
# 输出辅助
# ==========================================================================================

function Write-Step {
    param([Parameter(Mandatory)][string]$Message)
    Write-Host ''
    Write-Host "==> $Message" -ForegroundColor Cyan
}

function Write-Detail {
    param([string]$Message)
    Write-Host "    $Message"
}

function Write-Ok {
    param([string]$Message)
    Write-Host "    [OK] $Message" -ForegroundColor Green
}

function Write-Warn {
    param([string]$Message)
    Write-Host "    [WARN] $Message" -ForegroundColor Yellow
}

function Format-Size {
    param([Parameter(Mandatory)][long]$Bytes)
    if ($Bytes -ge 1MB) { return ('{0:N2} MB' -f ($Bytes / 1MB)) }
    if ($Bytes -ge 1KB) { return ('{0:N1} KB' -f ($Bytes / 1KB)) }
    return ('{0} B' -f $Bytes)
}

function ConvertTo-HexLower {
    param([Parameter(Mandatory)][byte[]]$Bytes)
    return [System.Convert]::ToHexString($Bytes).ToLowerInvariant()
}

# ==========================================================================================
# git 辅助
# ==========================================================================================

function Get-GitText {
    param([Parameter(Mandatory)][string[]]$Arguments)
    $output = & git -C $script:RepoRoot @Arguments 2>&1
    $exitCode = $LASTEXITCODE
    if ($exitCode -ne 0) {
        $detail = ($output | ForEach-Object { $_.ToString() }) -join ' | '
        throw "git $($Arguments -join ' ') 失败（exit=$exitCode）：$detail"
    }
    return @($output | ForEach-Object { $_.ToString() })
}

function Get-HeadPaths {
    # -z 输出以 NUL 分隔，兼容含空格/中文的路径
    $output = & git -C $script:RepoRoot ls-tree -r -z --name-only HEAD 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "git ls-tree 失败（exit=$LASTEXITCODE）：$((($output | ForEach-Object { $_.ToString() }) -join ' | '))"
    }
    $joined = ($output | ForEach-Object { $_.ToString() }) -join "`n"
    return @(
        $joined.Split([char]0) |
            Where-Object { $_.Length -gt 0 } |
            ForEach-Object { $_.Replace("`r", '').Replace("`n", '') }
    )
}

# ==========================================================================================
# 路径白名单 / 排除判断
# ==========================================================================================

function Test-ExcludedPath {
    param([Parameter(Mandatory)][string]$RelativePath)
    $p = $RelativePath -replace '\\', '/'
    foreach ($pattern in $script:ExcludeRegexes) {
        if ($p -match $pattern) { return $true }
    }
    return $false
}

function Test-IncludedHeadPath {
    # 白名单：只收录任务书约定范围内的 HEAD 文件
    param([Parameter(Mandatory)][string]$RelativePath)
    $p = $RelativePath -replace '\\', '/'
    if (Test-ExcludedPath -RelativePath $p) { return $false }

    # 根级工程文件（HEAD 已跟踪；排除规则已生效）
    if ($p -notmatch '/') { return $true }

    # Maven wrapper / 业务单体 / ai-service / 前端 / 脚本 / 文档
    if ($p -like '.mvn/*') { return $true }
    if ($p -eq 'campuslearn-core/pom.xml') { return $true }
    if ($p -like 'campuslearn-core/src/*') { return $true }
    if ($p -eq 'ai-service/pom.xml') { return $true }
    if ($p -eq 'ai-service/mvnw' -or $p -eq 'ai-service/mvnw.cmd') { return $true }
    if ($p -like 'ai-service/.mvn/*') { return $true }
    if ($p -like 'ai-service/src/*') { return $true }
    if ($p -like 'frontend/src/*') { return $true }
    if ($p -like 'frontend/public/*') { return $true }                              # 静态资源（index.html 引用）
    if ($p -like 'frontend/e2e/*') { return $true }                                 # M4 Playwright E2E（关键路径自动化）
    if ($p -like 'frontend/*' -and $p -notmatch '^frontend/.*/') { return $true }  # 前端根级配置（.env* 已被排除）
    if ($p -like 'scripts/*') { return $true }
    if ($p -like 'docs/*') { return $true }

    return $false
}

function Test-ForbiddenZipEntry {
    <# 校验 zip 条目是否命中禁止项；返回分类名或 $null #>
    param([Parameter(Mandatory)][string]$EntryName)
    $p = $EntryName -replace '\\', '/'
    foreach ($category in $script:ForbiddenCategories.Keys) {
        if ($p -match $script:ForbiddenCategories[$category]) { return $category }
    }
    return $null
}

# ==========================================================================================
# 打包 / 校验
# ==========================================================================================

function New-DeliveryZip {
    param(
        [Parameter(Mandatory)][string]$StagingDirectory,
        [Parameter(Mandatory)][string[]]$RelativeFiles,
        [Parameter(Mandatory)][string]$OutputPath,
        [Parameter(Mandatory)][DateTimeOffset]$EntryTimestamp
    )

    $tmpZip = "$OutputPath.tmp"
    if (Test-Path -LiteralPath $tmpZip) { Remove-Item -LiteralPath $tmpZip -Force }

    $fileStream = [System.IO.File]::Open($tmpZip, [System.IO.FileMode]::CreateNew, [System.IO.FileAccess]::Write)
    try {
        $zip = [System.IO.Compression.ZipArchive]::new(
            $fileStream,
            [System.IO.Compression.ZipArchiveMode]::Create,
            $false,
            [System.Text.Encoding]::UTF8)
        try {
            foreach ($rel in $RelativeFiles) {
                $srcPath = Join-Path $StagingDirectory ($rel.Replace('/', [System.IO.Path]::DirectorySeparatorChar))
                if (-not (Test-Path -LiteralPath $srcPath -PathType Leaf)) {
                    throw "打包源文件缺失：$rel"
                }
                $entry = $zip.CreateEntry($rel, [System.IO.Compression.CompressionLevel]::Optimal)
                $entry.LastWriteTime = $EntryTimestamp
                $entryStream = $entry.Open()
                try {
                    $inputStream = [System.IO.File]::OpenRead($srcPath)
                    try { $inputStream.CopyTo($entryStream) } finally { $inputStream.Dispose() }
                } finally { $entryStream.Dispose() }
            }
        } finally { $zip.Dispose() }
    } finally { $fileStream.Dispose() }

    Move-Item -LiteralPath $tmpZip -Destination $OutputPath -Force
}

function Write-ManifestFile {
    param(
        [Parameter(Mandatory)][string]$StagingDirectory,
        [Parameter(Mandatory)][string[]]$RelativeFiles
    )
    $lines = [System.Collections.Generic.List[string]]::new()
    foreach ($rel in ($RelativeFiles | Sort-Object)) {
        $absPath = Join-Path $StagingDirectory ($rel.Replace('/', [System.IO.Path]::DirectorySeparatorChar))
        $hash = (Get-FileHash -LiteralPath $absPath -Algorithm SHA256).Hash.ToLowerInvariant()
        $lines.Add(('{0}  {1}' -f $hash, $rel))
    }
    $manifestPath = Join-Path $StagingDirectory 'MANIFEST.sha256'
    $text = ($lines -join "`n") + "`n"
    [System.IO.File]::WriteAllText($manifestPath, $text, [System.Text.UTF8Encoding]::new($false))
    return $manifestPath
}

function Get-ZipEntryText {
    param(
        [Parameter(Mandatory)]$Entry,
        [Parameter(Mandatory)][byte[]]$Bytes
    )
    $stream = [System.IO.MemoryStream]::new($Bytes)
    $reader = [System.IO.StreamReader]::new($stream, [System.Text.Encoding]::UTF8, $true)
    try { return $reader.ReadToEnd() } finally { $reader.Dispose(); $stream.Dispose() }
}

function Test-DeliveryZip {
    param(
        [Parameter(Mandatory)][string]$ZipPath,
        [Parameter(Mandatory)][string]$Milestone,
        [int]$ExpectedFileCount = 0,
        [int]$ExpectedManifestLines = 0,
        [long]$ExpectedUncompressedBytes = 0,
        [long]$ExpectedSizeBytes = 0,
        [string]$ExpectedSha256 = ''
    )

    $fileInfo = Get-Item -LiteralPath $ZipPath
    $zipSha256 = (Get-FileHash -LiteralPath $ZipPath -Algorithm SHA256).Hash.ToLowerInvariant()

    if ($ExpectedSha256 -and $zipSha256 -ne $ExpectedSha256.ToLowerInvariant()) {
        throw "[$Milestone] zip SHA256 与发布证据不一致：实际 $zipSha256，期望 $($ExpectedSha256.ToLowerInvariant())"
    }
    if ($ExpectedSizeBytes -gt 0 -and [long]$fileInfo.Length -ne $ExpectedSizeBytes) {
        throw "[$Milestone] zip 文件大小与发布证据不一致：实际 $([long]$fileInfo.Length)，期望 $ExpectedSizeBytes"
    }

    $zip = [System.IO.Compression.ZipFile]::OpenRead($ZipPath)
    try {
        $allEntries = @($zip.Entries)
        $fileEntries = @($allEntries | Where-Object { -not $_.FullName.EndsWith('/') })

        if ($ExpectedFileCount -gt 0 -and $fileEntries.Count -ne $ExpectedFileCount) {
            throw "[$Milestone] zip 文件条目数不符：实际 $($fileEntries.Count)，期望 $ExpectedFileCount"
        }

        $uncompressed = [long]0
        $entryHashes = @{}
        $forbidden = [System.Collections.Generic.List[string]]::new()
        $secretHits = [System.Collections.Generic.List[string]]::new()
        $textScanned = 0

        foreach ($entry in $fileEntries) {
            $name = $entry.FullName -replace '\\', '/'
            $uncompressed += $entry.Length

            # 禁止项
            $category = Test-ForbiddenZipEntry -EntryName $name
            if ($category) { $forbidden.Add("$category <- $name") }

            # 路径安全检查
            if ($name.StartsWith('/') -or $name -match '(^|/)\.\.(/|$)') {
                throw "[$Milestone] zip 含非法路径：$name"
            }

            # 读取条目字节（流式读入内存；交付包整体约数 MB，安全）
            $memoryStream = [System.IO.MemoryStream]::new()
            $entryStream = $entry.Open()
            try { $entryStream.CopyTo($memoryStream) } finally { $entryStream.Dispose() }
            $bytes = $memoryStream.ToArray()
            $memoryStream.Dispose()
            $entryHashes[$name] = ConvertTo-HexLower -Bytes ([System.Security.Cryptography.SHA256]::HashData($bytes))

            # 密钥明文抽查（跳过二进制 / 超大文本）
            $ext = [System.IO.Path]::GetExtension($name).ToLowerInvariant()
            if ($script:BinaryExtensions -notcontains $ext -and $bytes.Length -le 5MB) {
                $textScanned++
                $text = $null
                try {
                    $text = [System.Text.Encoding]::UTF8.GetString($bytes)
                } catch {
                    $text = $null
                }
                if ($null -ne $text) {
                    foreach ($pattern in $script:SecretPatterns) {
                        if ($text -match $pattern.Regex) {
                            $secretHits.Add("$($pattern.Name) <- $name")
                        }
                    }
                }
            }
        }

        if ($ExpectedUncompressedBytes -gt 0 -and $uncompressed -ne $ExpectedUncompressedBytes) {
            throw "[$Milestone] zip 压缩前总大小不符：实际 $uncompressed，期望 $ExpectedUncompressedBytes"
        }

        # 必需条目
        foreach ($required in @('BUILD-INFO.md', 'MANIFEST.sha256')) {
            if (-not $entryHashes.ContainsKey($required)) {
                throw "[$Milestone] zip 缺少必需文件：$required"
            }
        }

        # MANIFEST.sha256 逐文件核对
        $manifestBytes = [System.IO.MemoryStream]::new()
        $manifestStream = $zip.GetEntry('MANIFEST.sha256').Open()
        try { $manifestStream.CopyTo($manifestBytes) } finally { $manifestStream.Dispose() }
        $manifestText = [System.Text.Encoding]::UTF8.GetString($manifestBytes.ToArray())
        $manifestBytes.Dispose()

        $manifestHashes = @{}
        $manifestLineCount = 0
        $badFormat = 0
        foreach ($line in ($manifestText -split "`n")) {
            $trimmed = $line.TrimEnd("`r")
            if ($trimmed.Length -eq 0) { continue }
            $manifestLineCount++
            if ($trimmed -notmatch '^([0-9a-f]{64})  (.+)$') { $badFormat++; continue }
            $manifestHashes[$Matches[2]] = $Matches[1]
        }

        $missing = 0
        $mismatch = 0
        foreach ($path in $manifestHashes.Keys) {
            if (-not $entryHashes.ContainsKey($path)) { $missing++ }
            elseif ($entryHashes[$path] -ne $manifestHashes[$path]) { $mismatch++ }
        }
        $extra = 0
        foreach ($name in $entryHashes.Keys) {
            if ($name -eq 'MANIFEST.sha256') { continue }
            if (-not $manifestHashes.ContainsKey($name)) { $extra++ }
        }

        $result = [pscustomobject]@{
            Milestone             = $Milestone
            ZipFileName           = $fileInfo.Name
            ZipPath               = $fileInfo.FullName
            SizeBytes             = [long]$fileInfo.Length
            SizeText              = Format-Size -Bytes ([long]$fileInfo.Length)
            Sha256                = $zipSha256
            FileCount             = [int]$fileEntries.Count
            UncompressedBytes     = [long]$uncompressed
            ForeignDirectoryCount = [int]@($allEntries | Where-Object { $_.FullName.EndsWith('/') }).Count
            ManifestLines         = [int]$manifestLineCount
            ManifestBadFormat     = [int]$badFormat
            ManifestMissing       = [int]$missing
            ManifestMismatch      = [int]$mismatch
            ManifestExtra         = [int]$extra
            ForbiddenViolations   = [int]$forbidden.Count
            SecretHits            = [int]$secretHits.Count
            SecretFilesScanned    = [int]$textScanned
            ForbiddenDetail       = @($forbidden)
            SecretDetail          = @($secretHits)
        }

        if ($result.ForbiddenViolations -ne 0) {
            throw "[$Milestone] zip 命中禁止项 $($result.ForbiddenViolations) 个：$($forbidden -join '; ')"
        }
        if ($result.SecretHits -ne 0) {
            throw "[$Milestone] zip 密钥明文抽查命中 $($result.SecretHits) 处（文件名：$($secretHits -join '; ')）"
        }
        if ($result.ManifestBadFormat -ne 0 -or $result.ManifestMissing -ne 0 -or
            $result.ManifestMismatch -ne 0 -or $result.ManifestExtra -ne 0) {
            throw ("[$Milestone] MANIFEST 校验失败：格式错误=$($result.ManifestBadFormat) 缺失=$($result.ManifestMissing) " +
                "哈希不一致=$($result.ManifestMismatch) 未登记=$($result.ManifestExtra)")
        }
        if ($result.ManifestLines -ne ($result.FileCount - 1)) {
            throw "[$Milestone] MANIFEST 行数应等于 zip 文件条目数-1：行数=$($result.ManifestLines)，条目数=$($result.FileCount)"
        }
        if ($ExpectedManifestLines -gt 0 -and $result.ManifestLines -ne $ExpectedManifestLines) {
            throw "[$Milestone] MANIFEST 行数不符：实际 $($result.ManifestLines)，期望 $ExpectedManifestLines"
        }

        return $result
    } finally {
        $zip.Dispose()
    }
}

function New-BuildInfoContent {
    param(
        [Parameter(Mandatory)][string]$Milestone,
        [Parameter(Mandatory)]$Profile,
        [string[]]$AddedOverrides = @()
    )
    $overrideLines = if ($AddedOverrides.Count -gt 0) {
        (($AddedOverrides | Sort-Object | ForEach-Object { '- ' + '`' + $_ + '`' }) -join "`n")
    } else {
        '- （无工作区追加文件，全部内容取自 git HEAD）'
    }
    $content = @"
# BUILD-INFO — CampusLearn AI 交付包（$Milestone）

| 项 | 值 |
| --- | --- |
| 里程碑 | $Milestone |
| 打包内容基线 | $($Profile.CodeBaseline) |
| 实际 HEAD | git HEAD $headFull（$headShort，分支 $headBranch） |
| HEAD 提交 | $headSubject |
| HEAD 提交时间 | $headCommitterDate |
| 打包日期 | $dateDisplay（Asia/Shanghai） |
| 生成脚本 | scripts/package-delivery.ps1（PowerShell 7） |
| 业务单体测试基线 | $($Profile.BusinessTests) |
| ai-service 测试基线 | $($Profile.AiServiceTests) |
| 前端测试基线 | $($Profile.FrontendTests) |
| E2E 基线 | $($Profile.E2E) |
| 接口契约 | $contractVersion |
| Flyway（业务单体 campuslearn-core） | $flywayBusiness |
| Flyway（ai-service） | $flywayAi |
| 发布门禁 / G7 状态 | $($Profile.ReleaseStatus) |
| 环境红门禁 | $($Profile.EnvGates) |
| 内容来源 | git HEAD $headShort 提交快照 + $($AddedOverrides.Count) 个白名单工作区交付文件 |

## 工作区白名单追加文件（工作区原样，可能尚未提交）

$overrideLines

## 内容说明

- 包含：根构建文件与工程配置、campuslearn-core/（src/main、src/test、pom.xml，含 Flyway V1–V12）、
  ai-service/（src、pom.xml、mvnw、.mvn，含 Flyway V1–V3）、frontend/（src、public 与前端配置，
  不含 node_modules/dist）、scripts/（含本打包脚本与压测/演练/种子脚本）、docs/（文档、规格、计划、
  决策、证据、评审、知识库、评测集、OpenAPI，不含 docs/resume/）、delivery/README.md。
- 不包含：.env*（含 .env.local；部署时按 delivery/README.md §6 的环境变量键名模板自建）、
  .git/、target/、node_modules/、dist/、logs/、delivery/*.zip、docs/resume/、*.log、*.pid、
  IDE/临时文件、用户未提交的 PRD 修改与 docs/resume 删除状态。
- 包内 delivery/README.md 为**打包时快照**：其「交付包清单」表的 SHA256/大小为打包后回填，
  包内版本显示为占位（`打包后回填`）。历史 M1.8/M2/M3 包内该快照另有条目计数写作 910/908
  与实际 911/909 不符的已知陈旧表述。**任一包内 README 的清单表均不作为权威值**，请以包外
  `delivery/README.md` §2 与 `docs/evidence/release-delivery.md` §3/§6 为准；包内文件完整性
  校验不依赖该表，使用 `MANIFEST.sha256`。

## 已知限制 / G7 待签项（摘要，详见 delivery/README.md §8）

- 若本包为 M4：M4 为 **G7 前候选交付包**，G6/G7 尚未完成，正式发布前需完成 G6 处置与 G7 逐项书面签收；
- 压测/演练证据基于 HEAD ebbafa8 基线二进制（MAJ-01），G4 已在 8f9e1a8 复跑，证据代表性待 G6/G7 接受；
- Redis / DB / DashScope 故障注入未实测，由 runbook 承接 + G7 接受；限流在 Redis 异常时 fail-closed；
- Testcontainers / container profile 代码未落地（MAJ-03），Docker 环境红门禁已书面接受；
- Redis 3.2.100 偏离交付基线 7.x；Playwright 使用系统 Edge（chromium 环境阻塞）；OSS 公共读、
  无签名 URL/防盗链；CSP 未启用；token 存 localStorage；AI 答疑非流式（SSE 为 P1）；
- 根 `README.md` / `docs/01-process.md` 的 M4 计数与交付状态为 G6/G7 待更新项（本包为 HEAD 快照，
  M4 G6/G7 收尾时提交更新；本轮只更新 delivery/README.md 与发布证据）。

## 校验

1. 解压本 zip；
2. 按 MANIFEST.sha256 逐文件核对 SHA256（校验片段见 delivery/README.md §4.2）；
3. 按 delivery/README.md §5 的「启动顺序」启动服务并做健康检查。

> 本文件由 scripts/package-delivery.ps1 自动生成，请勿手工修改。
"@
    return ($content -replace "`r`n", "`n")
}

# ==========================================================================================
# 参数校验与环境检查
# ==========================================================================================

Write-Step "[1/6] 参数与环境检查"

if ($null -eq $Milestones -or $Milestones.Count -eq 0) {
    throw '参数 -Milestones 不能为空（示例：-Milestones M4；只读校验：-VerifyOnly -Milestones M1.8,M2,M3,M4）'
}
# 兼容 `pwsh -File ... -Milestones M1.8,M2,M3` 把逗号串当作单个字符串传入的情况
$Milestones = @(
    $Milestones |
        ForEach-Object { $_ -split ',' } |
        Where-Object { -not [string]::IsNullOrWhiteSpace($_) } |
        ForEach-Object { $_.Trim() }
)
if ($Milestones.Count -eq 0) { throw '参数 -Milestones 拆分后为空' }
$seenMilestones = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::OrdinalIgnoreCase)
foreach ($ms in $Milestones) {
    if ([string]::IsNullOrWhiteSpace($ms)) { throw '参数 -Milestones 含空值' }
    if ($ms -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]*$') {
        throw "非法里程碑名 '$ms'：只允许字母/数字/点/下划线/连字符，且不得以点/连字符开头（防路径注入）"
    }
    if (-not $seenMilestones.Add($ms)) { throw "里程碑重复：$ms" }
    if (-not $script:MilestoneProfiles.ContainsKey($ms.ToUpperInvariant())) {
        throw "未知里程碑 '$ms'：已配置 M1.8 / M2 / M3（已冻结发布，仅 -VerifyOnly）与 M4（可打包）"
    }
}
$Milestones = @($Milestones)
$packableMilestones = @($Milestones | Where-Object { -not $script:MilestoneProfiles[$_.ToUpperInvariant()].Frozen })

if ($Date -notmatch '^\d{8}$') {
    throw "参数 -Date 格式必须为 yyyyMMdd（当前：$Date）"
}
try {
    [datetime]::ParseExact($Date, 'yyyyMMdd', [System.Globalization.CultureInfo]::InvariantCulture) | Out-Null
} catch {
    throw "参数 -Date 不是合法日期：$Date"
}
$dateDisplay = '{0}-{1}-{2}' -f $Date.Substring(0, 4), $Date.Substring(4, 2), $Date.Substring(6, 2)

Write-Detail "仓库根：$script:RepoRoot"
Write-Detail "里程碑：$($Milestones -join '、')；交付日期：$Date（$dateDisplay）"

if (-not (Get-Command git -ErrorAction SilentlyContinue)) { throw '未找到 git 命令' }
if (-not (Test-Path -LiteralPath (Join-Path $script:RepoRoot '.git'))) {
    throw "仓库根未找到 .git：$script:RepoRoot（脚本须位于 <repo>/scripts/ 下）"
}

$headFull = (@(Get-GitText -Arguments @('rev-parse', 'HEAD'))[0]).Trim()
$headShort = (@(Get-GitText -Arguments @('rev-parse', '--short=7', 'HEAD'))[0]).Trim()
$headSubject = (@(Get-GitText -Arguments @('log', '-1', '--format=%s'))[0]).Trim()
$headCommitterDate = (@(Get-GitText -Arguments @('log', '-1', '--format=%cI'))[0]).Trim()
$commitTimestamp = [DateTimeOffset]::Parse($headCommitterDate, [System.Globalization.CultureInfo]::InvariantCulture)

$headBranch = 'unknown'
try {
    $branchOutput = @(Get-GitText -Arguments @('rev-parse', '--abbrev-ref', 'HEAD'))
    $headBranch = ($branchOutput[0]).Trim()
} catch {
    $headBranch = 'unknown'
}

Write-Detail "HEAD：$headFull（$headShort，分支 $headBranch）"
Write-Detail "HEAD 提交：$headSubject（$headCommitterDate）"

# 输出目录
if ([System.IO.Path]::IsPathRooted($OutputDirectory)) {
    $outputPath = $OutputDirectory
} else {
    $outputPath = Join-Path $script:RepoRoot $OutputDirectory
}
if (-not (Test-Path -LiteralPath $outputPath)) {
    New-Item -ItemType Directory -Path $outputPath -Force | Out-Null
}
$outputPath = (Resolve-Path -LiteralPath $outputPath).Path
Write-Detail "输出目录：$outputPath"

# ==========================================================================================
# 只读校验模式（-VerifyOnly）：不写 staging、不生成/覆盖任何 zip
# ==========================================================================================

if ($VerifyOnly) {
    Write-Step '[verify] 只读校验交付包（不生成、不覆盖）'
    $verifyResults = @()
    foreach ($milestone in $Milestones) {
        $key = $milestone.ToUpperInvariant()
        $profile = $script:MilestoneProfiles[$key]
        if ($profile.Frozen) {
            $published = $script:PublishedPackages[$key]
            if ($null -eq $published) { throw "[$milestone] 缺少冻结包元数据，无法校验" }
            $zipName = $published.ZipFileName
            $zipPath = Join-Path $outputPath $zipName
            if (-not (Test-Path -LiteralPath $zipPath)) { throw "[$milestone] 交付包不存在：$zipName" }
            $result = Test-DeliveryZip -ZipPath $zipPath -Milestone $milestone `
                -ExpectedFileCount $published.EntryCount `
                -ExpectedManifestLines $published.ManifestLines `
                -ExpectedUncompressedBytes $published.UncompressedBytes `
                -ExpectedSizeBytes $published.SizeBytes `
                -ExpectedSha256 $published.Sha256
            $result | Add-Member -NotePropertyName Frozen -NotePropertyValue $true
            $result | Add-Member -NotePropertyName PublishedMatch -NotePropertyValue $true
        } else {
            $zipName = "CampusLearn-AI-$milestone-$Date.zip"
            $zipPath = Join-Path $outputPath $zipName
            if (-not (Test-Path -LiteralPath $zipPath)) { throw "[$milestone] 交付包不存在：$zipName" }
            $result = Test-DeliveryZip -ZipPath $zipPath -Milestone $milestone
            $result | Add-Member -NotePropertyName Frozen -NotePropertyValue $false
            $result | Add-Member -NotePropertyName PublishedMatch -NotePropertyValue $false
        }
        $verifyResults += $result
        $matchNote = if ($result.Frozen) { '（冻结包，SHA/大小/条目数与发布证据一致）' } else { '（未发布候选包，仅结构完整性校验）' }
        Write-Ok ("{0}：{1} / {2} 个文件 / SHA256 {3}{4}" -f
            $result.ZipFileName, $result.SizeText, $result.FileCount, $result.Sha256, $matchNote)
    }

    Write-Step '[verify] 汇总'
    $verifyResults | Format-Table Milestone, ZipFileName, SizeText, FileCount, ManifestLines, ForbiddenViolations, SecretHits, ManifestMismatch, Frozen -AutoSize |
        Out-String -Width 220 | Write-Host
    Write-Host ''
    Write-Host '交付包 SHA256：' -ForegroundColor Cyan
    foreach ($item in $verifyResults) {
        Write-Host ("  {0}`n    sha256={1}`n    size={2}（{3} bytes） / files={4} / manifest={5} / 压缩前={6} / 冻结包={7}" -f
            $item.ZipFileName, $item.Sha256, $item.SizeText, $item.SizeBytes, $item.FileCount, $item.ManifestLines,
            (Format-Size -Bytes $item.UncompressedBytes), $item.Frozen)
    }
    Write-Host ''
    Write-Ok '只读校验通过：禁止项 = 0、密钥明文命中 = 0、MANIFEST 全量一致；冻结包 SHA256/大小/条目数与发布证据一致'
    return $verifyResults
}

# 生成模式的里程碑约束：已冻结发布的 M1.8/M2/M3 禁止重打包（只能 -VerifyOnly）
$frozenRequested = @($Milestones | Where-Object { $script:MilestoneProfiles[$_.ToUpperInvariant()].Frozen })
if ($frozenRequested.Count -gt 0) {
    throw ("以下里程碑已冻结发布（HEAD ebbafa8，2026-12-05 G7），禁止重打包（会改变已发布 SHA256）：" +
        "$($frozenRequested -join '、')；请使用 -VerifyOnly -Milestones $($Milestones -join ',') 只读校验。")
}
if ($packableMilestones.Count -eq 0) {
    throw '所选里程碑均为冻结发布包（M1.8/M2/M3），无法生成；请使用 -VerifyOnly 校验。'
}
$overrideSignatures = @($packableMilestones |
    ForEach-Object { ($script:MilestoneProfiles[$_.ToUpperInvariant()].WorkingTreeOverrides) -join '|' } |
    Sort-Object -Unique)
if ($overrideSignatures.Count -gt 1) {
    throw '同批打包的里程碑工作区白名单不一致，请分开生成'
}
$script:ActiveWorkingTreeOverrides = @($script:MilestoneProfiles[$packableMilestones[0].ToUpperInvariant()].WorkingTreeOverrides)
Write-Detail "工作区白名单文件：$($script:ActiveWorkingTreeOverrides -join '、')"

# 工作区状态：只提示，不阻断；主体一律取 HEAD 内容，只有白名单交付文件按工作区原样追加
$statusLines = @(Get-GitText -Arguments @('status', '--porcelain', '--untracked-files=normal') | Where-Object { $_.Length -gt 0 })
$trackedDirty = @($statusLines | Where-Object { $_ -notmatch '^\?\?' })
$untracked = @($statusLines | Where-Object { $_ -match '^\?\?' })
if ($statusLines.Count -gt 0) {
    Write-Warn "工作区有未提交改动（已跟踪 $($trackedDirty.Count) 条 / 未跟踪 $($untracked.Count) 条）：主体取 HEAD 内容；仅白名单交付文件按工作区原样追加，其余未提交改动不进入交付包。"
    foreach ($line in $statusLines) { Write-Detail "  $line" }
}

Write-Ok '参数与环境检查通过'

# ==========================================================================================
# 生成 HEAD 文件清单并解出 staging
# ==========================================================================================

Write-Step "[2/6] 从 git HEAD 构建交付文件清单"

$headPaths = @(Get-HeadPaths)
if ($headPaths.Count -eq 0) { throw 'git HEAD 文件清单为空' }
Write-Detail "HEAD 已跟踪文件：$($headPaths.Count)"

$allowedHeadPaths = @($headPaths | Where-Object { Test-IncludedHeadPath -RelativePath $_ } | Sort-Object)
$excludedHeadPaths = @($headPaths | Where-Object { -not (Test-IncludedHeadPath -RelativePath $_) })
Write-Detail "按白名单收录：$($allowedHeadPaths.Count)；按排除规则剔除：$($excludedHeadPaths.Count)"
foreach ($excluded in $excludedHeadPaths) { Write-Detail "  剔除：$excluded" }
if ($allowedHeadPaths.Count -eq 0) { throw '白名单过滤后没有任何文件可打包' }

$staging = Join-Path $script:TempRoot ('campuslearn-delivery-' + [guid]::NewGuid().ToString('N'))
$headArchive = Join-Path $script:TempRoot ('campuslearn-head-' + [guid]::NewGuid().ToString('N') + '.zip')
$results = @()

try {
    New-Item -ItemType Directory -Path $staging -Force | Out-Null
    Write-Detail "staging：$staging"
    try {
        Get-GitText -Arguments @('archive', '--format=zip', "--output=$headArchive", 'HEAD') | Out-Null
        if (-not (Test-Path -LiteralPath $headArchive)) { throw "git archive 未产出归档：$headArchive" }
        Expand-Archive -LiteralPath $headArchive -DestinationPath $staging -Force
        Write-Ok "已解出 HEAD 快照（$(Format-Size -Bytes ([long](Get-ChildItem -LiteralPath $headArchive).Length))）"
    } finally {
        Remove-Item -LiteralPath $headArchive -Force -ErrorAction SilentlyContinue
    }

    # 按白名单裁剪 staging（git archive 已排除未跟踪文件，这里再剔除 HEAD 中不应交付的路径）
    $allowedSet = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::Ordinal)
    foreach ($p in $allowedHeadPaths) { [void]$allowedSet.Add($p) }

    $stagedFiles = @(Get-ChildItem -LiteralPath $staging -Recurse -File -Force)
    foreach ($file in $stagedFiles) {
        $rel = [System.IO.Path]::GetRelativePath($staging, $file.FullName).Replace('\', '/')
        if (-not $allowedSet.Contains($rel)) {
            Remove-Item -LiteralPath $file.FullName -Force
        }
    }
    # 清理空目录（自深向浅）
    foreach ($dir in @(Get-ChildItem -LiteralPath $staging -Recurse -Directory -Force | Sort-Object { $_.FullName.Length } -Descending)) {
        if (@(Get-ChildItem -LiteralPath $dir.FullName -Force).Count -eq 0) {
            Remove-Item -LiteralPath $dir.FullName -Force
        }
    }

    # 追加白名单工作区文件（交付物本身；required 清单中的文件必须存在）
    $addedOverrides = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::Ordinal)
    foreach ($rel in $script:ActiveWorkingTreeOverrides) {
        $sourcePath = Join-Path $script:RepoRoot ($rel.Replace('/', [System.IO.Path]::DirectorySeparatorChar))
        if (-not (Test-Path -LiteralPath $sourcePath -PathType Leaf)) {
            if ($script:RequiredWorkingTreeOverrides -contains $rel) {
                throw "缺少必需的工作区交付文件：$rel（交付包规范要求包含该文件，请先更新后重跑）。"
            }
            Write-Warn "白名单工作区文件不存在，跳过：$rel"
            continue
        }
        $destPath = Join-Path $staging ($rel.Replace('/', [System.IO.Path]::DirectorySeparatorChar))
        $destParent = Split-Path -Parent $destPath
        if (-not (Test-Path -LiteralPath $destParent)) {
            New-Item -ItemType Directory -Path $destParent -Force | Out-Null
        }
        Copy-Item -LiteralPath $sourcePath -Destination $destPath -Force
        [void]$addedOverrides.Add($rel)
        Write-Detail "追加工作区文件：$rel（$(Format-Size -Bytes ([long](Get-Item -LiteralPath $sourcePath).Length))）"
    }
    if (-not $addedOverrides.Contains('delivery/README.md')) {
        throw '交付包必须包含 delivery/README.md'
    }

    # staging 文件集合断言：期望 = 白名单 HEAD 文件 + 已追加的工作区文件
    $expectedSet = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::Ordinal)
    foreach ($p in $allowedHeadPaths) { [void]$expectedSet.Add($p) }
    foreach ($p in $addedOverrides) { [void]$expectedSet.Add($p) }

    $baseFiles = @(
        Get-ChildItem -LiteralPath $staging -Recurse -File -Force |
            ForEach-Object { [System.IO.Path]::GetRelativePath($staging, $_.FullName).Replace('\', '/') } |
            Sort-Object
    )
    $actualSet = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::Ordinal)
    foreach ($p in $baseFiles) { [void]$actualSet.Add($p) }

    $missingFiles = @($expectedSet | Where-Object { -not $actualSet.Contains($_) })
    $unexpectedFiles = @($actualSet | Where-Object { -not $expectedSet.Contains($_) })
    if ($missingFiles.Count -gt 0) { throw "staging 缺少文件 $($missingFiles.Count) 个：$($missingFiles -join '; ')" }
    if ($unexpectedFiles.Count -gt 0) { throw "staging 多出未列入清单的文件 $($unexpectedFiles.Count) 个：$($unexpectedFiles -join '; ')" }

    $baseTotalBytes = [long](($baseFiles | ForEach-Object { (Get-Item -LiteralPath (Join-Path $staging ($_.Replace('/', [System.IO.Path]::DirectorySeparatorChar)))).Length }) | Measure-Object -Sum).Sum
    Write-Ok "交付文件清单就绪：$($baseFiles.Count) 个文件 / $(Format-Size -Bytes $baseTotalBytes)"

    # ======================================================================================
    # 读取动态元数据（契约 / Flyway）
    # ======================================================================================

    Write-Step "[3/6] 读取契约与 Flyway 元数据"

    $openapiVersion = '未找到'
    $openapiPath = Join-Path $staging 'docs/openapi/v1.yaml'
    if (Test-Path -LiteralPath $openapiPath) {
        $match = Select-String -LiteralPath $openapiPath -Pattern '^\s*version:\s*([0-9]+\.[0-9]+\.[0-9]+)\s*$' | Select-Object -First 1
        if ($match) { $openapiVersion = $match.Matches[0].Groups[1].Value }
    }
    $implementVersion = '未找到'
    $implementsPath = Join-Path $staging 'Implements.md'
    if (Test-Path -LiteralPath $implementsPath) {
        $match = Select-String -LiteralPath $implementsPath -Pattern '\|\s*文档版本\s*\|\s*v([0-9]+\.[0-9]+\.[0-9]+)' | Select-Object -First 1
        if ($match) { $implementVersion = 'v' + $match.Matches[0].Groups[1].Value }
    }
    $contractVersion = "Implements.md $implementVersion / docs/openapi/v1.yaml v$openapiVersion"

    function Get-MigrationRange {
        param([Parameter(Mandatory)][string]$MigrationDirectory)
        if (-not (Test-Path -LiteralPath $MigrationDirectory)) { return '无（目录不存在）' }
        $versions = @(
            Get-ChildItem -LiteralPath $MigrationDirectory -File -Force |
                ForEach-Object { if ($_.Name -match '^V(\d+)__.+\.sql$') { [int]$Matches[1] } } |
                Sort-Object -Unique
        )
        if ($versions.Count -eq 0) { return '无迁移文件' }
        return "V$($versions[0])–V$($versions[-1])（$($versions.Count) 个迁移）"
    }

    $flywayBusiness = Get-MigrationRange -MigrationDirectory (Join-Path $staging 'campuslearn-core/src/main/resources/db/migration')
    $flywayAi = Get-MigrationRange -MigrationDirectory (Join-Path $staging 'ai-service/src/main/resources/db/migration')
    Write-Detail "契约：$contractVersion"
    Write-Detail "Flyway（业务）：$flywayBusiness"
    Write-Detail "Flyway（ai-service）：$flywayAi"
    Write-Ok '元数据读取完成'

    # ======================================================================================
    # 逐里程碑生成 zip
    # ======================================================================================

    Write-Step "[4/6] 生成交付 zip"
    $expectedFileCount = $baseFiles.Count + 2          # + BUILD-INFO.md + MANIFEST.sha256
    $expectedManifestLines = $baseFiles.Count + 1      # + BUILD-INFO.md（MANIFEST 不登记自身）

    foreach ($milestone in $Milestones) {
        $profile = $script:MilestoneProfiles[$milestone.ToUpperInvariant()]
        if ($profile.Frozen) {
            throw "[$milestone] 已冻结发布（HEAD ebbafa8，2026-12-05 G7）：禁止重打包；请使用 -VerifyOnly 校验。"
        }
        Write-Detail "里程碑 $milestone ……"

        $buildInfoPath = Join-Path $staging 'BUILD-INFO.md'
        $buildInfoContent = New-BuildInfoContent -Milestone $milestone -Profile $profile -AddedOverrides @($addedOverrides | Sort-Object)
        [System.IO.File]::WriteAllText($buildInfoPath, $buildInfoContent, [System.Text.UTF8Encoding]::new($false))

        $contentFiles = @($baseFiles + 'BUILD-INFO.md' | Sort-Object)
        [void](Write-ManifestFile -StagingDirectory $staging -RelativeFiles $contentFiles)

        $zipFiles = @($contentFiles + 'MANIFEST.sha256' | Sort-Object)
        $zipName = "CampusLearn-AI-$milestone-$Date.zip"
        $zipPath = Join-Path $outputPath $zipName
        if (Test-Path -LiteralPath $zipPath) {
            if (-not $Force) {
                throw "[$milestone] 已存在同名交付包：$zipName。重跑/确定性验证请显式加 -Force（将覆盖），避免误覆盖已交付文件。"
            }
            Write-Warn "已存在同名交付包，-Force 覆盖：$zipName"
        }

        $uncompressedExpected = [long](
            ($zipFiles | ForEach-Object {
                (Get-Item -LiteralPath (Join-Path $staging ($_.Replace('/', [System.IO.Path]::DirectorySeparatorChar)))).Length
            }) | Measure-Object -Sum
        ).Sum

        New-DeliveryZip -StagingDirectory $staging -RelativeFiles $zipFiles -OutputPath $zipPath -EntryTimestamp $commitTimestamp

        $result = Test-DeliveryZip -ZipPath $zipPath -Milestone $milestone `
            -ExpectedFileCount $expectedFileCount `
            -ExpectedManifestLines $expectedManifestLines `
            -ExpectedUncompressedBytes $uncompressedExpected
        $results += $result

        Write-Ok ("{0}：{1} / {2} 个文件 / SHA256 {3}" -f $result.ZipFileName, $result.SizeText, $result.FileCount, $result.Sha256)

        Remove-Item -LiteralPath $buildInfoPath -Force
        Remove-Item -LiteralPath (Join-Path $staging 'MANIFEST.sha256') -Force
    }
}
finally {
    if ($KeepStaging) {
        Write-Warn "已保留 staging 目录（-KeepStaging）：$staging"
    } elseif (Test-Path -LiteralPath $staging) {
        Remove-Item -LiteralPath $staging -Recurse -Force -ErrorAction SilentlyContinue
    }
}

# ==========================================================================================
# 汇总
# ==========================================================================================

Write-Step "[5/6] 汇总"
$summary = @($results | Sort-Object Milestone)
$summary | Format-Table Milestone, ZipFileName, SizeText, FileCount, ManifestLines, ForbiddenViolations, SecretHits, ManifestMismatch -AutoSize | Out-String -Width 220 | Write-Host

Write-Host ''
Write-Host '交付包 SHA256：' -ForegroundColor Cyan
foreach ($item in $summary) {
    Write-Host ("  {0}`n    sha256={1}`n    size={2}（{3} bytes） / files={4} / manifest={5} / 压缩前={6}" -f
        $item.ZipFileName, $item.Sha256, $item.SizeText, $item.SizeBytes, $item.FileCount, $item.ManifestLines, (Format-Size -Bytes $item.UncompressedBytes))
}

Write-Step "[6/6] 自校验结论"
$allPassed = $true
foreach ($item in $summary) {
    $passed = ($item.ForbiddenViolations -eq 0) -and ($item.SecretHits -eq 0) -and
              ($item.ManifestMismatch -eq 0) -and ($item.ManifestMissing -eq 0) -and
              ($item.ManifestExtra -eq 0) -and ($item.ManifestBadFormat -eq 0)
    if (-not $passed) { $allPassed = $false }
    Write-Host ("  {0}：禁止项={1} / 密钥命中={2}（扫描文本 {3} 个）/ MANIFEST 不一致={4}（缺失={5}/多余={6}/格式错误={7}） => {8}" -f
        $item.Milestone, $item.ForbiddenViolations, $item.SecretHits, $item.SecretFilesScanned,
        $item.ManifestMismatch, $item.ManifestMissing, $item.ManifestExtra, $item.ManifestBadFormat,
        $(if ($passed) { 'PASS' } else { 'FAIL' }))
}
if (-not $allPassed) { throw '交付包自校验存在失败项' }
Write-Ok "全部校验通过：禁止项 = 0、密钥明文命中 = 0、MANIFEST 全量一致"
Write-Host ''

return $summary
