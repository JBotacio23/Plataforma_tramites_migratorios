#!/usr/bin/env bash
# Genera .env a partir de .env.example con contrasenias aleatorias (CSPRNG del SO).
# Uso: scripts/generar-env.sh [--force]   (no sobrescribe un .env existente salvo --force)
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ -f .env && "${1:-}" != "--force" ]]; then
  echo ".env ya existe; use --force para regenerarlo (se pierden las contrasenias actuales)." >&2
  exit 1
fi

# `|| true`: al cerrar head, tr recibe SIGPIPE; con pipefail + set -e eso abortaria el script a mitad del .env.
rand_alnum() { LC_ALL=C tr -dc 'A-Za-z0-9' < /dev/urandom | head -c "${1:-32}" || true; }
rand_b64_32() { head -c 32 /dev/urandom | base64 | tr -d '\n'; }

# Sin arrays asociativos: macOS trae bash 3.2.
valor_generado() {
  case "$1" in
    POSTGRES_SUPERUSER_PASSWORD|POSTGRES_OWNER_PASSWORD|POSTGRES_APP_PASSWORD|SONAR_DB_PASSWORD) rand_alnum 32 ;;
    SONAR_ADMIN_NEW_PASSWORD) printf '%sAa1' "$(rand_alnum 24)" ;;
    APP_CRYPTO_KEY) rand_b64_32 ;;
  esac
}

: > .env
while IFS= read -r linea || [[ -n "$linea" ]]; do
  if [[ "$linea" =~ ^([A-Z0-9_]+)=(.*)$ ]]; then
    clave="${BASH_REMATCH[1]}"
    valor="${BASH_REMATCH[2]}"
    valor="${valor%%[[:space:]]#*}"          # quita comentario en linea
    valor="${valor%"${valor##*[![:space:]]}"}" # rtrim
    generado="$(valor_generado "$clave")"
    if [[ -n "$generado" ]]; then valor="$generado"; fi
    printf '%s=%s\n' "$clave" "$valor" >> .env
  else
    printf '%s\n' "$linea" >> .env
  fi
done < .env.example
chmod 600 .env 2>/dev/null || true
echo ".env generado (contrasenias aleatorias). No lo versione."
