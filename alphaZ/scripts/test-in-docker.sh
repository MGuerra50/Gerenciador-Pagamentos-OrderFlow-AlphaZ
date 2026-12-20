#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
workspace_path="$(pwd -P)"
mkdir -p .maven-cache/repository
if [ "$#" -eq 0 ]; then
    set -- clean verify
fi

exec docker run --rm \
    --user "$(id -u):$(id -g)" \
    --group-add "$(stat -c '%g' /var/run/docker.sock)" \
    --mount "type=bind,source=$workspace_path,target=$workspace_path" \
    --mount "type=bind,source=$workspace_path/.maven-cache/repository,target=/maven-cache" \
    --mount type=bind,source=/var/run/docker.sock,target=/var/run/docker.sock \
    --workdir "$workspace_path" \
    --add-host host.docker.internal:host-gateway \
    --env TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
    --env HOME=/tmp \
    --env MAVEN_CONFIG=/tmp/.m2 \
    --env MAVEN_OPTS=-Duser.home=/tmp \
    maven:3.10.2-eclipse-temurin-25 \
    mvn --batch-mode --no-transfer-progress -Dmaven.repo.local=/maven-cache "$@"
