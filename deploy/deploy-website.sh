#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
BACKEND_DIR="$ROOT_DIR/website-backend"
RUNTIME_DIR="$ROOT_DIR/runtime/website"

set -a
source "$ROOT_DIR/runtime/deploy.env"
source "$RUNTIME_DIR/deployment.env"
set +a

export WEBSITE_BACKEND_IMAGE=project-seeker-website-backend
COMPOSE=(docker compose --env-file "$RUNTIME_DIR/deployment.env" -f "$RUNTIME_DIR/website.compose.yaml")
"${COMPOSE[@]}" config --quiet

cd "$BACKEND_DIR"
mvn clean package spring-boot:repackage
docker build -t "$WEBSITE_BACKEND_IMAGE" .

"${COMPOSE[@]}" up -d --no-deps --force-recreate --wait backend
"${COMPOSE[@]}" up -d --no-deps --force-recreate caddy

echo "Website deployed at https://${WEBSITE_DOMAIN}"
