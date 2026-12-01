# 本地构建环境注入（Windows PowerShell）
# 用法：. .\scripts\mvn-env.ps1
#
# 职责只有两件：
# 1) 把 JDK 切到 21（AGENTS.md 版本锁定）。可用 CAMPUSLEARN_JAVA_HOME 覆盖，默认本机安装路径。
# 2) 从 .env.local 注入数据库/Redis/支付密钥（RED-06：密钥不入仓）。
# Maven 使用全局 ~/.m2/settings.xml 的本地仓库；wrapper 发行版缓存走默认 ~/.m2/wrapper。

$candidates = @(
    $env:CAMPUSLEARN_JAVA_HOME,
    'D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1'
)
$JdkHome = $candidates | Where-Object { $_ -and (Test-Path (Join-Path $_ 'bin\java.exe')) } | Select-Object -First 1
if (-not $JdkHome) {
    throw "[mvn-env] 未找到 JDK 21：请设置 CAMPUSLEARN_JAVA_HOME 指向 JDK 21 安装目录"
}

$env:JAVA_HOME = $JdkHome
$env:Path = "$JdkHome\bin;$env:Path"

# 把 .env.local 的键值注入当前进程（已存在的不覆盖）
$EnvFile = Join-Path (Split-Path $PSScriptRoot -Parent) '.env.local'
if (Test-Path $EnvFile) {
    $loaded = 0
    Get-Content $EnvFile | Where-Object { $_ -match '^\s*[A-Za-z_][A-Za-z0-9_]*=' } | ForEach-Object {
        $index = $_.IndexOf('=')
        $key = $_.Substring(0, $index).Trim()
        $value = $_.Substring($index + 1)
        if (-not [Environment]::GetEnvironmentVariable($key, 'Process')) {
            [Environment]::SetEnvironmentVariable($key, $value, 'Process')
            $loaded++
        }
    }
    Write-Host "[mvn-env] loaded .env.local keys: $loaded"
}

Write-Host "[mvn-env] JAVA_HOME=$env:JAVA_HOME"
