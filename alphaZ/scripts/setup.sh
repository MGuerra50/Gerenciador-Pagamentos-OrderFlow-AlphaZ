#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
if command -v java >/dev/null 2>&1; then
    exec java scripts/PrepareLocal.java "$@"
fi

workspace_path="$(pwd -P)"
exec docker run --rm --user "$(id -u):$(id -g)" \
    --mount "type=bind,source=$workspace_path,target=$workspace_path" \
    --workdir "$workspace_path" --env HOME=/tmp \
    maven:3.10.2-eclipse-temurin-25 java scripts/PrepareLocal.java "$@"
