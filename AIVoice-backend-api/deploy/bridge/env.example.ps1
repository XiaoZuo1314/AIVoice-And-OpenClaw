# 复制为 env.ps1 后修改，再执行: . .\env.ps1; .\start.ps1
# 或使用一键安装: .\install.ps1 --ApiKey ock_xxx

# 管理接口下发的 API Key（与 Bridge hello token 相同）
$env:AIVOICE_BRIDGE_TOKEN = "请替换为 ock_ 开头的 API Key"

# 本机 OpenClaw Gateway token（openclaw doctor --generate-gateway-token）
$env:OPENCLAW_GATEWAY_TOKEN = "请替换为你的-gateway-token"

# Relay 地址（生产环境由 install.ps1 写死，手动调试时可改）
$env:AIVOICE_RELAY_URL = "ws://47.83.8.169:18080/api/v1/relay/bridge"

# bridgeId 默认由本机 MAC 自动探测；可手动覆盖
# $env:AIVOICE_DEVICE_MAC = "AA-BB-CC-DD-EE-FF"
$env:OPENCLAW_GATEWAY_URL = "http://127.0.0.1:18789"
