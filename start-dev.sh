#!/usr/bin/env bash
# Start both LEGOSYNC Java Server and Vite Frontend (macOS / Linux)
set -e

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"

echo "Starting LEGOSYNC Java Server (TCP 9000 | UDP 9001 | HTTP 8080)..."
(cd "$ROOT_DIR" && mvn -q compile exec:java -Dexec.mainClass=gr.hua.lego.Main -Dexec.args="server") &
SERVER_PID=$!

echo "Starting Vite Frontend (HTTP 5173 --host)..."
(cd "$ROOT_DIR/frontend" && npm run dev -- --host) &
FRONTEND_PID=$!

trap 'echo "Stopping LEGOSYNC..."; kill $SERVER_PID $FRONTEND_PID 2>/dev/null || true' INT TERM EXIT
wait
