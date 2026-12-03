-- V15 (F8): revision independiente, subsanacion y seguimiento ante el SNM (HU-029, 092..109; reglas D04, D05).
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).
-- "Registrar presentacion" NO envia nada al SNM: es el registro manual de lo que el abogado hizo fuera del sistema.

-- ===== decision_revision (append-only) =====
CREATE TABLE portal.decision_revision (
    decision_id    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id      uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    expediente_id  uuid NOT NULL,
    version_id     uuid NOT NULL,
    tipo           text NOT NULL
                   CHECK (tipo IN ('ACEPTAR_DOCUMENTO', 'OBSERVAR_DOCUMENTO', 'APROBAR_EXPEDIENTE', 'OBSERVAR_EXPEDIENTE')),
    requisito_id   uuid,
    adjunto_id     uuid,
    revisor_id     uuid NOT NULL,
    motivo         text,
    -- SHA-256 de lo decidido: del documento (decisiones sobre un adjunto) o del contenido congelado de la version.
    evidencia_hash bytea NOT NULL CHECK (octet_length(evidencia_hash) = 32),
    creado_en      timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (bufete_id, expediente_id) REFERENCES portal.expediente (bufete_id, expediente_id),
    FOREIGN KEY (bufete_id, version_id) REFERENCES portal.expediente_version (bufete_id, version_id),
    FOREIGN KEY (bufete_id, requisito_id) REFERENCES portal.requisito_expediente (bufete_id, requisito_id),
    FOREIGN KEY (bufete_id, adjunto_id) REFERENCES portal.adjunto (bufete_id, adjunto_id),
    FOREIGN KEY (bufete_id, revisor_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    -- Observar exige motivo (COALESCE: un motivo NULL no debe pasar el CHECK).
    CHECK (tipo NOT IN ('OBSERVAR_DOCUMENTO', 'OBSERVAR_EXPEDIENTE') OR length(trim(COALESCE(motivo, ''))) > 0),
    CHECK (tipo NOT IN ('ACEPTAR_DOCUMENTO', 'OBSERVAR_DOCUMENTO') OR adjunto_id IS NOT NULL)
);
CREATE INDEX ix_decision_revision_exp ON portal.decision_revision (bufete_id, expediente_id, creado_en);
CREATE INDEX ix_decision_revision_version ON portal.decision_revision (bufete_id, version_id);
CREATE TRIGGER tg_decision_revision_append_only
    BEFORE UPDATE OR DELETE ON portal.decision_revision
    FOR EACH ROW EXECUTE FUNCTION portal.tg_append_only();

-- D05: el revisor es el asignado al caso, tiene rol REVISOR activo y NO es el responsable ni un preparador de la version
-- (la misma regla que el servicio; aqui se impone tambien a SQL directo). Solo se decide sobre una version REMITIDA.
CREATE FUNCTION portal.tg_decision_revision_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_exp      portal.expediente%ROWTYPE;
    v_estado   text;
    v_activo   boolean;
    v_adj_ver  uuid;
BEGIN
    SELECT * INTO v_exp FROM portal.expediente e
     WHERE e.bufete_id = NEW.bufete_id AND e.expediente_id = NEW.expediente_id;
    IF NOT FOUND THEN
        RETURN NEW;   -- la FK compuesta rechaza lo que no es visible (HU-111)
    END IF;
    SELECT ev.estado INTO v_estado FROM portal.expediente_version ev
     WHERE ev.bufete_id = NEW.bufete_id AND ev.version_id = NEW.version_id AND ev.expediente_id = NEW.expediente_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'DECISION_INCOHERENTE: la version no pertenece al expediente' USING ERRCODE = '23514';
    END IF;
    IF NEW.revisor_id = v_exp.responsable_id
       OR EXISTS (SELECT 1 FROM portal.expediente_version_preparador p
                   WHERE p.bufete_id = NEW.bufete_id AND p.version_id = NEW.version_id AND p.usuario_id = NEW.revisor_id) THEN
        RAISE EXCEPTION 'AUTOAPROBACION_PROHIBIDA: el revisor no puede ser el responsable ni haber preparado la version'
            USING ERRCODE = '23514';
    END IF;
    IF v_exp.revisor_id IS DISTINCT FROM NEW.revisor_id THEN
        RAISE EXCEPTION 'REVISOR_NO_ASIGNADO: solo decide el revisor asignado al caso' USING ERRCODE = '23514';
    END IF;
    SELECT m.activo INTO v_activo FROM portal.miembro m WHERE m.bufete_id = NEW.bufete_id AND m.usuario_id = NEW.revisor_id;
    IF FOUND AND (NOT v_activo OR NOT EXISTS (SELECT 1 FROM portal.miembro_rol r
                                              WHERE r.usuario_id = NEW.revisor_id AND r.rol = 'REVISOR')) THEN
        RAISE EXCEPTION 'REVISOR_INVALIDO: el revisor debe ser un integrante activo con rol Revisor' USING ERRCODE = '23514';
    END IF;
    IF v_estado <> 'REMITIDA' THEN
        RAISE EXCEPTION 'VERSION_NO_REMITIDA: solo se decide sobre una version remitida a revision' USING ERRCODE = '23514';
    END IF;
    IF NEW.adjunto_id IS NOT NULL THEN
        SELECT a.version_id INTO v_adj_ver FROM portal.adjunto a
         WHERE a.bufete_id = NEW.bufete_id AND a.adjunto_id = NEW.adjunto_id;
        IF FOUND AND v_adj_ver <> NEW.version_id THEN
            RAISE EXCEPTION 'DECISION_INCOHERENTE: el adjunto no pertenece a la version' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_decision_revision_a_validar
    BEFORE INSERT ON portal.decision_revision
    FOR EACH ROW EXECUTE FUNCTION portal.tg_decision_revision_validar();

-- ===== actuacion_snm (append-only): linea de actuaciones del caso ante el SNM =====
CREATE TABLE portal.actuacion_snm (
    actuacion_id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id              uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    expediente_id          uuid NOT NULL,
    -- Version aprobada a la que se refiere la actuacion (la presentada).
    version_id             uuid NOT NULL,
    tipo                   text NOT NULL
                           CHECK (tipo IN ('PRESENTACION', 'EN_TRAMITE', 'CITA', 'NOTIFICACION', 'RESOLUCION_FAVORABLE',
                                           'RESOLUCION_DESFAVORABLE', 'CIERRE')),
    -- Fecha real del hecho (la informa el abogado); la cronologia se valida con ella (HU-109).
    fecha_efectiva         timestamptz NOT NULL,
    fecha_cita             timestamptz,
    referencia             text,
    detalle                text,
    representacion_id      uuid,
    -- Notificacion del SNM que exige corregir/completar: habilita abrir una subsanacion vinculada (HU-098).
    requiere_subsanacion   boolean NOT NULL DEFAULT false,
    seguimiento_resultante text NOT NULL,
    registrada_por         uuid NOT NULL,
    registrada_en          timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (bufete_id, expediente_id) REFERENCES portal.expediente (bufete_id, expediente_id),
    FOREIGN KEY (bufete_id, version_id) REFERENCES portal.expediente_version (bufete_id, version_id),
    FOREIGN KEY (bufete_id, representacion_id) REFERENCES portal.representacion (bufete_id, representacion_id),
    FOREIGN KEY (bufete_id, registrada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK (tipo <> 'CITA' OR fecha_cita IS NOT NULL),
    CHECK (tipo = 'CITA' OR fecha_cita IS NULL),
    CHECK (fecha_cita IS NULL OR fecha_cita >= fecha_efectiva),
    -- Referencia real del abogado: nunca inventada por el sistema (HU-101).
    CHECK (tipo NOT IN ('PRESENTACION', 'NOTIFICACION', 'RESOLUCION_FAVORABLE', 'RESOLUCION_DESFAVORABLE')
           OR length(trim(COALESCE(referencia, ''))) > 0),
    CHECK (tipo <> 'PRESENTACION' OR representacion_id IS NOT NULL),
    CHECK (NOT requiere_subsanacion OR tipo = 'NOTIFICACION')
);
CREATE INDEX ix_actuacion_expediente ON portal.actuacion_snm (bufete_id, expediente_id, fecha_efectiva, registrada_en);
CREATE INDEX ix_actuacion_cita ON portal.actuacion_snm (bufete_id, fecha_cita) WHERE tipo = 'CITA';
CREATE TRIGGER tg_actuacion_snm_append_only
    BEFORE UPDATE OR DELETE ON portal.actuacion_snm
    FOR EACH ROW EXECUTE FUNCTION portal.tg_append_only();

-- Maquina de estados del seguimiento (4.5), cronologia (HU-109) y poder vigente (D04) tambien para SQL directo.
CREATE FUNCTION portal.tg_actuacion_snm_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_exp     portal.expediente%ROWTYPE;
    v_vexp    uuid;
    v_vestado text;
    v_prev    timestamptz;
    v_fecha   date;
    v_permite boolean;
BEGIN
    SELECT * INTO v_exp FROM portal.expediente e
     WHERE e.bufete_id = NEW.bufete_id AND e.expediente_id = NEW.expediente_id FOR UPDATE;
    IF NOT FOUND THEN
        RETURN NEW;   -- la FK compuesta rechaza lo que no es visible (HU-111)
    END IF;
    IF v_exp.cerrado_en IS NOT NULL THEN
        RAISE EXCEPTION 'EXPEDIENTE_CERRADO: el expediente esta cerrado; no admite mas actuaciones' USING ERRCODE = '55000';
    END IF;
    SELECT ev.expediente_id, ev.estado INTO v_vexp, v_vestado FROM portal.expediente_version ev
     WHERE ev.bufete_id = NEW.bufete_id AND ev.version_id = NEW.version_id;
    IF v_vexp IS DISTINCT FROM NEW.expediente_id THEN
        RAISE EXCEPTION 'ACTUACION_INCOHERENTE: la version no pertenece al expediente' USING ERRCODE = '23514';
    END IF;
    IF NEW.registrada_por <> v_exp.responsable_id THEN
        RAISE EXCEPTION 'ACTUACION_NO_RESPONSABLE: solo el abogado responsable del caso registra actuaciones'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.fecha_efectiva > now() + interval '1 minute' THEN
        RAISE EXCEPTION 'FECHA_FUTURA: una actuacion no puede estar fechada en el futuro' USING ERRCODE = '23514';
    END IF;

    v_permite := CASE v_exp.seguimiento
        WHEN 'NO_PRESENTADO' THEN NEW.tipo = 'PRESENTACION'
        WHEN 'PRESENTADO' THEN NEW.tipo IN ('EN_TRAMITE', 'RESOLUCION_FAVORABLE', 'RESOLUCION_DESFAVORABLE', 'CITA', 'NOTIFICACION')
        WHEN 'EN_TRAMITE' THEN NEW.tipo IN ('RESOLUCION_FAVORABLE', 'RESOLUCION_DESFAVORABLE', 'CITA', 'NOTIFICACION')
        WHEN 'RESUELTO_FAVORABLE' THEN NEW.tipo IN ('CITA', 'NOTIFICACION', 'CIERRE')
        WHEN 'RESUELTO_DESFAVORABLE' THEN NEW.tipo IN ('CITA', 'NOTIFICACION', 'CIERRE')
        ELSE false END;
    IF NOT v_permite THEN
        RAISE EXCEPTION 'SEGUIMIENTO_TRANSICION_INVALIDA: la actuacion % no es valida con el seguimiento %', NEW.tipo, v_exp.seguimiento
            USING ERRCODE = '23514';
    END IF;
    IF NEW.tipo = 'PRESENTACION' AND (v_exp.fase <> 'LISTO_PARA_PRESENTAR' OR v_vestado <> 'APROBADA') THEN
        RAISE EXCEPTION 'SEGUIMIENTO_TRANSICION_INVALIDA: solo se presenta un expediente aprobado (listo para presentar)'
            USING ERRCODE = '23514';
    END IF;

    -- HU-109: la cronologia no retrocede.
    SELECT max(a.fecha_efectiva) INTO v_prev FROM portal.actuacion_snm a
     WHERE a.bufete_id = NEW.bufete_id AND a.expediente_id = NEW.expediente_id;
    IF v_prev IS NOT NULL AND NEW.fecha_efectiva < v_prev THEN
        RAISE EXCEPTION 'FECHA_FUERA_DE_ORDEN: la actuacion es anterior a la ultima registrada' USING ERRCODE = '23514';
    END IF;

    -- D04: actuar exige asignacion operativa + idoneidad + poder APROBADO, vigente a la fecha del acto y a hoy.
    v_fecha := (NEW.fecha_efectiva AT TIME ZONE 'America/Panama')::date;
    IF NOT portal.fn_puede_actuar(NEW.expediente_id, v_fecha,
                                  CASE WHEN NEW.tipo = 'PRESENTACION' THEN 'PRESENTAR_SOLICITUD' END) THEN
        RAISE EXCEPTION 'PODER_NO_VIGENTE: no hay un poder aprobado y vigente que habilite esta actuacion' USING ERRCODE = '23514';
    END IF;
    IF NEW.representacion_id IS NOT NULL AND NOT EXISTS (
           SELECT 1 FROM portal.representacion r
            WHERE r.bufete_id = NEW.bufete_id AND r.representacion_id = NEW.representacion_id
              AND r.cliente_id = v_exp.cliente_id AND r.abogado_id = v_exp.responsable_id
              AND r.estado = 'APROBADA' AND r.revocada_en IS NULL) THEN
        RAISE EXCEPTION 'ACTUACION_INCOHERENTE: el poder indicado no corresponde al cliente y al abogado responsable'
            USING ERRCODE = '23514';
    END IF;

    NEW.seguimiento_resultante := CASE NEW.tipo
        WHEN 'PRESENTACION' THEN 'PRESENTADO'
        WHEN 'EN_TRAMITE' THEN 'EN_TRAMITE'
        WHEN 'RESOLUCION_FAVORABLE' THEN 'RESUELTO_FAVORABLE'
        WHEN 'RESOLUCION_DESFAVORABLE' THEN 'RESUELTO_DESFAVORABLE'
        WHEN 'CIERRE' THEN 'CERRADO'
        ELSE v_exp.seguimiento END;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_actuacion_snm_a_validar
    BEFORE INSERT ON portal.actuacion_snm
    FOR EACH ROW EXECUTE FUNCTION portal.tg_actuacion_snm_validar();

-- La actuacion y el nuevo seguimiento del expediente se confirman juntos (misma transaccion).
CREATE FUNCTION portal.tg_actuacion_snm_aplicar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    UPDATE portal.expediente
       SET seguimiento = NEW.seguimiento_resultante,
           cerrado_en = CASE WHEN NEW.tipo = 'CIERRE' THEN now() ELSE cerrado_en END,
           revision = revision + 1
     WHERE bufete_id = NEW.bufete_id AND expediente_id = NEW.expediente_id;
    IF NEW.tipo = 'PRESENTACION' THEN
        INSERT INTO portal.expediente_hito (bufete_id, expediente_id, version_id, tipo, ocurrido_en)
        VALUES (NEW.bufete_id, NEW.expediente_id, NEW.version_id, 'PRESENTACION', NEW.fecha_efectiva);
    END IF;
    RETURN NULL;
END
$$;
CREATE TRIGGER tg_actuacion_snm_a_aplicar
    AFTER INSERT ON portal.actuacion_snm
    FOR EACH ROW EXECUTE FUNCTION portal.tg_actuacion_snm_aplicar();

-- ===== RLS y privilegios minimos (append-only: sin UPDATE ni DELETE) =====
SELECT portal.habilitar_rls('portal.decision_revision'::regclass);
SELECT portal.habilitar_rls('portal.actuacion_snm'::regclass);
SELECT portal.permitir_owner('portal.decision_revision'::regclass);
SELECT portal.permitir_owner('portal.actuacion_snm'::regclass);

GRANT SELECT, INSERT ON portal.decision_revision TO ${app_role};
GRANT SELECT, INSERT ON portal.actuacion_snm TO ${app_role};
