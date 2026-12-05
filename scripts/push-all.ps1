#Requires -Version 7.0
<#
.SYNOPSIS
    双仓库同步：Gitee 保留完整开发历史，GitHub 维护按里程碑切分的干净历史（作品集视图）。

.DESCRIPTION
    1) 将 master 的完整历史推送到 Gitee（origin）。
    2) 取当前 HEAD 的代码树生成一条干净的 squash 提交，追加到 GitHub 的 master：
       - 剔除个人文档 docs/resume/（不进公开仓库）；
       - 提交信息缺省时自动汇总“上次同步点之后的提交标题”；
       - 同步点记录在 .git/portfolio-sync-head，重复运行不会产生空提交。

    首次运行前需要完成一次 GitHub 登录（Git Credential Manager 会弹窗），见 README「双仓库同步」。

.PARAMETER Message
    自定义同步提交信息（首行）。缺省时自动生成。

.PARAMETER SkipGitee
    跳过 Gitee 推送（只同步 GitHub）。

.PARAMETER SkipGitHub
    跳过 GitHub 同步（只推 Gitee）。

.PARAMETER DryRun
    只生成干净提交并打印摘要，不推送、不写同步点。

.EXAMPLE
    .\scripts\push-all.ps1

.EXAMPLE
    .\scripts\push-all.ps1 -Message "feat: sync M3 recommendation phase"

.EXAMPLE
    .\scripts\push-all.ps1 -DryRun
#>
[CmdletBinding()]
param(
    [string]$Message = '',
    [switch]$SkipGitee,
    [switch]$SkipGitHub,
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'

function Invoke-Git {
    param([Parameter(Mandatory)][string[]]$GitArgs)
    $out = & git @GitArgs 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw ("git {0} failed: {1}" -f ($GitArgs -join ' '), ($out -join [Environment]::NewLine))
    }
    return (($out | Out-String).Trim())
}

$repoRoot = Invoke-Git -GitArgs @('rev-parse', '--show-toplevel')
Set-Location -LiteralPath $repoRoot

# ---------- 1. Gitee：完整历史 ----------
if (-not $SkipGitee) {
    Write-Host '[1/2] Gitee: push full history to origin/master ...'
    if ($DryRun) {
        Write-Host '      (dry-run, skipped)'
    }
    else {
        $pushOut = & git push origin master 2>&1
        if ($LASTEXITCODE -ne 0) { throw ("git push origin master failed: {0}" -f ($pushOut -join [Environment]::NewLine)) }
        Write-Host (($pushOut | Out-String).Trim())
    }
}

if ($SkipGitHub) {
    Write-Host 'GitHub sync skipped.'
    return
}

# ---------- 2. GitHub：干净快照 ----------
Write-Host '[2/2] GitHub: build clean snapshot and sync github/master ...'

# 2.1 生成干净代码树（临时索引，不污染工作区与暂存区）
$tempIndex = Join-Path ([System.IO.Path]::GetTempPath()) ("cl-index-" + [guid]::NewGuid().ToString('N'))
$savedIndex = $env:GIT_INDEX_FILE
try {
    $env:GIT_INDEX_FILE = $tempIndex
    Invoke-Git -GitArgs @('read-tree', 'HEAD') | Out-Null
    $personalPaths = @(& git ls-tree -r --name-only HEAD | Where-Object { $_ -like 'docs/resume/*' })
    foreach ($path in $personalPaths) {
        Invoke-Git -GitArgs @('update-index', '--force-remove', '--', $path) | Out-Null
    }
    $tree = Invoke-Git -GitArgs @('write-tree')
    Write-Host ("      tree: " + $tree.Substring(0, 10) + " (excluded " + $personalPaths.Count + " personal file(s))")
}
finally {
    Remove-Item -LiteralPath $tempIndex -ErrorAction SilentlyContinue
    if ($null -eq $savedIndex) { Remove-Item Env:GIT_INDEX_FILE -ErrorAction SilentlyContinue }
    else { $env:GIT_INDEX_FILE = $savedIndex }
}

$head = Invoke-Git -GitArgs @('rev-parse', 'HEAD')
$gitDir = Invoke-Git -GitArgs @('rev-parse', '--absolute-git-dir')
$markerPath = Join-Path $gitDir 'portfolio-sync-head'
$lastSync = if (Test-Path -LiteralPath $markerPath) { (Get-Content -LiteralPath $markerPath -Raw).Trim() } else { $null }

if ($lastSync -eq $head) {
    Write-Host 'GitHub: no new commits since last sync, skipped.'
    return
}

# 2.2 取 GitHub master 当前指向作为父提交（首次推送时为空）
$parent = $null
if (-not $DryRun) {
    & git fetch --quiet github master 2>$null | Out-Null
    $probe = & git rev-parse --verify --quiet 'refs/remotes/github/master' 2>$null
    if ($LASTEXITCODE -eq 0 -and $probe) {
        $parent = ($probe | Select-Object -First 1).Trim()
    }
}

# 2.2.1 内容与 GitHub 现有快照一致时跳过，避免产生空提交
if ($parent) {
    $parentTree = Invoke-Git -GitArgs @('rev-parse', "$parent^{tree}")
    if ($parentTree -eq $tree) {
        Write-Host 'GitHub: snapshot already up to date (no code changes), skipped.'
        Set-Content -LiteralPath $markerPath -Value $head -Encoding ascii
        return
    }
}

# 2.3 生成提交信息
if (-not $Message) {
    if ($lastSync) {
        $range = "$lastSync..$head"
        $count = (Invoke-Git -GitArgs @('rev-list', '--count', $range))
        $Message = "sync: update portfolio snapshot ($count commits, $(Get-Date -Format 'yyyy-MM-dd'))"
    }
    else {
        $Message = "sync: update portfolio snapshot ($(Get-Date -Format 'yyyy-MM-dd'))"
    }
}
$bodyLines = @()
if ($lastSync) {
    try {
        $bodyLines = @(& git log --format='- %s' "$lastSync..$head" 2>$null)
    }
    catch {
        $bodyLines = @()
    }
}
$messageText = ($Message, '', ($bodyLines -join "`n")) -join "`n"
$messageText = $messageText.TrimEnd() + "`n"

$tempMessage = Join-Path ([System.IO.Path]::GetTempPath()) ("cl-msg-" + [guid]::NewGuid().ToString('N') + '.txt')
try {
    Set-Content -LiteralPath $tempMessage -Value $messageText -Encoding utf8NoBOM -NoNewline
    $commitArgs = @('commit-tree', $tree, '-F', $tempMessage)
    if ($parent) { $commitArgs += @('-p', $parent) }
    $newCommit = Invoke-Git -GitArgs $commitArgs
}
finally {
    Remove-Item -LiteralPath $tempMessage -ErrorAction SilentlyContinue
}

$parentLabel = if ($parent) { $parent.Substring(0, 8) } else { '<initial>' }
Write-Host ("      commit: " + $newCommit.Substring(0, 8) + " parent: " + $parentLabel)
Write-Host ("      message: " + $Message)

if ($DryRun) {
    Write-Host '      (dry-run, nothing pushed)'
    return
}

# 2.4 推送并记录同步点
$pushOut = & git push github ("{0}:refs/heads/master" -f $newCommit) 2>&1
if ($LASTEXITCODE -ne 0) { throw ("git push github master failed: {0}" -f ($pushOut -join [Environment]::NewLine)) }
Write-Host (($pushOut | Out-String).Trim())
Set-Content -LiteralPath $markerPath -Value $head -Encoding ascii
Write-Host 'GitHub sync done.'
