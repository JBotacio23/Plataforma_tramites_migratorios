-- V7 (F3): cartera y clientes (HU-001..017, 031, 032).
-- cliente, cliente_cambio, asignacion_historial, delegacion, normalizacion de pasaporte/RUEX, funciones de relacion.
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

-- Fecha de negocio en la zona horaria del pais (America/Panama). Toda regla de "hoy" usa esta funcion.
CREATE FUNCTION portal.fn_hoy() RETURNS date
    LANGUAGE sql STABLE
    AS $$ SELECT (now() AT TIME ZONE 'America/Panama')::date $$;
REVOKE ALL ON FUNCTION portal.fn_hoy() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.fn_hoy() TO ${app_role};

-- ===== cliente =====
CREATE TABLE portal.cliente (
    cliente_id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id          uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    nombres            text NOT NULL CHECK (length(trim(nombres)) > 0),
    apellidos          text NOT NULL CHECK (length(trim(apellidos)) > 0),
    fecha_nacimiento   date CHECK (fecha_nacimiento <= current_date),
    nacionalidad_id    smallint NOT NULL REFERENCES catalogo.nacionalidad (nacionalidad_id),
    pasaporte          text NOT NULL CHECK (length(trim(pasaporte)) > 0),
    -- Normalizado por trigger: upper(solo letras y digitos). Base de la deteccion de identidad duplicada (HU-003).
    pasaporte_norm     text NOT NULL,
    -- RUEX opcional y nunca inventado (D01). Normalizado (mayusculas, sin espacios extremos).
    ruex               text,
    telefono           text,
    email_contacto     citext,
    direccion_pa       text,
    abogado_titular_id uuid NOT NULL,
    estado             text NOT NULL DEFAULT 'ACTIVO' CHECK (estado IN ('ACTIVO', 'ARCHIVADO')),
    archivado_en       timestamptz,
    revision           int NOT NULL DEFAULT 1,
    creado_en          timestamptz NOT NULL DEFAULT now(),
    creado_por         uuid,
    actualizado_en     timestamptz NOT NULL DEFAULT now(),
    UNIQUE (bufete_id, cliente_id),
    CONSTRAINT ux_cliente_identidad UNIQUE (bufete_id, nacionalidad_id, pasaporte_norm),
    -- FK compuesta: imposible un titular de otro bufete (HU-111, caso 3).
    FOREIGN KEY (bufete_id, abogado_titular_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK ((estado = 'ARCHIVADO') = (archivado_en IS NOT NULL))
);
CREATE UNIQUE INDEX ux_cliente_ruex ON portal.cliente (bufete_id, ruex) WHERE ruex IS NOT NULL;
CREATE INDEX ix_cliente_titular ON portal.cliente (bufete_id, abogado_titular_id, estado);
CREATE INDEX ix_cliente_nombre_trgm ON portal.cliente USING gin ((nombres || ' ' || apellidos) gin_trgm_ops);

-- Normaliza pasaporte y RUEX. El pasaporte debe conservar al menos 4 caracteres alfanumericos.
CREATE FUNCTION portal.tg_cliente_normalizar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    NEW.pasaporte_norm := upper(regexp_replace(NEW.pasaporte, '[^A-Za-z0-9]', '', 'g'));
    IF length(NEW.pasaporte_norm) < 4 THEN
        RAISE EXCEPTION 'PASAPORTE_INVALIDO: el pasaporte debe tener al menos 4 caracteres alfanumericos'
            USING ERRCODE = '23514';
    END IF;
    NEW.ruex := NULLIF(upper(btrim(NEW.ruex)), '');
    IF TG_OP = 'UPDATE' THEN
        NEW.actualizado_en := now();
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_cliente_a_normalizar
    BEFORE INSERT OR UPDATE ON portal.cliente
    FOR EACH ROW EXECUTE FUNCTION portal.tg_cliente_normalizar();

-- D01: el titular es un abogado activo con idoneidad vigente al momento de la asignacion.
-- Si el miembro no es visible (otro bufete) no se valida aqui: la FK compuesta lo rechaza (HU-111).
CREATE FUNCTION portal.tg_cliente_titular() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_activo boolean;
    v_hasta  date;
BEGIN
    IF TG_OP = 'UPDATE' AND NEW.abogado_titular_id IS NOT DISTINCT FROM OLD.abogado_titular_id THEN
        RETURN NEW;
    END IF;
    SELECT m.activo, m.idoneidad_vigente_hasta INTO v_activo, v_hasta
      FROM portal.miembro m
     WHERE m.bufete_id = NEW.bufete_id AND m.usuario_id = NEW.abogado_titular_id;
    IF NOT FOUND THEN
        RETURN NEW;
    END IF;
    IF NOT v_activo
       OR NOT EXISTS (SELECT 1 FROM portal.miembro_rol r
                       WHERE r.usuario_id = NEW.abogado_titular_id AND r.rol = 'ABOGADO')
       OR v_hasta IS NULL OR v_hasta < portal.fn_hoy() THEN
        RAISE EXCEPTION 'TITULAR_INVALIDO: el titular debe ser un abogado activo con idoneidad vigente'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_cliente_a_titular
    BEFORE INSERT OR UPDATE OF abogado_titular_id ON portal.cliente
    FOR EACH ROW EXECUTE FUNCTION portal.tg_cliente_titular();

-- ===== cliente_cambio: solo NOMBRES de campos (minimizacion), append-only =====
CREATE TABLE portal.cliente_cambio (
    cambio_id  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id  uuid NOT NULL,
    cliente_id uuid NOT NULL,
    actor_id   uuid NOT NULL,
    campos     text[] NOT NULL CHECK (cardinality(campos) > 0),
    creado_en  timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (bufete_id, cliente_id) REFERENCES portal.cliente (bufete_id, cliente_id),
    FOREIGN KEY (bufete_id, actor_id) REFERENCES portal.miembro (bufete_id, usuario_id)
);
CREATE INDEX ix_cliente_cambio ON portal.cliente_cambio (bufete_id, cliente_id, creado_en);
CREATE TRIGGER tg_cliente_cambio_append_only
    BEFORE UPDATE OR DELETE ON portal.cliente_cambio
    FOR EACH ROW EXECUTE FUNCTION portal.tg_append_only();

-- ===== asignacion_historial: traza append-only (nunca una tercera fuente de verdad, plan 4.1.3) =====
CREATE TABLE portal.asignacion_historial (
    asignacion_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id     uuid NOT NULL,
    tipo          text NOT NULL CHECK (tipo IN ('TITULAR', 'RESPONSABLE', 'REVISOR')),
    cliente_id    uuid,
    expediente_id uuid,
    actor_id      uuid NOT NULL,
    anterior_id   uuid,
    nuevo_id      uuid NOT NULL,
    motivo        text NOT NULL CHECK (length(trim(motivo)) > 0),
    creado_en     timestamptz NOT NULL DEFAULT now(),
    CHECK ((tipo = 'TITULAR' AND cliente_id IS NOT NULL AND expediente_id IS NULL)
        OR (tipo <> 'TITULAR' AND expediente_id IS NOT NULL AND cliente_id IS NULL)),
    FOREIGN KEY (bufete_id, cliente_id) REFERENCES portal.cliente (bufete_id, cliente_id),
    FOREIGN KEY (bufete_id, actor_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, anterior_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, nuevo_id) REFERENCES portal.miembro (bufete_id, usuario_id)
);
CREATE INDEX ix_asignacion_cliente ON portal.asignacion_historial (bufete_id, cliente_id, creado_en);
CREATE INDEX ix_asignacion_expediente ON portal.asignacion_historial (bufete_id, expediente_id, creado_en);
CREATE TRIGGER tg_asignacion_append_only
    BEFORE UPDATE OR DELETE ON portal.asignacion_historial
    FOR EACH ROW EXECUTE FUNCTION portal.tg_append_only();

-- Todo cambio de titular deja traza en la MISMA transaccion (HU-010..012). El servicio fija el motivo con
-- set_config('app.motivo', ..., true); sin motivo un cambio de titular se rechaza.
CREATE FUNCTION portal.tg_cliente_historial() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_motivo text := NULLIF(btrim(current_setting('app.motivo', true)), '');
    v_actor  uuid := COALESCE(portal.ctx_usuario(), NEW.creado_por, NEW.abogado_titular_id);
BEGIN
    IF TG_OP = 'INSERT' THEN
        INSERT INTO portal.asignacion_historial (bufete_id, tipo, cliente_id, actor_id, anterior_id, nuevo_id, motivo)
        VALUES (NEW.bufete_id, 'TITULAR', NEW.cliente_id, v_actor, NULL, NEW.abogado_titular_id,
                COALESCE(v_motivo, 'Alta del cliente'));
    ELSIF NEW.abogado_titular_id IS DISTINCT FROM OLD.abogado_titular_id THEN
        IF v_motivo IS NULL THEN
            RAISE EXCEPTION 'ASIGNACION_SIN_MOTIVO: todo cambio de titular exige un motivo' USING ERRCODE = '23514';
        END IF;
        INSERT INTO portal.asignacion_historial (bufete_id, tipo, cliente_id, actor_id, anterior_id, nuevo_id, motivo)
        VALUES (NEW.bufete_id, 'TITULAR', NEW.cliente_id, v_actor, OLD.abogado_titular_id, NEW.abogado_titular_id,
                v_motivo);
    END IF;
    RETURN NULL;
END
$$;
CREATE TRIGGER tg_cliente_a_historial
    AFTER INSERT OR UPDATE OF abogado_titular_id ON portal.cliente
    FOR EACH ROW EXECUTE FUNCTION portal.tg_cliente_historial();

-- ===== delegacion =====
CREATE TABLE portal.delegacion (
    delegacion_id     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id         uuid NOT NULL,
    asistente_id      uuid NOT NULL,
    cliente_id        uuid NOT NULL,
    -- NULL = todo el cliente; informado = solo ese caso (spec 8.6). FK a expediente en V10.
    expediente_id     uuid,
    -- Si la delegacion incluye correccion de datos del cliente (matriz fila 7, asistente condicionado).
    permite_edicion   boolean NOT NULL DEFAULT false,
    otorgada_por      uuid NOT NULL,
    desde             timestamptz NOT NULL DEFAULT now(),
    hasta             timestamptz,
    revocada_en       timestamptz,
    revocada_por      uuid,
    motivo_revocacion text,
    UNIQUE (bufete_id, delegacion_id),
    FOREIGN KEY (bufete_id, asistente_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, cliente_id) REFERENCES portal.cliente (bufete_id, cliente_id),
    FOREIGN KEY (bufete_id, otorgada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, revocada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK ((revocada_en IS NULL) = (revocada_por IS NULL)),
    CHECK (hasta IS NULL OR hasta > desde)
);
CREATE UNIQUE INDEX ux_delegacion_vigente ON portal.delegacion
    (bufete_id, asistente_id, cliente_id, COALESCE(expediente_id, '00000000-0000-0000-0000-000000000000'::uuid))
    WHERE revocada_en IS NULL;
CREATE INDEX ix_delegacion_asistente ON portal.delegacion (bufete_id, asistente_id) WHERE revocada_en IS NULL;
CREATE INDEX ix_delegacion_cliente ON portal.delegacion (bufete_id, cliente_id);

-- El asistente debe ser miembro activo con rol ASISTENTE; el otorgante, titular del cliente (V10 anade el
-- responsable del expediente para delegaciones por caso).
CREATE FUNCTION portal.tg_delegacion_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_activo boolean;
    v_titular uuid;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF OLD.revocada_en IS NOT NULL THEN
            RAISE EXCEPTION 'DELEGACION_INVALIDA: una delegacion revocada no se modifica' USING ERRCODE = '23514';
        END IF;
        IF (NEW.asistente_id, NEW.cliente_id, NEW.expediente_id, NEW.otorgada_por, NEW.desde, NEW.hasta,
            NEW.permite_edicion)
           IS DISTINCT FROM (OLD.asistente_id, OLD.cliente_id, OLD.expediente_id, OLD.otorgada_por, OLD.desde,
                             OLD.hasta, OLD.permite_edicion) THEN
            RAISE EXCEPTION 'DELEGACION_INVALIDA: solo se puede revocar una delegacion' USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    SELECT m.activo INTO v_activo FROM portal.miembro m
     WHERE m.bufete_id = NEW.bufete_id AND m.usuario_id = NEW.asistente_id;
    IF FOUND AND (NOT v_activo OR NOT EXISTS (SELECT 1 FROM portal.miembro_rol r
                                              WHERE r.usuario_id = NEW.asistente_id AND r.rol = 'ASISTENTE')) THEN
        RAISE EXCEPTION 'DELEGACION_INVALIDA: solo se delega a un asistente activo del bufete' USING ERRCODE = '23514';
    END IF;
    SELECT c.abogado_titular_id INTO v_titular FROM portal.cliente c
     WHERE c.bufete_id = NEW.bufete_id AND c.cliente_id = NEW.cliente_id;
    IF FOUND AND NEW.otorgada_por IS DISTINCT FROM v_titular THEN
        RAISE EXCEPTION 'DELEGACION_INVALIDA: solo el titular del cliente puede delegarlo' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_delegacion_a_validar
    BEFORE INSERT OR UPDATE ON portal.delegacion
    FOR EACH ROW EXECUTE FUNCTION portal.tg_delegacion_validar();

-- ===== Relacion de acceso (PLANIFICACION 5.2), version base: titular y delegacion de todo el cliente =====
-- Devuelve el nivel de relacion del USUARIO DE LA SESION con el cliente (o NULL si no tiene ninguna).
-- Se evalua con los privilegios de quien consulta (RLS por bufete aplica). V10 la completa con los expedientes.
CREATE FUNCTION portal.fn_nivel_cliente(p_cliente uuid) RETURNS text
    LANGUAGE sql STABLE
    AS $$
    SELECT CASE
             WHEN c.abogado_titular_id = portal.ctx_usuario() THEN 'TITULAR'
             WHEN EXISTS (SELECT 1 FROM portal.delegacion d
                           WHERE d.bufete_id = c.bufete_id AND d.cliente_id = c.cliente_id
                             AND d.asistente_id = portal.ctx_usuario() AND d.expediente_id IS NULL
                             AND d.revocada_en IS NULL AND d.desde <= now() AND (d.hasta IS NULL OR d.hasta > now()))
                  THEN 'DELEGADO'
             ELSE NULL
           END
      FROM portal.cliente c
     WHERE c.cliente_id = p_cliente AND c.bufete_id = portal.ctx_bufete()
$$;

CREATE FUNCTION portal.fn_acceso_cliente(p_cliente uuid) RETURNS boolean
    LANGUAGE sql STABLE
    AS $$ SELECT COALESCE(portal.fn_nivel_cliente(p_cliente) IS NOT NULL, false) $$;

REVOKE ALL ON FUNCTION portal.fn_nivel_cliente(uuid), portal.fn_acceso_cliente(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.fn_nivel_cliente(uuid), portal.fn_acceso_cliente(uuid) TO ${app_role};

-- ===== RLS =====
SELECT portal.habilitar_rls('portal.cliente'::regclass);
SELECT portal.habilitar_rls('portal.cliente_cambio'::regclass);
SELECT portal.habilitar_rls('portal.asignacion_historial'::regclass);
SELECT portal.habilitar_rls('portal.delegacion'::regclass);
SELECT portal.permitir_owner('portal.cliente'::regclass);
SELECT portal.permitir_owner('portal.cliente_cambio'::regclass);
SELECT portal.permitir_owner('portal.asignacion_historial'::regclass);
SELECT portal.permitir_owner('portal.delegacion'::regclass);

-- ===== Privilegios minimos: sin DELETE; historiales sin UPDATE =====
GRANT SELECT, INSERT, UPDATE ON portal.cliente TO ${app_role};
GRANT SELECT, INSERT ON portal.cliente_cambio TO ${app_role};
GRANT SELECT, INSERT ON portal.asignacion_historial TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.delegacion TO ${app_role};
