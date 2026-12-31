#!/usr/bin/env bash
# Testa backup.sh com docker, rclone e curl falsos: caminho feliz, falha do dump e sigilo das credenciais.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/bin" "$tmp/bucket"

cat > "$tmp/bin/docker" <<'STUB'
#!/usr/bin/env bash
case "$*" in
  *pg_dump*) [ -n "${FAIL_DUMP:-}" ] && exit 1; echo "conteudo-do-dump" ;;
  *pg_restore*) cat > /dev/null ;;
esac
STUB
cat > "$tmp/bin/rclone" <<'STUB'
#!/usr/bin/env bash
echo "rclone $*" >> "$CALLS"
[ "$1" = copyto ] && cp "$2" "$3"
exit 0
STUB
cat > "$tmp/bin/curl" <<'STUB'
#!/usr/bin/env bash
echo "ping ${!#}" >> "$CALLS"
STUB
chmod +x "$tmp/bin/"*

cat > "$tmp/env" <<ENV
BACKUP_REMOTE=$tmp/bucket
BACKUP_RETENTION_DAYS=7
HEALTHCHECK_BACKUP_URL=https://hc.test/ping/uuid-de-teste
RCLONE_CONFIG_R2_SECRET_ACCESS_KEY=credencial-que-nao-pode-aparecer
ENV
export CALLS="$tmp/calls" ENV_FILE="$tmp/env" PATH="$tmp/bin:$PATH"
fail() { echo "FALHOU: $*"; exit 1; }

out="$(bash "$here/backup.sh" 2>&1)" || fail "backup deveria ter passado: $out"
ls "$tmp/bucket"/agenda-*.dump > /dev/null || fail "dump não chegou ao bucket"
grep -q "ping https://hc.test/ping/uuid-de-teste/start" "$CALLS" || fail "sem ping de início"
grep -qx "ping https://hc.test/ping/uuid-de-teste" "$CALLS" || fail "sem ping de sucesso"
grep -q "rclone delete --min-age 7d" "$CALLS" || fail "retenção não aplicada"
grep -q "/fail" "$CALLS" && fail "ping de falha em execução boa"
echo "$out" | grep -q "credencial-que-nao-pode-aparecer" && fail "credencial no log"

rm -f "$CALLS" "$tmp/bucket"/*
if out="$(FAIL_DUMP=1 bash "$here/backup.sh" 2>&1)"; then fail "falha do dump deveria derrubar o backup"; fi
grep -q "ping https://hc.test/ping/uuid-de-teste/fail" "$CALLS" || fail "sem ping de falha"
grep -q "rclone" "$CALLS" && fail "enviou arquivo mesmo com o dump quebrado"
grep -qx "ping https://hc.test/ping/uuid-de-teste" "$CALLS" && fail "ping de sucesso em execução ruim"
echo "$out" | grep -q "credencial-que-nao-pode-aparecer" && fail "credencial no log de falha"

echo "backup.test.sh: ok"
