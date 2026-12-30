#!/usr/bin/env bash
set -euo pipefail

export PORT="${PORT:-8080}"
mkdir -p "${STORAGE_ROOT:-/app/storage/documents}"

# Render Nginx config with Render's injected PORT
envsubst '${PORT}' < /etc/nginx/templates/default.conf.template > /etc/nginx/conf.d/default.conf
nginx -t

# Start Spring Boot strictly on internal 127.0.0.1:8081 with 512 MB-safe heap limits
env -u PORT SERVER_PORT=8081 java \
  -Xms128m \
  -Xmx256m \
  -XX:MaxMetaspaceSize=128m \
  -Dserver.address=127.0.0.1 \
  -Dserver.port=8081 \
  -jar /app/app.jar &
JAVA_PID=$!

# Start Nginx in foreground
nginx -g 'daemon off;' &
NGINX_PID=$!

cleanup() {
  kill -TERM "${JAVA_PID}" "${NGINX_PID}" 2>/dev/null || true
}
trap cleanup TERM INT

# Exit safely if either process terminates
wait -n "${JAVA_PID}" "${NGINX_PID}"
EXIT_CODE=$?
cleanup
wait "${JAVA_PID}" "${NGINX_PID}" 2>/dev/null || true
exit "${EXIT_CODE}"
