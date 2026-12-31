#!/usr/bin/env bash
# Backup do Postgres de produção: pg_dump comprimido -> bucket S3/R2 (rclone) -> limpeza por retenção.
# Avisa o Healthchecks no início, no sucesso e na falha. Uso (cron diário):
#   15 3 * * * /caminho/agenda-api/deploy/backup.sh >> /var/log/agenda-backup.log 2>&1
# Nunca use `set -x` aqui: o ambiente carrega credenciais.
set -Eeuo pipefail
cd "$(dirname "$0")"

set -a
# shellcheck disable=SC1090
. "${ENV_FILE:-./.env}"
set +a
: "${BACKUP_REMOTE:?defina BACKUP_REMOTE em deploy/.env}"
RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-14}"

log() { echo "$(date -u +%FT%TZ) $*"; }
ping() {
  [ -z "${HEALTHCHECK_BACKUP_URL:-}" ] && return 0
  curl -fsS -m 10 --retry 3 -o /dev/null "${HEALTHCHECK_BACKUP_URL}$1" || log "aviso: ping de monitoramento falhou"
}
compose() { docker compose -f docker-compose.prod.yml "$@"; }

workdir="$(mktemp -d)"
trap 'rm -rf "$workdir"' EXIT
trap 'log "BACKUP FALHOU (linha $LINENO)"; ping /fail' ERR

ping /start
file="agenda-$(date -u +%Y%m%dT%H%M%SZ).dump"

# Formato custom do pg_dump: já comprimido e restaurável com pg_restore.
compose exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -Z 9' > "$workdir/$file"
# Um dump truncado não pode contar como backup: confere que o arquivo é legível por inteiro.
compose exec -T db pg_restore --list > /dev/null < "$workdir/$file"

rclone copyto "$workdir/$file" "$BACKUP_REMOTE/$file"
rclone delete --min-age "${RETENTION_DAYS}d" --include "agenda-*.dump" "$BACKUP_REMOTE"

log "backup ok: $file ($(du -h "$workdir/$file" | cut -f1)), retenção de ${RETENTION_DAYS} dias"
ping ""
