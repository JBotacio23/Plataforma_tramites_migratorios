#!/usr/bin/env bash
# Se ejecuta UNA vez al inicializar el volumen (docker-entrypoint-initdb.d), como superusuario.
# Crea los roles de la plataforma. Las contrasenias llegan por variables de entorno (nunca versionadas).
#   tm_owner : duenio de la BD y de los esquemas; lo usa SOLO Flyway.
#   tm_app   : rol de la aplicacion. LOGIN NOSUPERUSER NOBYPASSRLS, no duenio => RLS le aplica siempre.
set -euo pipefail

: "${POSTGRES_OWNER_PASSWORD:?falta POSTGRES_OWNER_PASSWORD}"
: "${POSTGRES_APP_PASSWORD:?falta POSTGRES_APP_PASSWORD}"
OWNER_USER="${POSTGRES_OWNER_USER:-tm_owner}"
APP_USER="${POSTGRES_APP_USER:-tm_app}"

psql -v ON_ERROR_STOP=1 \
     -v owner_user="$OWNER_USER" -v owner_pw="$POSTGRES_OWNER_PASSWORD" \
     -v app_user="$APP_USER"     -v app_pw="$POSTGRES_APP_PASSWORD" \
     -v dbname="$POSTGRES_DB" \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'EOSQL'
CREATE ROLE :"owner_user" LOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE PASSWORD :'owner_pw';
CREATE ROLE :"app_user"   LOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE NOREPLICATION PASSWORD :'app_pw';

ALTER DATABASE :"dbname" OWNER TO :"owner_user";

-- Nadie hereda privilegios por PUBLIC; la app solo se conecta y usa lo que cada migracion le conceda.
REVOKE ALL ON DATABASE :"dbname" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"dbname" TO :"app_user";
GRANT CONNECT, TEMPORARY ON DATABASE :"dbname" TO :"owner_user";

REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT ALL ON SCHEMA public TO :"owner_user";
GRANT USAGE ON SCHEMA public TO :"app_user";

-- Los objetos que cree tm_owner no son accesibles para PUBLIC; tm_app solo con GRANT explicito.
ALTER DEFAULT PRIVILEGES FOR ROLE :"owner_user" REVOKE ALL ON TABLES FROM PUBLIC;
ALTER DEFAULT PRIVILEGES FOR ROLE :"owner_user" REVOKE ALL ON SEQUENCES FROM PUBLIC;
ALTER DEFAULT PRIVILEGES FOR ROLE :"owner_user" REVOKE ALL ON FUNCTIONS FROM PUBLIC;
EOSQL
echo "Roles creados: $OWNER_USER (owner), $APP_USER (app)."
