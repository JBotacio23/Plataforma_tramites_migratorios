-- V10 (F4): expedientes, versiones, preparadores, hitos, requisitos del expediente, secuencia EXP-AAAA-NNNNNN,
-- triggers de independencia y de historial, relacion de acceso completa y dias habiles (HU-018..028, 031, 056).
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

-- ===== Secuencia por bufete y anio (gap-free por transaccion; fila bloqueada al incrementar) =====
CREATE TABLE portal.expediente_secuencia (
    bufete_id uuid     NOT NULL REFERENCES portal.bufete (bufete_id),
    anio      smallint NOT NULL,
    ultimo    int      NOT NULL DEFAULT 0 CHECK (ultimo >= 0),
    PRIMARY KEY (bufete_id, anio)
);

CREATE FUNCTION portal.fn_siguiente_codigo_expediente() RETURNS text
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_anio int := extract(year FROM (now() AT TIME ZONE 'America/Panama'))::int;
    v_n    int;
BEGIN
    INSERT INTO portal.expediente_secuencia (bufete_id, anio, ultimo)
    VALUES (portal.ctx_bufete(), v_anio, 1)
    ON CONFLICT (bufete_id, anio) DO UPDATE SET ultimo = portal.expediente_secuencia.ultimo + 1
    RETURNING ultimo INTO v_n;
    RETURN 'EXP-' || v_anio || '-' || lpad(v_n::text, 6, '0');
END
$$;

-- ===== expediente =====
CREATE TABLE portal.expediente (
    expediente_id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id             uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    cliente_id            uuid NOT NULL,
    codigo                text NOT NULL,
    modalidad_id          smallint NOT NULL REFERENCES catalogo.modalidad (modalidad_id),
    -- Fijada al abrir el expediente: publicar otra version NO la altera (HU-056).
    formulario_version_id uuid NOT NULL REFERENCES catalogo.formulario_version (formulario_version_id),
    responsable_id        uuid NOT NULL,
    revisor_id            uuid,
    version_actual_id     uuid,
    -- fase interna y seguimiento externo son atributos SEPARADOS; no existe "Rechazado" (plan 4.5).
    fase                  text NOT NULL DEFAULT 'BORRADOR'
                          CHECK (fase IN ('BORRADOR', 'EN_REVISION_INTERNA', 'REQUIERE_SUBSANACION', 'LISTO_PARA_PRESENTAR')),
    seguimiento           text NOT NULL DEFAULT 'NO_PRESENTADO'
                          CHECK (seguimiento IN ('NO_PRESENTADO', 'PRESENTADO', 'EN_TRAMITE', 'RESUELTO_FAVORABLE',
                                                 'RESUELTO_DESFAVORABLE', 'CERRADO')),
    vence_en              date,
    vence_motivo          text,
    es_demostracion       boolean NOT NULL DEFAULT false,
    cerrado_en            timestamptz,
    revision              int NOT NULL DEFAULT 1,
    creado_en             timestamptz NOT NULL DEFAULT now(),
    creado_por            uuid,
    UNIQUE (bufete_id, expediente_id),
    UNIQUE (bufete_id, codigo),
    FOREIGN KEY (bufete_id, cliente_id) REFERENCES portal.cliente (bufete_id, cliente_id),
    FOREIGN KEY (bufete_id, responsable_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, revisor_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK (revisor_id IS DISTINCT FROM responsable_id),
    -- No se salta de borrador a presentado (HU-104).
    CHECK (seguimiento = 'NO_PRESENTADO' OR fase = 'LISTO_PARA_PRESENTAR'),
    CHECK ((vence_en IS NULL) = (vence_motivo IS NULL)),
    CHECK (vence_motivo IS NULL OR length(trim(vence_motivo)) > 0),
    CHECK ((seguimiento = 'CERRADO') = (cerrado_en IS NOT NULL))
);
CREATE INDEX ix_expediente_responsable ON portal.expediente (bufete_id, responsable_id, fase);
CREATE INDEX ix_expediente_vence ON portal.expediente (bufete_id, vence_en) WHERE cerrado_en IS NULL;
CREATE INDEX ix_expediente_cliente ON portal.expediente (bufete_id, cliente_id);
CREATE INDEX ix_expediente_seguimiento ON portal.expediente (bufete_id, seguimiento);
CREATE INDEX ix_expediente_revisor ON portal.expediente (bufete_id, revisor_id) WHERE revisor_id IS NOT NULL;

-- ===== expediente_version =====
CREATE TABLE portal.expediente_version (
    version_id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id              uuid NOT NULL,
    expediente_id          uuid NOT NULL,
    numero                 int  NOT NULL CHECK (numero > 0),
    estado                 text NOT NULL DEFAULT 'BORRADOR'
                           CHECK (estado IN ('BORRADOR', 'REMITIDA', 'APROBADA', 'OBSERVADA', 'SUPERADA')),
    origen_version_id      uuid,
    datos                  jsonb NOT NULL DEFAULT '{}'::jsonb,
    -- D07: se incrementa al editar parametros de una verificacion.
    datos_revision         int NOT NULL DEFAULT 1,
    remitida_en            timestamptz,
    remitida_por           uuid,
    -- SHA-256 de los datos canonicos + hashes de adjuntos: congela el contenido (HU-092).
    contenido_hash         bytea,
    aprobada_en            timestamptz,
    aprobada_por           uuid,
    aprobacion_demostracion boolean NOT NULL DEFAULT false,
    revision               int NOT NULL DEFAULT 1,
    creado_en              timestamptz NOT NULL DEFAULT now(),
    UNIQUE (expediente_id, numero),
    UNIQUE (bufete_id, version_id),
    FOREIGN KEY (bufete_id, expediente_id) REFERENCES portal.expediente (bufete_id, expediente_id),
    FOREIGN KEY (bufete_id, origen_version_id) REFERENCES portal.expediente_version (bufete_id, version_id),
    CHECK (estado NOT IN ('REMITIDA', 'APROBADA', 'OBSERVADA') OR contenido_hash IS NOT NULL)
);
-- Un solo borrador abierto por expediente.
CREATE UNIQUE INDEX ux_version_borrador ON portal.expediente_version (expediente_id) WHERE estado = 'BORRADOR';

ALTER TABLE portal.expediente
    ADD FOREIGN KEY (bufete_id, version_actual_id) REFERENCES portal.expediente_version (bufete_id, version_id)
    DEFERRABLE INITIALLY DEFERRED;

-- Los datos de una version remitida/aprobada/observada/superada no cambian (plan 4.3).
CREATE FUNCTION portal.tg_version_inmutable() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF OLD.estado <> 'BORRADOR' AND (NEW.datos IS DISTINCT FROM OLD.datos
                                     OR NEW.contenido_hash IS DISTINCT FROM OLD.contenido_hash) THEN
        RAISE EXCEPTION 'VERSION_INMUTABLE: una version que no es borrador no modifica sus datos' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_version_a_inmutable
    BEFORE UPDATE ON portal.expediente_version
    FOR EACH ROW EXECUTE FUNCTION portal.tg_version_inmutable();

-- ===== preparadores (G-21): quienes tocaron la version; base de la independencia del revisor =====
CREATE TABLE portal.expediente_version_preparador (
    bufete_id       uuid NOT NULL,
    version_id      uuid NOT NULL,
    usuario_id      uuid NOT NULL,
    primera_edicion timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (version_id, usuario_id),
    FOREIGN KEY (bufete_id, version_id) REFERENCES portal.expediente_version (bufete_id, version_id),
    FOREIGN KEY (bufete_id, usuario_id) REFERENCES portal.miembro (bufete_id, usuario_id)
);

-- ===== hitos =====
CREATE TABLE portal.expediente_hito (
    hito_id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id        uuid NOT NULL,
    expediente_id    uuid NOT NULL,
    version_id       uuid NOT NULL,
    tipo             text NOT NULL CHECK (tipo IN ('APERTURA', 'REMISION', 'OBSERVACION', 'APROBACION', 'PRESENTACION')),
    ocurrido_en      timestamptz NOT NULL DEFAULT now(),
    excluido         boolean NOT NULL DEFAULT false,
    motivo_exclusion text,
    FOREIGN KEY (bufete_id, expediente_id) REFERENCES portal.expediente (bufete_id, expediente_id),
    FOREIGN KEY (bufete_id, version_id) REFERENCES portal.expediente_version (bufete_id, version_id),
    CHECK (NOT excluido OR motivo_exclusion IS NOT NULL)
);
CREATE INDEX ix_hito_expediente ON portal.expediente_hito (bufete_id, expediente_id, ocurrido_en);

-- ===== requisitos del expediente =====
CREATE TABLE portal.requisito_expediente (
    requisito_id     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id        uuid NOT NULL,
    version_id       uuid NOT NULL,
    requisito_def_id uuid NOT NULL REFERENCES catalogo.requisito_def (requisito_def_id),
    aplica           boolean NOT NULL,
    estado           text NOT NULL DEFAULT 'SIN_EVIDENCIA'
                     CHECK (estado IN ('SIN_EVIDENCIA', 'EN_REVISION', 'ACEPTADO', 'OBSERVADO', 'NO_APLICA')),
    observacion      text,
    UNIQUE (version_id, requisito_def_id),
    UNIQUE (bufete_id, requisito_id),
    FOREIGN KEY (bufete_id, version_id) REFERENCES portal.expediente_version (bufete_id, version_id),
    CHECK (aplica OR estado = 'NO_APLICA')
);

-- ===== FK de las tablas de V7 hacia expediente =====
ALTER TABLE portal.asignacion_historial
    ADD FOREIGN KEY (bufete_id, expediente_id) REFERENCES portal.expediente (bufete_id, expediente_id);
ALTER TABLE portal.delegacion
    ADD FOREIGN KEY (bufete_id, expediente_id) REFERENCES portal.expediente (bufete_id, expediente_id);

-- ===== Validaciones de asignacion (D02, D05 parcial): responsable abogado activo; revisor independiente =====
-- Si el miembro no es visible (otro bufete) no se valida aqui: la FK compuesta lo rechaza (HU-111).
CREATE FUNCTION portal.tg_expediente_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_activo boolean;
BEGIN
    IF TG_OP = 'INSERT' OR NEW.responsable_id IS DISTINCT FROM OLD.responsable_id THEN
        SELECT m.activo INTO v_activo FROM portal.miembro m
         WHERE m.bufete_id = NEW.bufete_id AND m.usuario_id = NEW.responsable_id;
        IF FOUND AND (NOT v_activo OR NOT EXISTS (SELECT 1 FROM portal.miembro_rol r
                                                  WHERE r.usuario_id = NEW.responsable_id AND r.rol = 'ABOGADO')) THEN
            RAISE EXCEPTION 'RESPONSABLE_INVALIDO: el responsable debe ser un abogado activo del bufete'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    IF NEW.revisor_id IS NOT NULL
       AND (TG_OP = 'INSERT' OR NEW.revisor_id IS DISTINCT FROM OLD.revisor_id) THEN
        SELECT m.activo INTO v_activo FROM portal.miembro m
         WHERE m.bufete_id = NEW.bufete_id AND m.usuario_id = NEW.revisor_id;
        IF FOUND THEN
            IF NOT v_activo OR NOT EXISTS (SELECT 1 FROM portal.miembro_rol r
                                           WHERE r.usuario_id = NEW.revisor_id AND r.rol = 'REVISOR') THEN
                RAISE EXCEPTION 'REVISOR_INVALIDO: el revisor debe ser un integrante activo con rol Revisor'
                    USING ERRCODE = '23514';
            END IF;
            IF NEW.revisor_id = NEW.responsable_id
               OR EXISTS (SELECT 1 FROM portal.expediente_version_preparador p
                            JOIN portal.expediente_version ev ON ev.version_id = p.version_id
                           WHERE ev.expediente_id = NEW.expediente_id AND p.usuario_id = NEW.revisor_id) THEN
                RAISE EXCEPTION 'REVISOR_NO_INDEPENDIENTE: el revisor no puede ser el responsable ni haber preparado el caso'
                    USING ERRCODE = '23514';
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_expediente_a_validar
    BEFORE INSERT OR UPDATE OF responsable_id, revisor_id ON portal.expediente
    FOR EACH ROW EXECUTE FUNCTION portal.tg_expediente_validar();

-- Historial de responsable y revisor en la MISMA transaccion (D02). Reasignar exige motivo (app.motivo).
CREATE FUNCTION portal.tg_expediente_historial() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_motivo text := NULLIF(btrim(current_setting('app.motivo', true)), '');
    v_actor  uuid := COALESCE(portal.ctx_usuario(), NEW.creado_por, NEW.responsable_id);
BEGIN
    IF TG_OP = 'INSERT' THEN
        INSERT INTO portal.asignacion_historial (bufete_id, tipo, expediente_id, actor_id, anterior_id, nuevo_id, motivo)
        VALUES (NEW.bufete_id, 'RESPONSABLE', NEW.expediente_id, v_actor, NULL, NEW.responsable_id,
                COALESCE(v_motivo, 'Responsable inicial = titular del cliente'));
        RETURN NULL;
    END IF;
    IF NEW.responsable_id IS DISTINCT FROM OLD.responsable_id THEN
        IF v_motivo IS NULL THEN
            RAISE EXCEPTION 'ASIGNACION_SIN_MOTIVO: todo cambio de responsable exige un motivo' USING ERRCODE = '23514';
        END IF;
        INSERT INTO portal.asignacion_historial (bufete_id, tipo, expediente_id, actor_id, anterior_id, nuevo_id, motivo)
        VALUES (NEW.bufete_id, 'RESPONSABLE', NEW.expediente_id, v_actor, OLD.responsable_id, NEW.responsable_id, v_motivo);
    END IF;
    IF NEW.revisor_id IS DISTINCT FROM OLD.revisor_id AND NEW.revisor_id IS NOT NULL THEN
        INSERT INTO portal.asignacion_historial (bufete_id, tipo, expediente_id, actor_id, anterior_id, nuevo_id, motivo)
        VALUES (NEW.bufete_id, 'REVISOR', NEW.expediente_id, v_actor, OLD.revisor_id, NEW.revisor_id,
                COALESCE(v_motivo, 'Asignación de revisor'));
    END IF;
    RETURN NULL;
END
$$;
CREATE TRIGGER tg_expediente_a_historial
    AFTER INSERT OR UPDATE OF responsable_id, revisor_id ON portal.expediente
    FOR EACH ROW EXECUTE FUNCTION portal.tg_expediente_historial();

-- El otorgante de una delegacion por caso puede ser el titular o el responsable del expediente (CLI-11).
CREATE OR REPLACE FUNCTION portal.tg_delegacion_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_activo boolean;
    v_titular uuid;
    v_responsable uuid;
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
    IF FOUND THEN
        IF NEW.expediente_id IS NULL THEN
            IF NEW.otorgada_por IS DISTINCT FROM v_titular THEN
                RAISE EXCEPTION 'DELEGACION_INVALIDA: solo el titular del cliente puede delegarlo' USING ERRCODE = '23514';
            END IF;
        ELSE
            SELECT e.responsable_id INTO v_responsable FROM portal.expediente e
             WHERE e.bufete_id = NEW.bufete_id AND e.expediente_id = NEW.expediente_id AND e.cliente_id = NEW.cliente_id;
            IF NOT FOUND THEN
                RAISE EXCEPTION 'DELEGACION_INVALIDA: el expediente no pertenece al cliente' USING ERRCODE = '23514';
            END IF;
            IF NEW.otorgada_por IS DISTINCT FROM v_titular AND NEW.otorgada_por IS DISTINCT FROM v_responsable THEN
                RAISE EXCEPTION 'DELEGACION_INVALIDA: solo el titular o el responsable pueden delegar el caso'
                    USING ERRCODE = '23514';
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END
$$;

-- ===== Relacion de acceso COMPLETA (PLANIFICACION 5.2) =====
-- Niveles: TITULAR > DELEGADO (cliente completo) > DELEGADO_EXPEDIENTE > RESPONSABLE > REVISOR.
-- El ADMINISTRADOR no concede acceso por rol (G-16): sin relacion, NULL. El revisor ve solo casos ya remitidos.
CREATE OR REPLACE FUNCTION portal.fn_nivel_cliente(p_cliente uuid) RETURNS text
    LANGUAGE sql STABLE
    AS $$
    SELECT CASE
             WHEN c.abogado_titular_id = portal.ctx_usuario() THEN 'TITULAR'
             WHEN EXISTS (SELECT 1 FROM portal.delegacion d
                           WHERE d.bufete_id = c.bufete_id AND d.cliente_id = c.cliente_id
                             AND d.asistente_id = portal.ctx_usuario() AND d.expediente_id IS NULL
                             AND d.revocada_en IS NULL AND d.desde <= now() AND (d.hasta IS NULL OR d.hasta > now()))
                  THEN 'DELEGADO'
             WHEN EXISTS (SELECT 1 FROM portal.delegacion d
                           WHERE d.bufete_id = c.bufete_id AND d.cliente_id = c.cliente_id
                             AND d.asistente_id = portal.ctx_usuario() AND d.expediente_id IS NOT NULL
                             AND d.revocada_en IS NULL AND d.desde <= now() AND (d.hasta IS NULL OR d.hasta > now()))
                  THEN 'DELEGADO_EXPEDIENTE'
             WHEN EXISTS (SELECT 1 FROM portal.expediente e
                           WHERE e.bufete_id = c.bufete_id AND e.cliente_id = c.cliente_id
                             AND e.responsable_id = portal.ctx_usuario())
                  THEN 'RESPONSABLE'
             WHEN EXISTS (SELECT 1 FROM portal.expediente e
                           WHERE e.bufete_id = c.bufete_id AND e.cliente_id = c.cliente_id
                             AND e.revisor_id = portal.ctx_usuario() AND e.fase <> 'BORRADOR')
                  THEN 'REVISOR'
             ELSE NULL
           END
      FROM portal.cliente c
     WHERE c.cliente_id = p_cliente AND c.bufete_id = portal.ctx_bufete()
$$;

CREATE FUNCTION portal.fn_nivel_expediente(p_expediente uuid) RETURNS text
    LANGUAGE sql STABLE
    AS $$
    SELECT CASE
             WHEN c.abogado_titular_id = portal.ctx_usuario() THEN 'TITULAR'
             WHEN e.responsable_id = portal.ctx_usuario() THEN 'RESPONSABLE'
             WHEN EXISTS (SELECT 1 FROM portal.delegacion d
                           WHERE d.bufete_id = e.bufete_id AND d.cliente_id = e.cliente_id
                             AND d.asistente_id = portal.ctx_usuario()
                             AND (d.expediente_id IS NULL OR d.expediente_id = e.expediente_id)
                             AND d.revocada_en IS NULL AND d.desde <= now() AND (d.hasta IS NULL OR d.hasta > now()))
                  THEN 'DELEGADO'
             WHEN e.revisor_id = portal.ctx_usuario() AND e.fase <> 'BORRADOR' THEN 'REVISOR'
             ELSE NULL
           END
      FROM portal.expediente e
      JOIN portal.cliente c ON c.bufete_id = e.bufete_id AND c.cliente_id = e.cliente_id
     WHERE e.expediente_id = p_expediente AND e.bufete_id = portal.ctx_bufete()
$$;

CREATE FUNCTION portal.fn_acceso_expediente(p_expediente uuid) RETURNS boolean
    LANGUAGE sql STABLE
    AS $$ SELECT COALESCE(portal.fn_nivel_expediente(p_expediente) IS NOT NULL, false) $$;

-- Dias habiles (lunes a viernes). Los feriados nacionales no estan modelados (se documenta); usado en F9.
CREATE FUNCTION portal.fn_dias_habiles(p_desde date, p_dias int) RETURNS date
    LANGUAGE plpgsql IMMUTABLE
    AS $$
DECLARE
    v_fecha date := p_desde;
    v_resto int  := p_dias;
BEGIN
    IF p_dias < 0 THEN
        RAISE EXCEPTION 'fn_dias_habiles: p_dias debe ser >= 0';
    END IF;
    WHILE v_resto > 0 LOOP
        v_fecha := v_fecha + 1;
        IF extract(isodow FROM v_fecha) < 6 THEN
            v_resto := v_resto - 1;
        END IF;
    END LOOP;
    RETURN v_fecha;
END
$$;

REVOKE ALL ON FUNCTION portal.fn_siguiente_codigo_expediente(), portal.fn_nivel_cliente(uuid),
    portal.fn_nivel_expediente(uuid), portal.fn_acceso_expediente(uuid), portal.fn_dias_habiles(date, int) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.fn_siguiente_codigo_expediente(), portal.fn_nivel_cliente(uuid),
    portal.fn_nivel_expediente(uuid), portal.fn_acceso_expediente(uuid), portal.fn_dias_habiles(date, int)
    TO ${app_role};

-- ===== RLS =====
SELECT portal.habilitar_rls('portal.expediente_secuencia'::regclass);
SELECT portal.habilitar_rls('portal.expediente'::regclass);
SELECT portal.habilitar_rls('portal.expediente_version'::regclass);
SELECT portal.habilitar_rls('portal.expediente_version_preparador'::regclass);
SELECT portal.habilitar_rls('portal.expediente_hito'::regclass);
SELECT portal.habilitar_rls('portal.requisito_expediente'::regclass);
SELECT portal.permitir_owner('portal.expediente_secuencia'::regclass);
SELECT portal.permitir_owner('portal.expediente'::regclass);
SELECT portal.permitir_owner('portal.expediente_version'::regclass);
SELECT portal.permitir_owner('portal.expediente_version_preparador'::regclass);
SELECT portal.permitir_owner('portal.expediente_hito'::regclass);
SELECT portal.permitir_owner('portal.requisito_expediente'::regclass);

-- ===== Privilegios minimos: sin DELETE =====
GRANT SELECT, INSERT, UPDATE ON portal.expediente_secuencia TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.expediente TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.expediente_version TO ${app_role};
GRANT SELECT, INSERT ON portal.expediente_version_preparador TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.expediente_hito TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.requisito_expediente TO ${app_role};
