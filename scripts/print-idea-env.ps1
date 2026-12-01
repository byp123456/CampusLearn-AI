# 从 .env.local 生成 IDEA Run Configuration 可直接粘贴的环境变量串。
# 用法：. .\scripts\print-idea-env.ps1
# 说明：不复制、不落盘任何密钥；值只在当前终端输出，供你粘贴到 IDEA 的 Environment variables 输入框。

$EnvFile = Join-Path (Split-Path $PSScriptRoot -Parent) '.env.local'
if (-not (Test-Path $EnvFile)) {
    Write-Host "[idea-env] 未找到 .env.local（应由本机维护，禁止入库）" -ForegroundColor Red
    return
}

# IDEA 后端运行所需（DB_* 必需；REDIS_* 与支付密钥供 M1 功能使用）
$wanted = @('DB_URL', 'DB_USER', 'DB_PASSWORD', 'REDIS_HOST', 'REDIS_PORT', 'REDIS_PASSWORD', 'PAYMENT_CALLBACK_SECRET')
$map = @{}
Get-Content $EnvFile | Where-Object { $_ -match '^\s*[A-Za-z_][A-Za-z0-9_]*=' } | ForEach-Object {
    $i = $_.IndexOf('=')
    $map[$_.Substring(0, $i).Trim()] = $_.Substring($i + 1)
}

$pairs = foreach ($key in $wanted) {
    if ($map.ContainsKey($key) -and $map[$key] -ne '') { "$key=$($map[$key])" }
}
$singleLine = ($pairs -join ';')

Write-Host ''
Write-Host '=== 粘贴到 IDEA: Run Configuration → Environment variables（单行，分号分隔） ===' -ForegroundColor Cyan
Write-Host $singleLine
Write-Host ''
Write-Host '=== 或者逐行填写 ===' -ForegroundColor Cyan
$pairs | ForEach-Object { Write-Host $_ }
Write-Host ''
Write-Host '提示：Active profiles 填 local（只影响日志级别；数据源来自上面的环境变量）。' -ForegroundColor Yellow
