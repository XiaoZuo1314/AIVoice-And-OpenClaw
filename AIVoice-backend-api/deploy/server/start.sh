#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="${DIR}/aivoice-app.jar"
PID_FILE="${DIR}/aivoice-app.pid"
LOG_FILE="${DIR}/logs/aivoice-app.log"

if [[ ! -f "${JAR}" ]]; then
  echo "找不到 ${JAR}，请先执行 deploy/server 目录下的打包说明或从 target 复制 jar"
  exit 1
fi

mkdir -p "${DIR}/logs"

if [[ -f "${PID_FILE}" ]] && kill -0 "$(cat "${PID_FILE}")" 2>/dev/null; then
  echo "AIVoice 已在运行 (pid=$(cat "${PID_FILE}"))"
  exit 0
fi

echo "启动 AIVoice (transport=${OPENCLAW_TRANSPORT:-relay}, port=${SERVER_PORT:-18080})..."
nohup java -jar "${JAR}" >> "${LOG_FILE}" 2>&1 &
echo $! > "${PID_FILE}"
echo "已启动 pid=$(cat "${PID_FILE})，日志: ${LOG_FILE}"
