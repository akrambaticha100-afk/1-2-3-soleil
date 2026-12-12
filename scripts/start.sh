#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

PORT="${PORT:-8080}"

echo "==> [1/3] Compiling Java 25 Backend & Console Edition..."
mkdir -p backend/out/classes
find backend/src -name "*.java" > /tmp/soleil_sources.txt
javac -encoding UTF-8 -d backend/out/classes @/tmp/soleil_sources.txt
javac -encoding UTF-8 -d backend/out/classes SudokuConsole.java

echo "==> [2/3] Running Backend Test Suite..."
java -cp backend/out/classes com.soleil.BackendTestRunner

if [[ "${1:-}" == "--test-only" ]]; then
  exit 0
fi

if [[ ! -f frontend/dist/index.html ]]; then
  echo "==> [3/3] Building React TypeScript Frontend..."
  (cd frontend && npm install && npm run build)
fi

echo "==> Starting 1, 2, 3, Soleil ! Full-Stack Server on http://localhost:${PORT} ..."
exec java -cp backend/out/classes com.soleil.SoleilServerMain \
  --port "$PORT" \
  --static "frontend/dist" \
  --data "backend/data/leaderboard.json"
