#!/usr/bin/env bash
# AIVoice Bridge 一键安装
# 用法: curl -fsSL http://HOST:PORT/static/bridge/install.sh | bash -s -- --api-key ock_xxx --device-id SN-001
# 说明: 不修改 openclaw.json、不安装 OpenClaw 插件；仅读取 ~/.openclaw 中的 Gateway Token
set -euo pipefail

RELAY_URL="ws://47.83.8.169:18080/api/v1/relay/bridge"
ARTIFACT_BASE_URL="http://47.83.8.169:18080/static/bridge"
JAR_URL="https://cloudzaoai.oss-rg-china-mainland.aliyuncs.com/longxia/aivoice-bridge.jar"
INSTALL_DIR="${HOME}/.aivoice/bridge"
JDK_DIR="${HOME}/.aivoice/jdk21"
JDK_MIRROR_BASE="https://mirrors.tuna.tsinghua.edu.cn/Adoptium"
LOCAL_GATEWAY_URL="http://127.0.0.1:18789"
LOG_FILE="${INSTALL_DIR}/bridge.log"
SERVICE_NAME="aivoice-bridge"

API_KEY=""
DEVICE_ID=""
FORCE=0
NO_START=0
FOREGROUND=0
CUSTOM_JAR_URL=""

usage() {
  cat <<EOF
用法: install.sh --api-key <ock_xxx> --device-id <SN> [其它选项]

选项:
  --api-key <key>     Bridge API Key（必填，由后端 provisioning 接口签发，形如 ock_xxx）
  --device-id <id>    外部设备 ID（必填，与 provision 时 deviceId 一致，如出厂 SN）
  --force           强制重新下载 jar
  --no-start        仅安装配置，不启动进程
  --foreground      前台启动 Bridge（不注册守护进程，调试用）
  -h, --help        显示本帮助

说明:
  Relay 地址已内置；API Key 必须通过 --api-key 显式传入。
  请先在本机安装并启动 OpenClaw Gateway（默认 127.0.0.1:18789）。
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --api-key)
      API_KEY="${2:-}"
      shift 2
      ;;
    --device-id)
      DEVICE_ID="${2:-}"
      shift 2
      ;;
    --force)
      FORCE=1
      shift
      ;;
    --jar-url)
      CUSTOM_JAR_URL="${2:-}"
      shift 2
      ;;
    --no-start)
      NO_START=1
      shift
      ;;
    --foreground)
      FOREGROUND=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "未知参数: $1" >&2
      usage
      exit 1
      ;;
  esac
done

if [[ -z "$API_KEY" ]]; then
  echo "错误: 缺少 --api-key 参数，请传入由后端签发的 API Key（ock_ 开头）" >&2
  usage >&2
  exit 1
fi

if [[ -z "$DEVICE_ID" ]]; then
  echo "错误: 缺少 --device-id 参数，请传入 provision 时的外部设备 ID（如 SN）" >&2
  usage >&2
  exit 1
fi

mkdir -p "$INSTALL_DIR"

read_gateway_token() {
  if [[ -n "${OPENCLAW_GATEWAY_TOKEN:-}" ]]; then
    GATEWAY_TOKEN="$OPENCLAW_GATEWAY_TOKEN"
    return 0
  fi
  local cfg="${OPENCLAW_CONFIG_PATH:-${HOME}/.openclaw/openclaw.json}"
  if [[ ! -f "$cfg" ]]; then
    return 1
  fi
  if command -v node >/dev/null 2>&1; then
    GATEWAY_TOKEN="$(node -e "try{const c=require(process.argv[1]);console.log(c.gateway?.auth?.token||'')}catch(e){}" "$cfg" 2>/dev/null || true)"
  fi
  if [[ -z "${GATEWAY_TOKEN:-}" ]]; then
    GATEWAY_TOKEN="$(grep -o '"token"[[:space:]]*:[[:space:]]*"[^"]*"' "$cfg" | head -1 | sed 's/.*"\([^"]*\)"$/\1/')"
  fi
  [[ -n "${GATEWAY_TOKEN:-}" ]]
}

check_gateway() {
  if [[ -z "${GATEWAY_TOKEN:-}" ]]; then
    return 1
  fi
  if curl -fsS --max-time 5 -o /dev/null \
    -H "Authorization: Bearer ${GATEWAY_TOKEN}" \
    "${LOCAL_GATEWAY_URL}/v1/models" 2>/dev/null; then
    return 0
  fi
  return 1
}

is_valid_jar() {
  [[ -s "$1" ]] || return 1
  local magic
  magic=$(LC_ALL=C head -c 2 "$1" 2>/dev/null) || return 1
  [[ "$magic" == "PK" ]]
}

ensure_java() {
  if command -v java >/dev/null 2>&1; then
    local ver
    ver="$(java -version 2>&1 | awk -F '"' '/version/ {print $2; exit}')"
    if [[ "$ver" =~ ^21\. ]] || [[ "$ver" =~ ^21\+ ]] || [[ "${ver%%.*}" -ge 21 ]]; then
      JAVA_CMD=java
      return 0
    fi
    echo "警告: 系统 Java 版本过低 (${ver})，将使用 JDK 21"
  fi

  if [[ -x "${JDK_DIR}/bin/java" ]]; then
    JAVA_CMD="${JDK_DIR}/bin/java"
    return 0
  fi

  local os arch adopt_os adopt_arch url tmp top mirror_dir archive_name
  os="$(uname -s)"
  arch="$(uname -m)"
  case "$os" in
    Linux) adopt_os=linux ;;
    Darwin) adopt_os=mac ;;
    *)
      echo "错误: 不支持的操作系统: $os，请手动安装 JDK 21" >&2
      exit 1
      ;;
  esac
  case "$arch" in
    x86_64|amd64) adopt_arch=x64 ;;
    aarch64|arm64) adopt_arch=aarch64 ;;
    *)
      echo "错误: 不支持的 CPU 架构: $arch，请手动安装 JDK 21" >&2
      exit 1
      ;;
  esac

  tmp="$(mktemp -d)"
  mirror_dir="${JDK_MIRROR_BASE}/21/jre/${adopt_arch}/${adopt_os}/"
  echo "正在从清华镜像站下载 JDK 21（Eclipse Temurin JRE，约 50MB）..."
  archive_name="$(curl -fsSL "$mirror_dir" | grep -oE 'OpenJDK21U-jre_[^"]+\.tar\.gz' | head -1)"
  if [[ -n "$archive_name" ]]; then
    url="${mirror_dir}${archive_name}"
    if curl -fsSL "$url" -o "${tmp}/jdk.tar.gz"; then
      tar -xzf "${tmp}/jdk.tar.gz" -C "$tmp"
      top="$(find "$tmp" -mindepth 1 -maxdepth 1 -type d | head -1)"
      if [[ -n "$top" ]] && [[ -x "${top}/bin/java" ]]; then
        rm -rf "$JDK_DIR"
        mkdir -p "$(dirname "$JDK_DIR")"
        mv "$top" "$JDK_DIR"
        rm -rf "$tmp"
        JAVA_CMD="${JDK_DIR}/bin/java"
        echo "JDK 21 已安装到: ${JDK_DIR}"
        return 0
      fi
    fi
  fi

  echo "警告: 清华镜像下载失败，尝试备用源（api.adoptium.net）..."
  url="https://api.adoptium.net/v3/binary/latest/21/ga/${adopt_os}/${adopt_arch}/jre/hotspot/normal/eclipse?project=jdk"
  if curl -fsSL "$url" -o "${tmp}/jdk.tar.gz"; then
    tar -xzf "${tmp}/jdk.tar.gz" -C "$tmp"
    top="$(find "$tmp" -mindepth 1 -maxdepth 1 -type d | head -1)"
    if [[ -n "$top" ]] && [[ -x "${top}/bin/java" ]]; then
      rm -rf "$JDK_DIR"
      mkdir -p "$(dirname "$JDK_DIR")"
      mv "$top" "$JDK_DIR"
      rm -rf "$tmp"
      JAVA_CMD="${JDK_DIR}/bin/java"
      echo "JDK 21 已安装到: ${JDK_DIR}"
      return 0
    fi
  fi
  rm -rf "$tmp"
  echo "错误: 无法下载 JDK 21，请检查网络或手动安装并加入 PATH" >&2
  exit 1
}

write_run_script() {
  cat > "${INSTALL_DIR}/run-bridge.sh" <<'RUN'
#!/usr/bin/env bash
set -euo pipefail
INSTALL_DIR="${HOME}/.aivoice/bridge"
JDK_DIR="${HOME}/.aivoice/jdk21"
JAVA=java
if [[ -x "${JDK_DIR}/bin/java" ]]; then
  JAVA="${JDK_DIR}/bin/java"
fi
exec "$JAVA" -jar "${INSTALL_DIR}/aivoice-bridge.jar"
RUN
  chmod 700 "${INSTALL_DIR}/run-bridge.sh"
}

write_status_script() {
  cat > "${INSTALL_DIR}/status.sh" <<'STATUS'
#!/usr/bin/env bash
INSTALL_DIR="${HOME}/.aivoice/bridge"
LOG="${INSTALL_DIR}/bridge.log"
echo "配置目录: ${INSTALL_DIR}"
if [[ -f "${INSTALL_DIR}/config.json" ]]; then
  cfg="${INSTALL_DIR}/config.json"
  device_id="$(grep -o '"deviceId"[[:space:]]*:[[:space:]]*"[^"]*"' "$cfg" | head -1 | sed 's/.*"\([^"]*\)"$/\1/')"
  if [[ -z "${device_id}" ]]; then
    device_id="$(grep -o '"bridgeId"[[:space:]]*:[[:space:]]*"[^"]*"' "$cfg" | head -1 | sed 's/.*"\([^"]*\)"$/\1/')"
  fi
  api_key="$(grep -o '"apiKey"[[:space:]]*:[[:space:]]*"[^"]*"' "$cfg" | head -1 | sed 's/.*"\([^"]*\)"$/\1/')"
  relay_url="$(grep -o '"relayUrl"[[:space:]]*:[[:space:]]*"[^"]*"' "$cfg" | head -1 | sed 's/.*"\([^"]*\)"$/\1/')"
  echo "设备 ID (deviceId): ${device_id}"
  if [[ -n "${api_key}" ]]; then
    echo "API Key 前缀: ${api_key:0:12}..."
  else
    echo "API Key 前缀: (未设置)"
  fi
  echo "Relay 地址: ${relay_url}"
fi
if command -v systemctl >/dev/null 2>&1; then
  systemctl --user is-active aivoice-bridge 2>/dev/null && echo "守护进程: 运行中 (systemd user)" || echo "守护进程: 未运行"
fi
if [[ -f "$LOG" ]]; then
  if grep -q "Bridge hello ok" "$LOG"; then
    echo "云端连接: 已连接 (Bridge hello ok)"
  elif grep -q "Bridge hello rejected" "$LOG"; then
    echo "云端连接: 被拒绝，请检查 API Key"
    grep "Bridge hello rejected" "$LOG" | tail -1
  elif grep -q "Bridge connect failed" "$LOG"; then
    echo "云端连接: 连接失败（WebSocket 未建立）"
    grep "Bridge connect failed" "$LOG" | tail -1
    if grep -q "did not permit the HTTP upgrade to WebSocket" "$LOG"; then
      echo "  提示: relayUrl 可能指向了错误端口（8080 常为 phpMyAdmin，应使用 18080）"
    fi
  elif grep -q "Bridge websocket session established" "$LOG"; then
    echo "云端连接: WebSocket 已建立，等待 hello 响应..."
  else
    echo "云端连接: 未知，查看日志 ${LOG}"
  fi
fi
if curl -fsS --max-time 3 -o /dev/null "http://127.0.0.1:18789/" 2>/dev/null; then
  echo "OpenClaw Gateway: 127.0.0.1:18789 可达"
else
  echo "OpenClaw Gateway: 未检测到 127.0.0.1:18789，请先运行: openclaw gateway"
fi
STATUS
  chmod 700 "${INSTALL_DIR}/status.sh"
}

rollback_install() {
  echo "正在回滚安装..."
  if command -v systemctl >/dev/null 2>&1; then
    systemctl --user stop "${SERVICE_NAME}" 2>/dev/null || true
    systemctl --user disable "${SERVICE_NAME}" 2>/dev/null || true
  fi
  if [[ -f "${CONFIG_PATH}.bak" ]]; then
    mv -f "${CONFIG_PATH}.bak" "$CONFIG_PATH"
  fi
  if [[ -f "${JAR_TARGET}.bak" ]]; then
    mv -f "${JAR_TARGET}.bak" "$JAR_TARGET"
  fi
}

wait_for_hello() {
  local timeout=90 i=0
  : > "$LOG_FILE"
  while [[ $i -lt $timeout ]]; do
    if [[ -f "$LOG_FILE" ]] && grep -q "Bridge hello ok" "$LOG_FILE"; then
      echo "Bridge 已成功连接云端（Bridge hello ok）"
      return 0
    fi
    if [[ -f "$LOG_FILE" ]] && grep -q "Bridge hello rejected" "$LOG_FILE"; then
      echo "错误: Bridge hello 被拒绝，请检查 API Key 是否有效或已在控制台解绑" >&2
      tail -n 10 "$LOG_FILE" >&2 || true
      return 1
    fi
    sleep 1
    i=$((i + 1))
  done
  echo "错误: 等待 Bridge hello 超时（${timeout}s），请执行: ${INSTALL_DIR}/status.sh" >&2
  tail -n 15 "$LOG_FILE" >&2 || true
  return 1
}

install_systemd_service() {
  local unit_dir="${HOME}/.config/systemd/user"
  mkdir -p "$unit_dir"
  cat > "${unit_dir}/${SERVICE_NAME}.service" <<EOF
[Unit]
Description=AIVoice Bridge
After=network-online.target

[Service]
Type=simple
ExecStart=${INSTALL_DIR}/run-bridge.sh
WorkingDirectory=${INSTALL_DIR}
StandardOutput=append:${LOG_FILE}
StandardError=append:${LOG_FILE}
Restart=on-failure
RestartSec=10

[Install]
WantedBy=default.target
EOF
  systemctl --user daemon-reload
  systemctl --user enable "${SERVICE_NAME}"
  systemctl --user restart "${SERVICE_NAME}"
}

start_bridge_nohup() {
  : > "$LOG_FILE"
  nohup "${INSTALL_DIR}/run-bridge.sh" >> "$LOG_FILE" 2>&1 &
  echo $! > "${INSTALL_DIR}/bridge.pid"
}

start_bridge_daemon() {
  if [[ "$(uname -s)" == "Linux" ]] && command -v systemctl >/dev/null 2>&1; then
    install_systemd_service
  else
    start_bridge_nohup
  fi
}

JAR_TARGET="${INSTALL_DIR}/aivoice-bridge.jar"
CONFIG_PATH="${INSTALL_DIR}/config.json"
DOWNLOAD_URL="${CUSTOM_JAR_URL:-$JAR_URL}"

if [[ -f "$CONFIG_PATH" ]]; then
  cp "$CONFIG_PATH" "${CONFIG_PATH}.bak"
fi
if [[ -f "$JAR_TARGET" ]]; then
  cp "$JAR_TARGET" "${JAR_TARGET}.bak"
fi

if [[ "$FORCE" -eq 1 ]] || ! is_valid_jar "$JAR_TARGET"; then
  if [[ -f "$JAR_TARGET" ]] && [[ "$FORCE" -ne 1 ]]; then
    echo "检测到已存在的 ${JAR_TARGET} 不是有效 jar（前两字节非 PK），重新下载..."
    rm -f "$JAR_TARGET"
  else
    echo "正在下载 Bridge 程序包..."
  fi
  if [[ "$DOWNLOAD_URL" =~ ^file:// ]]; then
    cp "${DOWNLOAD_URL#file://}" "$JAR_TARGET"
  else
    curl -fsSL "$DOWNLOAD_URL" -o "$JAR_TARGET"
  fi
  if ! is_valid_jar "$JAR_TARGET"; then
    echo "错误: 下载得到的文件不是有效 jar (前两字节非 PK)" >&2
    echo "  URL: $DOWNLOAD_URL" >&2
    echo "  请确认服务器上的 jar 完整、链接没被反向代理或登录页拦截" >&2
    rm -f "$JAR_TARGET"
    exit 1
  fi
fi

GATEWAY_TOKEN=""
if read_gateway_token; then
  echo "已从 OpenClaw 配置读取 Gateway Token"
else
  echo "警告: 未找到 OpenClaw Gateway Token" >&2
  echo "  请先安装 OpenClaw 并执行: openclaw doctor --generate-gateway-token" >&2
  echo "  或设置环境变量 OPENCLAW_GATEWAY_TOKEN" >&2
fi

if [[ "$NO_START" -eq 0 ]] && [[ -z "${GATEWAY_TOKEN:-}" ]]; then
  echo "错误: OpenClaw Gateway Token 为空，Bridge 无法启动" >&2
  echo "  执行: openclaw doctor --generate-gateway-token" >&2
  echo "  或: export OPENCLAW_GATEWAY_TOKEN=你的token" >&2
  exit 1
fi

if ! check_gateway; then
  echo "警告: 本机 OpenClaw Gateway (127.0.0.1:18789) 未就绪" >&2
  echo "  请先启动: openclaw gateway" >&2
  if [[ "$NO_START" -eq 0 ]]; then
    echo "错误: Gateway 未运行，无法启动 Bridge" >&2
    exit 1
  fi
fi

cat > "$CONFIG_PATH" <<EOF
{
  "apiKey": "${API_KEY}",
  "relayUrl": "${RELAY_URL}",
  "deviceId": "${DEVICE_ID}",
  "localGatewayUrl": "${LOCAL_GATEWAY_URL}",
  "localGatewayToken": "${GATEWAY_TOKEN}"
}
EOF
chmod 600 "$CONFIG_PATH"

write_run_script
write_status_script

echo "已安装到: ${INSTALL_DIR}"
echo "设备 ID (deviceId): ${DEVICE_ID}"
echo "配置文件: ${CONFIG_PATH} (权限 600)"

if [[ "$NO_START" -eq 1 ]]; then
  echo "已完成配置，未启动进程（--no-start）"
  echo "启动说明: ${INSTALL_DIR}/run-bridge.sh  或  systemctl --user start ${SERVICE_NAME}"
  exit 0
fi

ensure_java
write_run_script

if [[ "$FOREGROUND" -eq 1 ]]; then
  echo "正在前台启动 AIVoice Bridge..."
  exec "$JAVA_CMD" -jar "$JAR_TARGET"
fi

echo "正在启动 AIVoice Bridge（守护进程）..."
start_bridge_daemon

if ! wait_for_hello; then
  rollback_install
  exit 1
fi

echo ""
echo "安装完成。查看状态: ${INSTALL_DIR}/status.sh"
echo "查看日志: ${LOG_FILE}"
