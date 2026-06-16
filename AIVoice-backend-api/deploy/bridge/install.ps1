# AIVoice Bridge 一键安装 (Windows PowerShell)
# 用法: & ([scriptblock]::Create((irm http://HOST:PORT/static/bridge/install.ps1)))
# 说明: 不修改 openclaw.json、不安装 OpenClaw 插件；仅读取 ~/.openclaw 中的 Gateway Token
param(
    [string] $ApiKey = "",
    [string] $DeviceId = "",
    [switch] $Force,
    [string] $JarUrl = "",
    [switch] $NoStart,
    [switch] $Foreground
)

$ErrorActionPreference = "Stop"

$RelayUrl = "ws://47.83.8.169:18080/api/v1/relay/bridge"
$ArtifactBaseUrl = "http://47.83.8.169:18080/static/bridge"
$DefaultJarUrl = "https://cloudzaoai.oss-rg-china-mainland.aliyuncs.com/longxia/aivoice-bridge.jar"
$InstallDir = Join-Path $env:LOCALAPPDATA "AIVoice\bridge"
$JdkDir = Join-Path $env:LOCALAPPDATA "AIVoice\jdk21"
$JdkMirrorBase = "https://mirrors.tuna.tsinghua.edu.cn/Adoptium"
$LocalGatewayUrl = "http://127.0.0.1:18789"
$LogFile = Join-Path $InstallDir "bridge.log"
$TaskName = "AIVoiceBridge"

function Download-JdkFromTuna {
    param([string] $Arch)
    $mirrorDir = "$JdkMirrorBase/21/jre/$Arch/windows/"
    Write-Host "正在从清华镜像站下载 JDK 21（Eclipse Temurin JRE，约 50MB）..."
    $html = (Invoke-WebRequest -Uri $mirrorDir -UseBasicParsing).Content
    $file = [regex]::Match($html, 'OpenJDK21U-jre_[^"]+\.zip').Value
    if (-not $file) { return $false }
    $url = "$mirrorDir$file"
    $tmpZip = Join-Path $env:TEMP "aivoice-jdk21.zip"
    $tmpDir = Join-Path $env:TEMP "aivoice-jdk21-extract"
    try {
        Invoke-WebRequest -Uri $url -OutFile $tmpZip
        if (Test-Path $tmpDir) { Remove-Item $tmpDir -Recurse -Force }
        Expand-Archive -Path $tmpZip -DestinationPath $tmpDir -Force
        $top = Get-ChildItem -Path $tmpDir -Directory | Select-Object -First 1
        if (-not $top -or -not (Test-Path (Join-Path $top.FullName "bin\java.exe"))) { return $false }
        if (Test-Path $JdkDir) { Remove-Item $JdkDir -Recurse -Force }
        New-Item -ItemType Directory -Force -Path (Split-Path $JdkDir -Parent) | Out-Null
        Move-Item $top.FullName $JdkDir
        Write-Host "JDK 21 已安装到: $JdkDir"
        return $true
    } finally {
        if (Test-Path $tmpZip) { Remove-Item $tmpZip -Force -ErrorAction SilentlyContinue }
        if (Test-Path $tmpDir) { Remove-Item $tmpDir -Recurse -Force -ErrorAction SilentlyContinue }
    }
}

function Download-JdkFromAdoptium {
    param([string] $Arch)
    Write-Warning "清华镜像下载失败，尝试备用源（api.adoptium.net）..."
    $url = "https://api.adoptium.net/v3/binary/latest/21/ga/windows/$Arch/jre/hotspot/normal/eclipse?project=jdk"
    $tmpZip = Join-Path $env:TEMP "aivoice-jdk21.zip"
    $tmpDir = Join-Path $env:TEMP "aivoice-jdk21-extract"
    try {
        Invoke-WebRequest -Uri $url -OutFile $tmpZip
        if (Test-Path $tmpDir) { Remove-Item $tmpDir -Recurse -Force }
        Expand-Archive -Path $tmpZip -DestinationPath $tmpDir -Force
        $top = Get-ChildItem -Path $tmpDir -Directory | Select-Object -First 1
        if (-not $top -or -not (Test-Path (Join-Path $top.FullName "bin\java.exe"))) { return $false }
        if (Test-Path $JdkDir) { Remove-Item $JdkDir -Recurse -Force }
        New-Item -ItemType Directory -Force -Path (Split-Path $JdkDir -Parent) | Out-Null
        Move-Item $top.FullName $JdkDir
        Write-Host "JDK 21 已安装到: $JdkDir"
        return $true
    } finally {
        if (Test-Path $tmpZip) { Remove-Item $tmpZip -Force -ErrorAction SilentlyContinue }
        if (Test-Path $tmpDir) { Remove-Item $tmpDir -Recurse -Force -ErrorAction SilentlyContinue }
    }
}

function Ensure-Java {
    if (Get-Command java -ErrorAction SilentlyContinue) {
        $verLine = (java -version 2>&1 | Select-Object -First 1) -as [string]
        if ($verLine -match 'version "([^"]+)"') {
            $major = ($Matches[1] -split '\.')[0]
            if ($major -eq '1') { $major = ($Matches[1] -split '\.')[1] }
            if ([int]$major -ge 21) { return "java" }
            Write-Warning "系统 Java 版本过低 ($($Matches[1]))，将使用 JDK 21"
        }
    }
    $javaExe = Join-Path $JdkDir "bin\java.exe"
    if (Test-Path $javaExe) { return $javaExe }
    $arch = if ([Environment]::Is64BitOperatingSystem) { "x64" } else { "x86" }
    if (Download-JdkFromTuna -Arch $arch) { return (Join-Path $JdkDir "bin\java.exe") }
    if (Download-JdkFromAdoptium -Arch $arch) { return (Join-Path $JdkDir "bin\java.exe") }
    throw "无法下载 JDK 21，请检查网络或手动安装并加入 PATH"
}

function Get-OpenClawGatewayToken {
    if ($env:OPENCLAW_GATEWAY_TOKEN) { return $env:OPENCLAW_GATEWAY_TOKEN }
    $paths = @()
    if ($env:OPENCLAW_CONFIG_PATH) { $paths += $env:OPENCLAW_CONFIG_PATH }
    $paths += (Join-Path $env:USERPROFILE ".openclaw\openclaw.json")
    $paths += (Join-Path $env:LOCALAPPDATA "openclaw\openclaw.json")
    foreach ($p in $paths) {
        if (-not (Test-Path $p)) { continue }
        try {
            $cfg = Get-Content $p -Raw -Encoding UTF8 | ConvertFrom-Json
            if ($cfg.gateway.auth.token) { return $cfg.gateway.auth.token }
        } catch { }
    }
    return ""
}

function Test-GatewayReady {
    param([string] $Token)
    if (-not $Token) { return $false }
    try {
        $headers = @{ Authorization = "Bearer $Token" }
        Invoke-WebRequest -Uri "$LocalGatewayUrl/v1/models" -Headers $headers -UseBasicParsing -TimeoutSec 5 | Out-Null
        return $true
    } catch { }
    return $false
}

function Write-StatusScript {
    $statusPath = Join-Path $InstallDir "status.ps1"
    @'
$InstallDir = Join-Path $env:LOCALAPPDATA "AIVoice\bridge"
$Log = Join-Path $InstallDir "bridge.log"
Write-Host "配置目录: $InstallDir"
$configPath = Join-Path $InstallDir "config.json"
    if (Test-Path $configPath) {
    $c = Get-Content $configPath -Raw | ConvertFrom-Json
    $id = if ($c.deviceId) { $c.deviceId } else { $c.bridgeId }
    Write-Host "设备 ID (deviceId): $id"
    if ($c.apiKey) { Write-Host "API Key 前缀: $($c.apiKey.Substring(0, [Math]::Min(12, $c.apiKey.Length)))..." }
}
$task = Get-ScheduledTask -TaskName "AIVoiceBridge" -ErrorAction SilentlyContinue
if ($task) {
    $info = Get-ScheduledTaskInfo -TaskName "AIVoiceBridge"
    Write-Host "计划任务: $($info.LastTaskResult) (状态 $($task.State))"
}
if (Test-Path $Log) {
    $tail = Get-Content $Log -Tail 50 -ErrorAction SilentlyContinue
    if ($tail -match "Bridge hello ok") { Write-Host "云端连接: 已连接 (Bridge hello ok)" }
    elseif ($tail -match "Bridge hello rejected") { Write-Host "云端连接: 被拒绝，请检查 API Key" }
    else { Write-Host "云端连接: 未知，查看日志 $Log" }
}
try {
    Invoke-WebRequest -Uri "http://127.0.0.1:18789/" -UseBasicParsing -TimeoutSec 3 | Out-Null
    Write-Host "OpenClaw Gateway: 127.0.0.1:18789 可达"
} catch {
    Write-Host "OpenClaw Gateway: 未检测到，请先运行: openclaw gateway"
}
'@ | Set-Content -Path $statusPath -Encoding UTF8
}

function Register-BridgeScheduledTask {
    param([string] $JavaCmd, [string] $JarTarget)
    $existing = Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
    if ($existing) {
        Unregister-ScheduledTask -TaskName $TaskName -Confirm:$false
    }
    $action = New-ScheduledTaskAction -Execute $JavaCmd -Argument "-jar `"$JarTarget`"" -WorkingDirectory $InstallDir
    $trigger = New-ScheduledTaskTrigger -AtLogOn
    $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1)
    Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger -Settings $settings -RunLevel Limited | Out-Null
}

function Start-BridgeBackground {
    param([string] $JavaCmd, [string] $JarTarget)
    if (Test-Path $LogFile) { Remove-Item $LogFile -Force }
    $arg = "/c `"$JavaCmd`" -jar `"$JarTarget`" >> `"$LogFile`" 2>&1"
    Start-Process -FilePath "cmd.exe" -ArgumentList $arg -WorkingDirectory $InstallDir -WindowStyle Hidden
    Register-BridgeScheduledTask -JavaCmd $JavaCmd -JarTarget $JarTarget
}

function Wait-ForHello {
    param([int] $TimeoutSec = 90)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        if (Test-Path $LogFile) {
            $content = Get-Content $LogFile -Raw -ErrorAction SilentlyContinue
            if ($content -match "Bridge hello ok") {
                Write-Host "Bridge 已成功连接云端（Bridge hello ok）"
                return $true
            }
            if ($content -match "Bridge hello rejected") {
                Write-Error "Bridge hello 被拒绝，请检查 API Key 是否有效或已在控制台解绑"
            }
        }
        Start-Sleep -Seconds 1
    }
    Write-Error "等待 Bridge hello 超时（${TimeoutSec}s），请执行: $(Join-Path $InstallDir 'status.ps1')"
}

function Rollback-Install {
    param([string] $ConfigPath, [string] $JarTarget)
    Write-Host "正在回滚安装..."
    $task = Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
    if ($task) { Unregister-ScheduledTask -TaskName $TaskName -Confirm:$false }
    if (Test-Path "$ConfigPath.bak") { Move-Item "$ConfigPath.bak" $ConfigPath -Force }
    if (Test-Path "$JarTarget.bak") { Move-Item "$JarTarget.bak" $JarTarget -Force }
}

if (-not $ApiKey) { throw "缺少 -ApiKey 参数（ock_ 开头）" }
if (-not $DeviceId) { throw "缺少 -DeviceId 参数（provision 时的外部设备 ID）" }

New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null

$JarTarget = Join-Path $InstallDir "aivoice-bridge.jar"
$ConfigPath = Join-Path $InstallDir "config.json"
$DownloadUrl = if ($JarUrl) { $JarUrl } else { $DefaultJarUrl }

if (Test-Path $ConfigPath) { Copy-Item $ConfigPath "$ConfigPath.bak" -Force }
if (Test-Path $JarTarget) { Copy-Item $JarTarget "$JarTarget.bak" -Force }

if ($Force -or -not (Test-Path $JarTarget)) {
    Write-Host "正在下载 Bridge 程序包..."
    if ($DownloadUrl.StartsWith("file://")) {
        Copy-Item ($DownloadUrl.Substring(7)) $JarTarget -Force
    } else {
        Invoke-WebRequest -Uri $DownloadUrl -OutFile $JarTarget
    }
}

$GatewayToken = Get-OpenClawGatewayToken
if ($GatewayToken) {
    Write-Host "已从 OpenClaw 配置读取 Gateway Token"
} else {
    Write-Warning "未找到 OpenClaw Gateway Token。请先: openclaw doctor --generate-gateway-token"
}

if (-not $GatewayToken) {
    throw "OpenClaw Gateway Token 为空，请先: openclaw doctor --generate-gateway-token"
}

if (-not (Test-GatewayReady -Token $GatewayToken)) {
    Write-Warning "本机 OpenClaw Gateway (127.0.0.1:18789) 未就绪，请先运行: openclaw gateway"
    if (-not $NoStart) {
        throw "Gateway 未运行，无法启动 Bridge"
    }
}

$config = @{
    apiKey = $ApiKey
    relayUrl = $RelayUrl
    deviceId = $DeviceId
    localGatewayUrl = $LocalGatewayUrl
    localGatewayToken = $GatewayToken
}
$config | ConvertTo-Json | Set-Content -Path $ConfigPath -Encoding UTF8
# 尽力限制配置文件权限（Windows ACL 简化处理）
try { icacls $ConfigPath /inheritance:r /grant:r "$env:USERNAME:(R,W)" | Out-Null } catch { }

Write-StatusScript

Write-Host "已安装到: $InstallDir"
Write-Host "设备 ID (deviceId): $DeviceId"
Write-Host "配置文件: $ConfigPath"

if ($NoStart) {
    Write-Host "已完成配置，未启动进程（-NoStart）"
    exit 0
}

$JavaCmd = Ensure-Java

if ($Foreground) {
    Write-Host "正在前台启动 AIVoice Bridge..."
    & $JavaCmd -jar $JarTarget
    exit 0
}

Write-Host "正在启动 AIVoice Bridge（计划任务 + 后台进程）..."
try {
    Start-BridgeBackground -JavaCmd $JavaCmd -JarTarget $JarTarget
    Wait-ForHello | Out-Null
} catch {
    Rollback-Install -ConfigPath $ConfigPath -JarTarget $JarTarget
    throw
}

Write-Host ""
Write-Host "安装完成。查看状态: $(Join-Path $InstallDir 'status.ps1')"
Write-Host "查看日志: $LogFile"
