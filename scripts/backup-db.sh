#!/usr/bin/env sh
# Copia del database in backups/jobfinder-AAAAMMGG-HHMM.sql.gz
# Uso: scripts/backup-db.sh [file compose] [file env]   (default: docker-compose.yml e .env)
# Variabile opzionale: KEEP_DAYS (default 14) = giorni di copie da conservare; 0 = non cancellare nulla.
# Ripristino (sul database vuoto o da ricreare):
#   gunzip -c backups/FILE.sql.gz | docker compose exec -T db psql -U <POSTGRES_USER> -d <POSTGRES_DB>
# Attenzione: la copia contiene le chiavi API e la password SMTP in forma CIFRATA. Per poterle rileggere dopo un
# ripristino serve la stessa SETTINGS_ENCRYPTION_KEY: conservala a parte (gestore di password), non nel backup.
set -eu
cd "$(dirname "$0")/.."
COMPOSE_FILE="${1:-docker-compose.yml}"
ENV_FILE="${2:-.env}"
KEEP_DAYS="${KEEP_DAYS:-14}"

[ -f "$ENV_FILE" ] || { echo "File $ENV_FILE non trovato" >&2; exit 1; }

# Legge una variabile dal file env senza eseguirlo (i valori possono contenere spazi, < > o virgolette).
env_get() {
  tr -d '\r' < "$ENV_FILE" | sed -n "s/^$1=//p" | tail -n 1 | sed 's/^"\(.*\)"$/\1/'
}
PGUSER_NAME="$(env_get POSTGRES_USER)"
PGDB_NAME="$(env_get POSTGRES_DB)"
[ -n "$PGUSER_NAME" ] && [ -n "$PGDB_NAME" ] || { echo "POSTGRES_USER o POSTGRES_DB mancanti in $ENV_FILE" >&2; exit 1; }

umask 077                      # la copia contiene dati personali: leggibile solo da te
mkdir -p backups
STAMP="$(date +%Y%m%d-%H%M)"
OUT="backups/jobfinder-$STAMP.sql.gz"
TMP="backups/.jobfinder-$STAMP.sql.tmp"
trap 'rm -f "$TMP" "$TMP.gz"' EXIT

# Prima su file temporaneo: con una pipe un pg_dump fallito lascerebbe un file "valido" ma vuoto.
docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" exec -T db \
  pg_dump -U "$PGUSER_NAME" -d "$PGDB_NAME" --no-owner > "$TMP"

# Un dump completo di pg_dump termina sempre con questa riga
if ! tail -n 5 "$TMP" | grep -q "PostgreSQL database dump complete"; then
  echo "Backup non riuscito: il dump è incompleto" >&2
  exit 1
fi
gzip -c "$TMP" > "$TMP.gz"
gzip -t "$TMP.gz"              # verifica che l'archivio si legga
mv "$TMP.gz" "$OUT"
echo "Backup salvato in $OUT ($(wc -c < "$OUT" | tr -d ' ') byte)"

if [ "$KEEP_DAYS" -gt 0 ] 2>/dev/null; then
  find backups -name 'jobfinder-*.sql.gz' -type f -mtime +"$KEEP_DAYS" -print -delete | sed 's/^/Eliminata copia vecchia: /'
fi
