#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PID_FILE="${DIR}/aivoice-app.pid"

if [[ ! -f "${PID_FILE}" ]]; then
  echo "未找到 pid 文件，可能未启动"
  exit 0
fi

PID="$(cat "${PID_FILE}")"
if kill -0 "${PID}" 2>/dev/null; then
  kill "${PID}"
  echo "已停止 AIVoice (pid=${PID})"
else
  echo "进程不存在 (pid=${PID})"
fi
rm -f "${PID_FILE}"
