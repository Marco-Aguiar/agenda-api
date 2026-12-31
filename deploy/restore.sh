#!/usr/bin/env bash
# Restaura um backup no Postgres de produção, SUBSTITUINDO os dados atuais.
#   ./restore.sh                      lista os backups do bucket
#   ./restore.sh agenda-AAAAMMDDTHHMMSSZ.dump   baixa do bucket e restaura
#   ./restore.sh /caminho/arquivo.dump          restaura um arquivo local
# Em servidor novo, suba a stack uma vez antes (o Flyway cria o usuário agenda_app que o dump referencia).
set -Eeuo pipefail
cd "$(dirname "$0")"

set -a
# shellcheck disable=SC1090
. "${ENV_FILE:-./.env}"
set +a
compose() { docker compose -f docker-compose.prod.yml "$@"; }

if [ $# -eq 0 ]; then
  : "${BACKUP_REMOTE:?defina BACKUP_REMOTE em deploy/.env}"
  rclone lsf --include "agenda-*.dump" "$BACKUP_REMOTE" | sort
  exit 0
fi

workdir="$(mktemp -d)"
trap 'rm -rf "$workdir"' EXIT
dump="$1"
if [ ! -f "$dump" ]; then
  : "${BACKUP_REMOTE:?defina BACKUP_REMOTE em deploy/.env}"
  rclone copyto "$BACKUP_REMOTE/$1" "$workdir/restore.dump"
  dump="$workdir/restore.dump"
fi
compose exec -T db pg_restore --list > /dev/null < "$dump"

if [ "${RESTORE_CONFIRM:-}" != "sim" ]; then
  read -r -p "Isto APAGA os dados atuais do banco e restaura '$1'. Digite 'sim' para continuar: " answer
  [ "$answer" = "sim" ] || { echo "Cancelado."; exit 1; }
fi

# A API fica parada durante a restauração; em uma única transação, qualquer erro desfaz tudo.
compose stop api
compose exec -T db sh -c 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --clean --if-exists --single-transaction' < "$dump"
compose start api
echo "Restauração concluída. Confira: curl -fsS http://127.0.0.1:${API_PORT:-8080}/actuator/health/readiness"
