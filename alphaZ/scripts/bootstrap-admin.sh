#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
trap 'unset ORDERFLOW_BOOTSTRAP_NAME ORDERFLOW_BOOTSTRAP_EMAIL ORDERFLOW_BOOTSTRAP_PASSWORD' EXIT
read -rp 'Nome: ' ORDERFLOW_BOOTSTRAP_NAME
read -rp 'E-mail: ' ORDERFLOW_BOOTSTRAP_EMAIL
read -rsp 'Senha: ' ORDERFLOW_BOOTSTRAP_PASSWORD
printf '\n'
export ORDERFLOW_BOOTSTRAP_NAME ORDERFLOW_BOOTSTRAP_EMAIL ORDERFLOW_BOOTSTRAP_PASSWORD
docker compose run --rm --no-deps \
    -e ORDERFLOW_BOOTSTRAP_NAME -e ORDERFLOW_BOOTSTRAP_EMAIL -e ORDERFLOW_BOOTSTRAP_PASSWORD \
    api --spring.profiles.active=bootstrap-admin --spring.main.web-application-type=none
