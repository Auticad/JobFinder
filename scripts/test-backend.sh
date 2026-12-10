#!/usr/bin/env sh
# Esegue i test del backend senza Maven installato: usa un container Maven con accesso a Docker
# (i test di integrazione avviano un PostgreSQL temporaneo con Testcontainers).
set -eu
cd "$(dirname "$0")/../backend"

# Git Bash su Windows riscrive i percorsi tipo /app: lo disattivo e passo la cartella in formato Windows.
export MSYS_NO_PATHCONV=1
export MSYS2_ARG_CONV_EXCL='*'
if HOST_DIR=$(pwd -W 2>/dev/null); then :; else HOST_DIR=$PWD; fi

docker run --rm -v "$HOST_DIR":/app -w /app -v jobfinder-m2:/root/.m2 \
  -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  maven:3.9-eclipse-temurin-21 mvn -B test "$@"
