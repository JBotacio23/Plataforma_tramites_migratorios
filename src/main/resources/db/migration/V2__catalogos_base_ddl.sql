-- V2 (F2): catalogos base del proveedor (esquema catalogo). Sin bufete_id: lectura para todos, escritura solo del proveedor.
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

-- Politica auxiliar: el DUENIO (quien ejecuta migraciones y funciones SECURITY DEFINER) opera con RLS FORCE.
-- No amplia a tm_app: la politica es TO <rol que ejecuta la migracion>.
CREATE FUNCTION portal.permitir_owner(p_tabla regclass) RETURNS void
    LANGUAGE plpgsql
    AS $$
BEGIN
    EXECUTE format('DROP POLICY IF EXISTS p_owner ON %s', p_tabla);
    EXECUTE format('CREATE POLICY p_owner ON %s TO %I USING (true) WITH CHECK (true)', p_tabla, current_user);
END
$$;
REVOKE ALL ON FUNCTION portal.permitir_owner(regclass) FROM PUBLIC;

CREATE TABLE catalogo.nacionalidad (
    nacionalidad_id smallint PRIMARY KEY,
    iso3            char(3)  NOT NULL UNIQUE,
    nombre          text     NOT NULL
);

CREATE TABLE catalogo.tipo_documento (
    tipo_documento_id smallint PRIMARY KEY,
    codigo            text     NOT NULL UNIQUE,
    nombre            text     NOT NULL,
    exige_vigencia    boolean  NOT NULL DEFAULT false,
    vigencia_meses    smallint CHECK (vigencia_meses > 0),
    a_validar         boolean  NOT NULL DEFAULT true
);

CREATE TABLE catalogo.entidad_externa (
    codigo      text PRIMARY KEY CHECK (codigo IN ('TE', 'CSS', 'RP')),
    nombre      text NOT NULL,
    descripcion text
);

CREATE TABLE catalogo.integracion_config (
    entidad_codigo    text PRIMARY KEY REFERENCES catalogo.entidad_externa (codigo),
    modo              text     NOT NULL DEFAULT 'SIN_CONEXION' CHECK (modo IN ('SIN_CONEXION', 'SIMULADO', 'REAL')),
    vigencia_dias     smallint NOT NULL DEFAULT 30 CHECK (vigencia_dias > 0),
    timeout_ms        int      NOT NULL DEFAULT 8000 CHECK (timeout_ms > 0),
    max_intentos      smallint NOT NULL DEFAULT 3 CHECK (max_intentos BETWEEN 1 AND 5),
    limite_por_minuto int      NOT NULL DEFAULT 30 CHECK (limite_por_minuto > 0),
    -- NOMBRE de la variable de entorno que contiene el secreto; nunca el secreto (HU-090).
    secreto_ref       text,
    actualizado_por   uuid
);

CREATE TABLE catalogo.aviso_privacidad (
    aviso_id      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    version       text NOT NULL UNIQUE,
    texto         text NOT NULL,
    hash_sha256   bytea NOT NULL CHECK (octet_length(hash_sha256) = 32),
    vigente_desde date NOT NULL,
    vigente_hasta date,
    CHECK (vigente_hasta IS NULL OR vigente_hasta >= vigente_desde)
);

CREATE TABLE catalogo.plan_licencia (
    plan_id          smallint PRIMARY KEY,
    codigo           text NOT NULL UNIQUE,
    nombre           text NOT NULL,
    descripcion      text,
    max_miembros     int CHECK (max_miembros > 0),
    politica_vencida text NOT NULL DEFAULT 'SOLO_LECTURA'
                     CHECK (politica_vencida IN ('SOLO_LECTURA', 'GRACIA_N_DIAS', 'BLOQUEO_TOTAL')),
    gracia_dias      smallint CHECK (gracia_dias >= 0),
    activo           boolean NOT NULL DEFAULT true,
    CHECK (politica_vencida <> 'GRACIA_N_DIAS' OR gracia_dias IS NOT NULL)
);

-- RLS: lectura abierta; escritura solo con contexto de proveedor (app.rol = 'PROVEEDOR'). tm_app: SELECT, INSERT, UPDATE.
DO $rls$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['nacionalidad', 'tipo_documento', 'entidad_externa', 'integracion_config',
                             'aviso_privacidad', 'plan_licencia'] LOOP
        EXECUTE format('ALTER TABLE catalogo.%I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE catalogo.%I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY p_lectura ON catalogo.%I FOR SELECT USING (true)', t);
        EXECUTE format('CREATE POLICY p_proveedor_ins ON catalogo.%I FOR INSERT WITH CHECK (portal.ctx_es_proveedor())', t);
        EXECUTE format('CREATE POLICY p_proveedor_upd ON catalogo.%I FOR UPDATE USING (portal.ctx_es_proveedor()) WITH CHECK (portal.ctx_es_proveedor())', t);
        PERFORM portal.permitir_owner(format('catalogo.%I', t)::regclass);
        EXECUTE format('GRANT SELECT, INSERT, UPDATE ON catalogo.%I TO ${app_role}', t);
    END LOOP;
END
$rls$;
