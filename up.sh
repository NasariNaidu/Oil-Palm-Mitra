#!/usr/bin/env bash
set -euo pipefail

cd ~/oilpalm-mitra
DOCKER_BUILDKIT=1 docker compose up -d --build app
docker compose logs -f --tail=40 app
