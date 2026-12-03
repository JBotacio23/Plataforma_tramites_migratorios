-- V4 (F2): organizacion (bufete, personal, roles, invitaciones, cuentas del proveedor) y reglas de roles en BD.
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

CREATE TABLE portal.bufete (
    bufete_id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    razon_social                text NOT NULL CHECK (length(trim(razon_social)) > 0),
    contacto_nombre             text,
    contacto_email              citext,
    contacto_telefono           text,
    modo                        text NOT NULL DEFAULT 'PRODUCCION' CHECK (modo IN ('PRODUCCION', 'DEMOSTRACION')),
    umbral_alerta_dias          smallint NOT NULL DEFAULT 7 CHECK (umbral_alerta_dias BETWEEN 1 AND 90),
    plazo_derechos_dias_habiles smallint NOT NULL DEFAULT 10 CHECK (plazo_derechos_dias_habiles BETWEEN 1 AND 60),
    activo                      boolean NOT NULL DEFAULT true,
    revision                    int NOT NULL DEFAULT 1,
    creado_en                   timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE portal.miembro (
    usuario_id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id                uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    email                    citext NOT NULL UNIQUE,
    nombre_completo          text NOT NULL CHECK (length(trim(nombre_completo)) > 0),
    -- Argon2id con sal embebida ($argon2id$...). Nunca texto plano.
    password_hash            text NOT NULL,
    activo                   boolean NOT NULL DEFAULT true,
    -- La idoneidad profesional se acredita por su fuente (spec 5.3); la licencia/administracion no la crean.
    idoneidad_ref            text,
    idoneidad_vigente_hasta  date,
    mfa_activo               boolean NOT NULL DEFAULT false,
    mfa_secreto_cifrado      bytea,
    intentos_fallidos        smallint NOT NULL DEFAULT 0,
    bloqueado_hasta          timestamptz,
    ultimo_acceso            timestamptz,
    revision                 int NOT NULL DEFAULT 1,
    creado_en                timestamptz NOT NULL DEFAULT now(),
    UNIQUE (bufete_id, usuario_id),
    CHECK ((idoneidad_ref IS NULL) = (idoneidad_vigente_hasta IS NULL))
);

CREATE TABLE portal.miembro_rol (
    usuario_id uuid NOT NULL,
    bufete_id  uuid NOT NULL,
    rol        text NOT NULL CHECK (rol IN ('ADMINISTRADOR', 'ABOGADO', 'REVISOR', 'ASISTENTE', 'AUDITOR')),
    PRIMARY KEY (usuario_id, rol),
    -- FK compuesta: imposible asignar un rol a un usuario de otro bufete (HU-111).
    FOREIGN KEY (bufete_id, usuario_id) REFERENCES portal.miembro (bufete_id, usuario_id)
);
CREATE INDEX ix_miembro_rol_bufete ON portal.miembro_rol (bufete_id, rol);

CREATE TABLE portal.invitacion (
    invitacion_id        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id            uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    email                citext NOT NULL,
    roles                text[] NOT NULL
                         CHECK (cardinality(roles) > 0
                                AND roles <@ ARRAY['ADMINISTRADOR', 'ABOGADO', 'REVISOR', 'ASISTENTE', 'AUDITOR']::text[]),
    -- SHA-256 del token; el token se muestra UNA sola vez al administrador y no se guarda.
    token_hash           bytea NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
    estado               text NOT NULL DEFAULT 'PENDIENTE'
                         CHECK (estado IN ('PENDIENTE', 'ACEPTADA', 'CADUCADA', 'REVOCADA')),
    creada_en            timestamptz NOT NULL DEFAULT now(),
    expira_en            timestamptz NOT NULL,
    creada_por           uuid,
    creada_por_proveedor uuid,
    aceptada_en          timestamptz,
    usuario_id           uuid,
    UNIQUE (bufete_id, invitacion_id),
    FOREIGN KEY (bufete_id, creada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, usuario_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK (expira_en <= creada_en + interval '7 days'),
    CHECK (creada_por IS NOT NULL OR creada_por_proveedor IS NOT NULL)
);
-- Una sola invitacion pendiente por correo y bufete.
CREATE UNIQUE INDEX ux_invitacion_pendiente ON portal.invitacion (bufete_id, email) WHERE estado = 'PENDIENTE';

-- Cuentas del proveedor: sin bufete_id (ve 0 filas de tablas del bufete; G-31).
CREATE TABLE portal.proveedor_usuario (
    proveedor_id        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email               citext NOT NULL UNIQUE,
    nombre              text NOT NULL,
    password_hash       text NOT NULL,
    activo              boolean NOT NULL DEFAULT true,
    mfa_activo          boolean NOT NULL DEFAULT false,
    mfa_secreto_cifrado bytea,
    intentos_fallidos   smallint NOT NULL DEFAULT 0,
    bloqueado_hasta     timestamptz,
    ultimo_acceso       timestamptz,
    creado_en           timestamptz NOT NULL DEFAULT now()
);

-- ===== Reglas de roles en BD (HU-160, HU-159) =====
-- Validan el conjunto FINAL de roles al confirmar la transaccion (DEFERRABLE INITIALLY DEFERRED), de modo que
-- reemplazar roles (borrar + insertar) no depende del orden de las sentencias.
CREATE FUNCTION portal.tg_validar_roles() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
DECLARE
    v_usuario uuid := COALESCE(NEW.usuario_id, OLD.usuario_id);
    v_roles   text[];
BEGIN
    SELECT array_agg(rol) INTO v_roles FROM portal.miembro_rol WHERE usuario_id = v_usuario;
    IF v_roles IS NULL THEN
        RETURN NULL;
    END IF;
    IF ('ASISTENTE' = ANY (v_roles) OR 'AUDITOR' = ANY (v_roles)) AND cardinality(v_roles) > 1 THEN
        RAISE EXCEPTION 'ROLES_INVALIDOS: ASISTENTE y AUDITOR son roles exclusivos' USING ERRCODE = '23514';
    END IF;
    IF 'REVISOR' = ANY (v_roles) AND NOT ('ABOGADO' = ANY (v_roles)) THEN
        RAISE EXCEPTION 'ROLES_INVALIDOS: REVISOR exige tambien ABOGADO' USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END
$$;

CREATE CONSTRAINT TRIGGER tg_miembro_rol_validar
    AFTER INSERT OR UPDATE OR DELETE ON portal.miembro_rol
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION portal.tg_validar_roles();

-- Nunca se elimina ni desactiva al ultimo administrador activo del bufete.
CREATE FUNCTION portal.tg_ultimo_admin() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
DECLARE
    v_bufete uuid;
BEGIN
    IF TG_TABLE_NAME = 'miembro_rol' THEN
        IF OLD.rol <> 'ADMINISTRADOR' THEN
            RETURN NULL;
        END IF;
        IF TG_OP = 'UPDATE' THEN
            IF NEW.rol = 'ADMINISTRADOR' THEN
                RETURN NULL;
            END IF;
        END IF;
        v_bufete := OLD.bufete_id;
    ELSE
        IF NOT (OLD.activo AND NOT NEW.activo) THEN
            RETURN NULL;
        END IF;
        -- Solo importa si el miembro desactivado era administrador.
        IF NOT EXISTS (SELECT 1 FROM portal.miembro_rol r
                        WHERE r.usuario_id = NEW.usuario_id AND r.rol = 'ADMINISTRADOR') THEN
            RETURN NULL;
        END IF;
        v_bufete := NEW.bufete_id;
    END IF;
    IF NOT EXISTS (SELECT 1
                     FROM portal.miembro m
                     JOIN portal.miembro_rol r ON r.usuario_id = m.usuario_id
                    WHERE m.bufete_id = v_bufete AND m.activo AND r.rol = 'ADMINISTRADOR') THEN
        RAISE EXCEPTION 'ULTIMO_ADMINISTRADOR: el bufete debe conservar al menos un administrador activo'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END
$$;

CREATE CONSTRAINT TRIGGER tg_miembro_rol_ultimo_admin
    AFTER UPDATE OR DELETE ON portal.miembro_rol
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION portal.tg_ultimo_admin();

CREATE CONSTRAINT TRIGGER tg_miembro_ultimo_admin
    AFTER UPDATE OF activo ON portal.miembro
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION portal.tg_ultimo_admin();

-- ===== RLS =====
SELECT portal.habilitar_rls('portal.bufete'::regclass);
SELECT portal.habilitar_rls('portal.miembro'::regclass);
SELECT portal.habilitar_rls('portal.miembro_rol'::regclass);
SELECT portal.habilitar_rls('portal.invitacion'::regclass);
SELECT portal.permitir_owner('portal.bufete'::regclass);
SELECT portal.permitir_owner('portal.miembro'::regclass);
SELECT portal.permitir_owner('portal.miembro_rol'::regclass);
SELECT portal.permitir_owner('portal.invitacion'::regclass);

-- proveedor_usuario no pertenece a un bufete: solo el proveedor (contexto app.rol = PROVEEDOR) la gestiona.
ALTER TABLE portal.proveedor_usuario ENABLE ROW LEVEL SECURITY;
ALTER TABLE portal.proveedor_usuario FORCE ROW LEVEL SECURITY;
CREATE POLICY p_proveedor ON portal.proveedor_usuario
    USING (portal.ctx_es_proveedor()) WITH CHECK (portal.ctx_es_proveedor());
SELECT portal.permitir_owner('portal.proveedor_usuario'::regclass);

-- Vista de columnas minimas para la consola del proveedor (solo devuelve filas con contexto de proveedor).
CREATE VIEW portal.v_bufete_proveedor AS
    SELECT bufete_id, razon_social, modo, activo
      FROM portal.bufete
     WHERE portal.ctx_es_proveedor();

-- Alta de un bufete contratante: solo con contexto de proveedor (LIC-10, HU-157).
CREATE FUNCTION portal.fn_crear_bufete(p_razon_social text, p_contacto_nombre text, p_contacto_email citext,
                                       p_contacto_telefono text, p_modo text) RETURNS uuid
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
DECLARE
    v_id uuid;
BEGIN
    IF NOT portal.ctx_es_proveedor() THEN
        RAISE EXCEPTION 'PROHIBIDO: solo el proveedor puede registrar bufetes' USING ERRCODE = '42501';
    END IF;
    INSERT INTO portal.bufete (razon_social, contacto_nombre, contacto_email, contacto_telefono, modo)
    VALUES (p_razon_social, p_contacto_nombre, p_contacto_email, p_contacto_telefono, p_modo)
    RETURNING bufete_id INTO v_id;
    RETURN v_id;
END
$$;
REVOKE ALL ON FUNCTION portal.fn_crear_bufete(text, text, citext, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.fn_crear_bufete(text, text, citext, text, text) TO ${app_role};

-- ===== Privilegios minimos (cada migracion concede lo suyo) =====
GRANT SELECT, UPDATE ON portal.bufete TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.miembro TO ${app_role};
-- DELETE en miembro_rol: el cambio de roles reemplaza el conjunto; cada cambio queda en auditoria.
GRANT SELECT, INSERT, DELETE ON portal.miembro_rol TO ${app_role};
GRANT SELECT, INSERT, UPDATE, DELETE ON portal.invitacion TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.proveedor_usuario TO ${app_role};
GRANT SELECT ON portal.v_bufete_proveedor TO ${app_role};
