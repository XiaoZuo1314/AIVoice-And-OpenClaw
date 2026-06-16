# 打包 AIVoice 服务端 + Bridge 发布资源
# 用法: .\deploy\package.ps1
$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root

$EnvFile = Join-Path $PSScriptRoot "release.env"
if (-not (Test-Path $EnvFile)) {
    $EnvFile = Join-Path $PSScriptRoot "release.env.example"
    Write-Host "提示: 使用 $EnvFile ，可复制为 release.env 自定义公网地址"
}

$vars = @{}
Get-Content $EnvFile | ForEach-Object {
    if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)\s*$' -and $_ -notmatch '^\s*#') {
        $vars[$Matches[1]] = $Matches[2]
    }
}

$PublicHost = $vars['AIVOICE_PUBLIC_HOST']
if (-not $PublicHost) { $PublicHost = '47.83.8.169' }
$Port = $vars['AIVOICE_PUBLIC_PORT']
if (-not $Port) { $Port = '18080' }
$StaticPath = $vars['AIVOICE_STATIC_BRIDGE_PATH']
if (-not $StaticPath) { $StaticPath = '/static/bridge' }
$BridgeJarUrl = $vars['AIVOICE_BRIDGE_JAR_URL']
if (-not $BridgeJarUrl) { $BridgeJarUrl = 'https://cloudzaoai.oss-rg-china-mainland.aliyuncs.com/longxia/aivoice-bridge.jar' }

$RelayUrl = "ws://${PublicHost}:${Port}/api/v1/relay/bridge"
$ArtifactBase = "http://${PublicHost}:${Port}${StaticPath}"

Write-Host "正在执行 Maven 打包..."
& .\mvnw.cmd -DskipTests package
if ($LASTEXITCODE -ne 0) { throw "Maven 打包失败" }

$AppJar = Get-ChildItem "aivoice-app\target\aivoice-app-*.jar" | Where-Object { $_.Name -notmatch 'original' } | Select-Object -First 1
$BridgeJar = Get-ChildItem "aivoice-bridge\target\aivoice-bridge-*.jar" | Where-Object { $_.Name -notmatch 'original' } | Select-Object -First 1
if (-not $AppJar -or -not $BridgeJar) { throw "找不到打包产物 jar" }

$ServerDir = Join-Path $PSScriptRoot "server"
$ArtifactsDir = Join-Path $PSScriptRoot "artifacts\bridge"
New-Item -ItemType Directory -Force -Path $ServerDir, $ArtifactsDir | Out-Null

Copy-Item $AppJar.FullName (Join-Path $ServerDir "aivoice-app.jar") -Force
Copy-Item $BridgeJar.FullName (Join-Path $ArtifactsDir "aivoice-bridge.jar") -Force

function Publish-InstallScript {
    param([string]$SourcePath, [string]$DestPath)
    $content = Get-Content $SourcePath -Raw -Encoding UTF8
    $content = $content -replace 'ws://47\.83\.8\.169:\d+/api/v1/relay/bridge', $RelayUrl
    $content = $content -replace 'http://47\.83\.8\.169:\d+/static/bridge', $ArtifactBase
    $content = $content -replace 'https://cloudzaoai\.oss-rg-china-mainland\.aliyuncs\.com/longxia/aivoice-bridge\.jar', $BridgeJarUrl
    [System.IO.File]::WriteAllText($DestPath, $content, [System.Text.UTF8Encoding]::new($false))
}

Publish-InstallScript (Join-Path $PSScriptRoot "bridge\install.sh") (Join-Path $ArtifactsDir "install.sh")
Publish-InstallScript (Join-Path $PSScriptRoot "bridge\install.ps1") (Join-Path $ArtifactsDir "install.ps1")

$versionLine = Select-String -Path "pom.xml" -Pattern '<artifactId>aivoice-parent</artifactId>' -Context 0,3 |
    ForEach-Object { $_.Context.PostContext } |
    Where-Object { $_ -match '<version>' } |
    Select-Object -First 1
$ver = if ($versionLine -match '<version>([^<]+)</version>') { $Matches[1] } else { 'unknown' }
$versionText = @"
version=$ver
built_at=$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')
relay_url=$RelayUrl
artifact_base=$ArtifactBase
app_jar=deploy/server/aivoice-app.jar
bridge_jar=deploy/artifacts/bridge/aivoice-bridge.jar
server_static_dir=/opt/aivoice/static/bridge
"@
Set-Content -Path (Join-Path $ArtifactsDir "VERSION.txt") -Value $versionText -Encoding UTF8

Write-Host ""
Write-Host "打包完成:"
Write-Host "  服务端: deploy/server/aivoice-app.jar"
Write-Host "  Bridge 发布目录: deploy/artifacts/bridge/"
Write-Host "    - aivoice-bridge.jar"
Write-Host "    - install.sh / install.ps1"
Write-Host "    - VERSION.txt"
Write-Host ""
Write-Host "上传到服务器:"
Write-Host "  jar -> /www/wwwroot/aivoice/aivoice-app.jar"
Write-Host "  static -> /www/wwwroot/aivoice/static/bridge/"
Write-Host "Relay URL: $RelayUrl"
Write-Host ('安装脚本: curl -fsSL ' + $ArtifactBase + '/install.sh | bash')
