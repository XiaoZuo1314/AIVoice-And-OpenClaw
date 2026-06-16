$ErrorActionPreference = "Stop"
$Dir = Split-Path -Parent $MyInvocation.MyCommand.Path
$Jar = Join-Path $Dir "aivoice-bridge.jar"

if (-not (Test-Path $Jar)) {
    Write-Error "找不到 $Jar，请先打包或从 target 复制"
}

if (-not $env:AIVOICE_BRIDGE_TOKEN) {
    Write-Error "请设置 AIVOICE_BRIDGE_TOKEN（与服务器相同）"
}
if (-not $env:OPENCLAW_GATEWAY_TOKEN) {
    Write-Error "请设置 OPENCLAW_GATEWAY_TOKEN（本机 OpenClaw Gateway token）"
}

Write-Host "启动 Bridge -> $($env:AIVOICE_RELAY_URL)"
java -jar $Jar
