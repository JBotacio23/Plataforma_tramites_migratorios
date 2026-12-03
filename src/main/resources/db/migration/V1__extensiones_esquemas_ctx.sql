-- V1 (F0): esquemas, extensiones, funciones de contexto y plantilla RLS.
-- Los ROLES (tm_owner, tm_app) los crea docker/postgres/00-roles.sh; aqui solo se conceden privilegios minimos.
-- ${app_role} = rol de la aplicacion (placeholder de Flyway, por defecto tm_app).

CREATE SCHEMA portal;
CREATE SCHEMA catalogo;

CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS citext;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- Uso de esquemas: la aplicacion NO es duenia ni puede crear objetos.
REVOKE ALL ON SCHEMA portal, catalogo FROM PUBLIC;
GRANT USAGE ON SCHEMA portal, catalogo TO ${app_role};

-- Funciones de contexto transaccional. STABLE, sin SECURITY DEFINER.
-- Sin contexto (variable no definida o vacia) devuelven NULL/false => las politicas RLS no devuelven filas.
CREATE FUNCTION portal.ctx_bufete() RETURNS uuid
    LANGUAGE sql STABLE
    AS $$ SELECT NULLIF(current_setting('app.bufete_id', true), '')::uuid $$;

CREATE FUNCTION portal.ctx_usuario() RETURNS uuid
    LANGUAGE sql STABLE
    AS $$ SELECT NULLIF(current_setting('app.usuario_id', true), '')::uuid $$;

CREATE FUNCTION portal.ctx_es_proveedor() RETURNS boolean
    LANGUAGE sql STABLE
    AS $$ SELECT COALESCE(current_setting('app.rol', true), '') = 'PROVEEDOR' $$;

-- Las politicas RLS evaluan estas funciones con los privilegios de quien consulta (tm_app).
GRANT EXECUTE ON FUNCTION portal.ctx_bufete(), portal.ctx_usuario(), portal.ctx_es_proveedor()
    TO ${app_role};

-- Plantilla: habilita y FUERZA RLS en una tabla con columna bufete_id y crea la politica p_tenant.
-- Se invoca (solo el duenio) al final de la migracion que crea cada tabla con bufete_id.
CREATE FUNCTION portal.habilitar_rls(p_tabla regclass) RETURNS void
    LANGUAGE plpgsql
    AS $$
BEGIN
    EXECUTE format('ALTER TABLE %s ENABLE ROW LEVEL SECURITY', p_tabla);
    EXECUTE format('ALTER TABLE %s FORCE ROW LEVEL SECURITY', p_tabla);
    EXECUTE format('DROP POLICY IF EXISTS p_tenant ON %s', p_tabla);
    EXECUTE format(
        'CREATE POLICY p_tenant ON %s USING (bufete_id = portal.ctx_bufete()) WITH CHECK (bufete_id = portal.ctx_bufete())',
        p_tabla);
END
$$;

REVOKE ALL ON FUNCTION portal.habilitar_rls(regclass) FROM PUBLIC;
