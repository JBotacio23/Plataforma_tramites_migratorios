#!/usr/bin/env bash
# Ensayo de restauración (HU-145): restaura un respaldo de scripts/respaldo.sh en un PostgreSQL 16 temporal y limpio
# (contenedor desechable) y comprueba que la copia es completa: mismas tablas, mismos conteos de filas que en el origen
# al momento del respaldo, y todas las claves foráneas presentes y validadas (relaciones sin huérfanos).
# Nunca toca la base de producción ni la local: el contenedor se borra al terminar.
#
# Uso:  bash scripts/restaurar.sh respaldos/AAAA-MM-DD_HHMM-local.dump
# Deja el informe en respaldos/<respaldo>.ensayo.md (cópielo a docs/calidad/ como evidencia).
set -uo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1   # Git Bash en Windows: no traducir rutas como /tmp dentro de los comandos docker

DUMP="${1:-}"
[[ -f "$DUMP" ]] || { echo "Uso: bash scripts/restaurar.sh respaldos/<archivo>.dump" >&2; exit 1; }
BASE="${DUMP%.dump}"
CONTEOS="${BASE}.conteos.tsv"
[[ -f "$CONTEOS" ]] || { echo "Falta $CONTEOS (se genera con scripts/respaldo.sh)." >&2; exit 1; }
INFORME="${BASE}.ensayo.md"
APP_ROLE="${POSTGRES_APP_ROLE:-tm_app}"

# Se restaura con la misma version de PostgreSQL con la que se hizo el respaldo.
PG_VERSION="$( [[ -f "${BASE}.extensiones.tsv" ]] && awk -F'\t' '$1 == "pg" {print $2}' "${BASE}.extensiones.tsv" | tr -d '\r')"
PG_VERSION="${PG_VERSION:-16}"
IMG="postgres:${PG_VERSION}-alpine"
NOMBRE="tramites-ensayo-$$"
CLAVE="$(LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 24 || true)"
trap 'docker rm -f "$NOMBRE" >/dev/null 2>&1' EXIT

echo "==> Levantando PostgreSQL $PG_VERSION temporal ($NOMBRE)"
docker run -d --name "$NOMBRE" -e POSTGRES_PASSWORD="$CLAVE" "$IMG" >/dev/null || exit 1
for _ in $(seq 1 60); do docker exec "$NOMBRE" pg_isready -U postgres -h 127.0.0.1 >/dev/null 2>&1 && break; sleep 1; done
psql_e() { docker exec -i "$NOMBRE" psql -U postgres -X -q -v ON_ERROR_STOP=1 "$@"; }

echo "==> Preparando extensiones, esquemas y roles"
# Extensiones en el mismo esquema que en el origen (lo registra respaldo.sh); por defecto, public.
EXT="${BASE}.extensiones.tsv"
PREP=""
for e in pgcrypto citext pg_trgm btree_gist; do
  esq="$( [[ -f "$EXT" ]] && awk -F'\t' -v e="$e" '$1 == e {print $2}' "$EXT" | tr -d '\r')"
  esq="${esq:-public}"
  PREP+="CREATE SCHEMA IF NOT EXISTS \"$esq\"; CREATE EXTENSION IF NOT EXISTS $e SCHEMA \"$esq\";"$'\n'
done
FLYWAY_ESQUEMA="$( [[ -f "$EXT" ]] && awk -F'\t' '$1 == "flyway" {print $2}' "$EXT" | tr -d '\r')"
PREP+="CREATE SCHEMA IF NOT EXISTS \"${FLYWAY_ESQUEMA:-public}\";"$'\n'
printf '%s' "$PREP" | psql_e
psql_e <<SQL
DO \$\$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'tm_owner') THEN CREATE ROLE tm_owner NOLOGIN; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '$APP_ROLE') THEN CREATE ROLE "$APP_ROLE" NOLOGIN; END IF;
END \$\$;
SQL

LOG="${BASE}.restore.log"
: > "$LOG"
for f in "$DUMP" "${BASE}.flyway.dump"; do
  [[ -f "$f" ]] || continue
  echo "==> Restaurando $(basename "$f")"
  docker cp "$f" "$NOMBRE:/tmp/r.dump" >/dev/null
  docker exec "$NOMBRE" pg_restore -U postgres -d postgres --no-owner /tmp/r.dump 2>> "$LOG"
done
ERRORES=$(grep -c "error:" "$LOG" || true)

CONTEOS_SQL="
select n.nspname || '.' || c.relname,
       (xpath('/row/c/text()', query_to_xml(format('select count(*) as c from %I.%I', n.nspname, c.relname), false, true, '')))[1]::text
from pg_class c join pg_namespace n on n.oid = c.relnamespace
where c.relkind = 'r' and (n.nspname in ('portal','catalogo') or c.relname = 'flyway_schema_history')
order by 1;"
RESTAURADOS="$(mktemp)"
printf '%s\n' "$CONTEOS_SQL" | psql_e -A -t -F $'\t' > "$RESTAURADOS"
FK="$(printf '%s\n' "select count(*) || '|' || count(*) filter (where not convalidated) from pg_constraint c join pg_namespace n on n.oid = c.connamespace where c.contype = 'f' and n.nspname in ('portal','catalogo');" | psql_e -A -t)"
FK_TOTAL="${FK%%|*}"; FK_SIN_VALIDAR="${FK##*|}"

awk -F'\t' -v errores="$ERRORES" -v fk_total="${FK_TOTAL:-0}" -v fk_sin="${FK_SIN_VALIDAR:-?}" -v dump="$DUMP" \
    -v fecha="$(date '+%Y-%m-%d %H:%M')" -v informe="$INFORME" -v pg="$PG_VERSION" '
  FNR == NR { if (NF >= 2) { o[$1] = $2; t[$1] = 1; no++; so += $2 } next }
  NF >= 2   { r[$1] = $2; t[$1] = 1; nr++; sr += $2 }
  END {
    ok = (errores == 0 && fk_sin == "0" && fk_total > 0)
    n = 0; for (k in t) claves[++n] = k
    for (i = 2; i <= n; i++) { v = claves[i]; j = i - 1; while (j > 0 && claves[j] > v) { claves[j + 1] = claves[j]; j-- } claves[j + 1] = v }
    detalle = ""
    for (i = 1; i <= n; i++) {
      k = claves[i]; a = (k in o) ? o[k] : "-"; b = (k in r) ? r[k] : "-"
      igual = (a == b); if (!igual) ok = 0
      detalle = detalle "| `" k "` | " a " | " b " | " (igual ? "sí" : "NO") " |\n"
    }
    res = ok ? "APROBADO" : "RECHAZADO"
    print "# Ensayo de restauración — " fecha "\n" > informe
    print "- Respaldo: `" dump "`" > informe
    print "- Destino: PostgreSQL " pg " temporal y limpio (contenedor desechable)" > informe
    print "- **Resultado: " res "**\n" > informe
    print "| Comprobación | Valor |\n|---|---|" > informe
    print "| Tablas en origen / restauradas | " no " / " nr " |" > informe
    print "| Filas en origen / restauradas | " so " / " sr " |" > informe
    print "| Errores de `pg_restore` | " errores " |" > informe
    print "| Claves foráneas restauradas | " fk_total " |" > informe
    print "| Claves foráneas sin validar (relaciones rotas) | " fk_sin " |\n" > informe
    printf "| Tabla | Filas origen | Filas restauradas | Igual |\n|---|---|---|---|\n%s", detalle > informe
    print res ": " nr " tablas, " sr " filas, " fk_total " claves foráneas validadas, " errores " errores de pg_restore"
    print "Informe: " informe
    exit (ok ? 0 : 2)
  }' "$CONTEOS" "$RESTAURADOS"
RES=$?
rm -f "$RESTAURADOS"
exit $RES
