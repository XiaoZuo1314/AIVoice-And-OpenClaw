#!/usr/bin/env bash
# 打包 AIVoice 服务端 + Bridge 发布资源
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

ENV_FILE="deploy/release.env"
if [[ ! -f "$ENV_FILE" ]]; then
  ENV_FILE="deploy/release.env.example"
  echo "提示: 使用 $ENV_FILE，可复制为 deploy/release.env 自定义公网地址"
fi

# shellcheck disable=SC1090
source "$ENV_FILE"

HOST="${AIVOICE_PUBLIC_HOST:-47.83.8.169}"
PORT="${AIVOICE_PUBLIC_PORT:-18080}"
STATIC_PATH="${AIVOICE_STATIC_BRIDGE_PATH:-/static/bridge}"
BRIDGE_JAR_URL="${AIVOICE_BRIDGE_JAR_URL:-https://cloudzaoai.oss-rg-china-mainland.aliyuncs.com/longxia/aivoice-bridge.jar}"
RELAY_URL="ws://${HOST}:${PORT}/api/v1/relay/bridge"
ARTIFACT_BASE="http://${HOST}:${PORT}${STATIC_PATH}"

echo "正在执行 Maven 打包..."
./mvnw -DskipTests package

APP_JAR="$(ls -1 aivoice-app/target/aivoice-app-*.jar | grep -v original | head -1)"
BRIDGE_JAR="$(ls -1 aivoice-bridge/target/aivoice-bridge-*.jar | grep -v original | head -1)"

mkdir -p deploy/server deploy/artifacts/bridge
cp -f "$APP_JAR" deploy/server/aivoice-app.jar
cp -f "$BRIDGE_JAR" deploy/artifacts/bridge/aivoice-bridge.jar

publish_install() {
  local src="$1"
  local dest="$2"
  sed -e "s|ws://47.83.8.169:18080/api/v1/relay/bridge|${RELAY_URL}|g" \
      -e "s|http://47.83.8.169:18080/static/bridge|${ARTIFACT_BASE}|g" \
      -e "s|ws://47.83.8.169:8080/api/v1/relay/bridge|${RELAY_URL}|g" \
      -e "s|http://47.83.8.169:8080/static/bridge|${ARTIFACT_BASE}|g" \
      -e "s|https://cloudzaoai.oss-rg-china-mainland.aliyuncs.com/longxia/aivoice-bridge.jar|${BRIDGE_JAR_URL}|g" \
      "$src" > "$dest"
  chmod +x "$dest" 2>/dev/null || true
}

publish_install deploy/bridge/install.sh deploy/artifacts/bridge/install.sh
publish_install deploy/bridge/install.ps1 deploy/artifacts/bridge/install.ps1

VERSION="$(grep -m1 '<version>' pom.xml | sed 's/.*<version>\(.*\)<\/version>.*/\1/')"
cat > deploy/artifacts/bridge/VERSION.txt <<EOF
version=${VERSION}
built_at=$(date '+%Y-%m-%d %H:%M:%S')
relay_url=${RELAY_URL}
artifact_base=${ARTIFACT_BASE}
app_jar=deploy/server/aivoice-app.jar
bridge_jar=deploy/artifacts/bridge/aivoice-bridge.jar
server_static_dir=/opt/aivoice/static/bridge
EOF

echo ""
echo "打包完成:"
echo "  服务端: deploy/server/aivoice-app.jar"
echo "  Bridge: deploy/artifacts/bridge/"
echo "上传到服务器: deploy/artifacts/bridge/ -> /opt/aivoice/static/bridge"
echo "安装: curl -fsSL ${ARTIFACT_BASE}/install.sh | bash"
