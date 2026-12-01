#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
GAME_DIR="$(cd "$SCRIPT_DIR/../game" && pwd)"
RUNTIME_DIR="$(cd "$SCRIPT_DIR/../runtime" && pwd)"
COMPOSE_FILE="$RUNTIME_DIR/bot.compose.yaml"

set -a
source "$RUNTIME_DIR/deploy.env"
set +a

export BOT_IMAGE=project-seeker
docker compose -f "$COMPOSE_FILE" config --quiet

cd "$GAME_DIR"
mvn clean package spring-boot:repackage
docker build -t "$BOT_IMAGE" .

docker compose -f "$COMPOSE_FILE" up -d --no-deps --force-recreate bot
