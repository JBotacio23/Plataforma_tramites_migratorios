#!/usr/bin/env bash
export MSYS_NO_PATHCONV=1   # Git Bash en Windows: no traducir rutas dentro de los comandos docker
# Respaldo de la plataforma (HU-145) con el cliente de PostgreSQL 16 en Docker: no hace falta instalar nada.
# Respalda solo lo de la plataforma: esquemas portal y catalogo + historial de Flyway (public.flyway_schema_history).
# Junto al respaldo guarda los conteos de filas tomados en el mismo momento, para que scripts/restaurar.sh compruebe
# que la restauración es completa.
#
# Origen de los datos:
#   - Por defecto, la base local del docker-compose (lee .env; se conecta como superusuario).
#   - Producción u otra base: exporte RESPALDO_DB_URL con la cadena de conexión de Supabase (botón «Connect»,
#     modo Session, usuario postgres), por ejemplo:
#       export RESPALDO_DB_URL='postgresql://postgres.<proyecto>:<clave>@<pooler>:5432/postgres?sslmode=require'
#     Use un usuario con BYPASSRLS (las tablas tienen RLS forzado): con otro rol los conteos saldrían en cero.
#     Si la clave tiene caracteres especiales, codifíquelos en la URL (@ = %40, # = %23, ...).
#
# Uso:  bash scripts/respaldo.sh            -> respaldos/AAAA-MM-DD_HHMM-local.dump (+ .conteos.tsv)
#       RESPALDO_ETIQUETA=produccion bash scripts/respaldo.sh
set -euo pipefail
cd "$(dirname "$0")/.."

# pg_dump no respalda un servidor MAS NUEVO que el: Supabase usa PostgreSQL 17; la base local, 16.
if [[ -n "${RESPALDO_DB_URL:-}" ]]; then PG_VERSION="${RESPALDO_PG_VERSION:-17}"; else PG_VERSION="${RESPALDO_PG_VERSION:-16}"; fi
IMG="postgres:${PG_VERSION}-alpine"
mkdir -p respaldos
SELLO="$(date +%Y-%m-%d_%H%M)"

if [[ -n "${RESPALDO_DB_URL:-}" ]]; then
  ETIQUETA="${RESPALDO_ETIQUETA:-remoto}"
  CONEXION=(-e "CONEXION=$RESPALDO_DB_URL")
  DESTINO='"$CONEXION"'
else
  [[ -f .env ]] || { echo "Falta .env (ejecute Iniciar o scripts/generar-env.sh) o defina RESPALDO_DB_URL." >&2; exit 1; }
  valor() { grep -m1 "^$1=" .env | cut -d= -f2- | sed 's/[[:space:]]*#.*$//; s/[[:space:]]*$//; s/\r$//'; }
  ETIQUETA="${RESPALDO_ETIQUETA:-local}"
  CONEXION=(-e "PGHOST=host.docker.internal" -e "PGPORT=$(valor POSTGRES_HOST_PORT)" -e "PGUSER=$(valor POSTGRES_SUPERUSER)"
            -e "PGPASSWORD=$(valor POSTGRES_SUPERUSER_PASSWORD)" -e "PGDATABASE=$(valor POSTGRES_DB)")
  DESTINO=''
fi

BASE="respaldos/${SELLO}-${ETIQUETA}"
ejecutar() { docker run --rm -i --add-host=host.docker.internal:host-gateway "${CONEXION[@]}" -v "$PWD/respaldos:/respaldos" "$IMG" sh -c "$1"; }

# El historial de Flyway puede estar en public (local) o en un esquema propio (Supabase usa tm_flyway).
CONTEOS_SQL="
select n.nspname || '.' || c.relname,
       (xpath('/row/c/text()', query_to_xml(format('select count(*) as c from %I.%I', n.nspname, c.relname), false, true, '')))[1]::text
from pg_class c join pg_namespace n on n.oid = c.relnamespace
where c.relkind = 'r' and (n.nspname in ('portal','catalogo') or c.relname = 'flyway_schema_history')
order by 1;"
consulta() { printf '%s\n' "$1" | ejecutar "psql $DESTINO -X -q -A -t -F '	' -v ON_ERROR_STOP=1"; }

FLYWAY_ESQUEMA="$(consulta "select table_schema from information_schema.tables where table_name = 'flyway_schema_history' order by (table_schema = 'public') limit 1;" | tr -d '\r')"
[[ -n "$FLYWAY_ESQUEMA" ]] || { echo "No se encontró flyway_schema_history: ¿es la base de la plataforma?" >&2; exit 1; }

echo "==> Respaldando ($ETIQUETA) en ${BASE}.dump (historial de Flyway en $FLYWAY_ESQUEMA)"
# Dos archivos: con -t, pg_dump ignora los -n, así que el historial de Flyway va aparte.
ejecutar "pg_dump $DESTINO -Fc --no-owner -n portal -n catalogo -f /respaldos/$(basename "$BASE").dump"
ejecutar "pg_dump $DESTINO -Fc --no-owner -t $FLYWAY_ESQUEMA.flyway_schema_history -f /respaldos/$(basename "$BASE").flyway.dump"
echo "==> Guardando conteos de filas y esquemas de las extensiones"
consulta "$CONTEOS_SQL" > "${BASE}.conteos.tsv"
# Las extensiones van en el esquema del origen (en Supabase, pgcrypto vive en «extensions»): la restauración las replica.
consulta "select e.extname, n.nspname from pg_extension e join pg_namespace n on n.oid = e.extnamespace
          where e.extname in ('pgcrypto','citext','pg_trgm','btree_gist') order by 1;" > "${BASE}.extensiones.tsv"
printf 'flyway\t%s\n' "$FLYWAY_ESQUEMA" >> "${BASE}.extensiones.tsv"
printf 'pg\t%s\n' "$PG_VERSION" >> "${BASE}.extensiones.tsv"

TABLAS=$(wc -l < "${BASE}.conteos.tsv" | tr -d ' ')
FILAS=$(awk -F'\t' '{s+=$2} END {print s+0}' "${BASE}.conteos.tsv")
echo "Listo: ${BASE}.dump  ($(du -h "${BASE}.dump" | cut -f1), $TABLAS tablas, $FILAS filas)"
echo "Comprobar que se puede restaurar:  bash scripts/restaurar.sh ${BASE}.dump"
