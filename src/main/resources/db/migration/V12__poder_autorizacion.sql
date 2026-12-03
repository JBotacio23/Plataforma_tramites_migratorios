-- V12 (F5): poder (representacion), decisiones de revision del poder, autorizacion de consulta y fn_puede_actuar
-- (HU-033, 035..042; reglas D03, D04, D05). ${app_role} = rol de la aplicacion (placeholder de Flyway).
-- Asignar un responsable NO otorga poder (D03): tablas y reglas separadas de delegacion / asignacion_historial.
-- Las facultades son configuracion "A validar": no constituyen interpretacion legal.

-- ===== representacion =====
CREATE TABLE portal.representacion (
    representacion_id     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id             uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    cliente_id            uuid NOT NULL,
    abogado_id            uuid NOT NULL,
    alcance               text NOT NULL CHECK (length(trim(alcance)) > 0),
    facultades            text[] NOT NULL
                          CHECK (cardinality(facultades) > 0
                                 AND facultades <@ ARRAY['PRESENTAR_SOLICITUD', 'APORTAR_DOCUMENTOS',
                                                         'RECIBIR_NOTIFICACIONES', 'DESISTIR_TRAMITE',
                                                         'RETIRAR_RESOLUCION']::text[]),
    desde                 date NOT NULL,
    hasta                 date,
    -- Un poder nace EN_REVISION y solo cambia por una decision de un revisor independiente (no por casilla).
    estado                text NOT NULL DEFAULT 'EN_REVISION'
                          CHECK (estado IN ('EN_REVISION', 'APROBADA', 'RECHAZADA', 'REVOCADA')),
    -- FK compuesta a documento en V13 (el archivo del poder es un documento del cliente, HU-034).
    documento_id          uuid,
    referencia_documental text,
    registrada_por        uuid NOT NULL,
    registrada_en         timestamptz NOT NULL DEFAULT now(),
    revocada_en           timestamptz,
    revocada_por          uuid,
    motivo_revocacion     text,
    revision              int NOT NULL DEFAULT 1,
    UNIQUE (bufete_id, representacion_id),
    FOREIGN KEY (bufete_id, cliente_id) REFERENCES portal.cliente (bufete_id, cliente_id),
    FOREIGN KEY (bufete_id, abogado_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, registrada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, revocada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK (hasta IS NULL OR hasta >= desde),
    CHECK ((estado = 'REVOCADA') = (revocada_en IS NOT NULL)),
    CHECK ((revocada_en IS NULL) = (revocada_por IS NULL)),
    CHECK (estado <> 'REVOCADA' OR length(trim(COALESCE(motivo_revocacion, ''))) > 0)
);
CREATE INDEX ix_representacion_cliente ON portal.representacion (bufete_id, cliente_id, estado);
CREATE INDEX ix_representacion_abogado ON portal.representacion (bufete_id, abogado_id) WHERE estado = 'APROBADA';
CREATE INDEX ix_representacion_pendiente ON portal.representacion (bufete_id) WHERE estado = 'EN_REVISION';

-- ===== decision_representacion (append-only) =====
CREATE TABLE portal.decision_representacion (
    decision_id       uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id         uuid NOT NULL,
    representacion_id uuid NOT NULL,
    revisor_id        uuid NOT NULL,
    decision          text NOT NULL CHECK (decision IN ('APROBADO', 'RECHAZADO', 'REVOCADO')),
    motivo            text,
    evidencia         jsonb,
    creado_en         timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (bufete_id, representacion_id) REFERENCES portal.representacion (bufete_id, representacion_id),
    FOREIGN KEY (bufete_id, revisor_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    -- COALESCE: un motivo NULL no debe pasar el CHECK (length(NULL) > 0 es NULL y los CHECK aceptan NULL).
    CHECK (decision = 'APROBADO' OR length(trim(COALESCE(motivo, ''))) > 0)
);
CREATE INDEX ix_decision_representacion ON portal.decision_representacion (bufete_id, representacion_id, creado_en);
CREATE TRIGGER tg_decision_representacion_append_only
    BEFORE UPDATE OR DELETE ON portal.decision_representacion
    FOR EACH ROW EXECUTE FUNCTION portal.tg_append_only();

-- D05: el revisor de un poder no es el abogado representado ni quien lo registro, y tiene rol REVISOR activo.
-- Si el miembro no es visible (otro bufete) no se valida aqui: la FK compuesta lo rechaza (HU-111).
CREATE FUNCTION portal.tg_decision_representacion_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_rep    portal.representacion%ROWTYPE;
    v_activo boolean;
BEGIN
    SELECT * INTO v_rep FROM portal.representacion r
     WHERE r.bufete_id = NEW.bufete_id AND r.representacion_id = NEW.representacion_id;
    IF NOT FOUND THEN
        RETURN NEW;
    END IF;
    IF NEW.decision IN ('APROBADO', 'RECHAZADO') THEN
        IF v_rep.estado <> 'EN_REVISION' THEN
            RAISE EXCEPTION 'PODER_TRANSICION_INVALIDA: solo se decide un poder en revision' USING ERRCODE = '23514';
        END IF;
        IF NEW.revisor_id IN (v_rep.abogado_id, v_rep.registrada_por) THEN
            RAISE EXCEPTION 'PODER_REVISOR_NO_INDEPENDIENTE: el revisor no puede ser el abogado representado ni quien registro el poder'
                USING ERRCODE = '23514';
        END IF;
        SELECT m.activo INTO v_activo FROM portal.miembro m
         WHERE m.bufete_id = NEW.bufete_id AND m.usuario_id = NEW.revisor_id;
        IF FOUND AND (NOT v_activo OR NOT EXISTS (SELECT 1 FROM portal.miembro_rol r
                                                   WHERE r.usuario_id = NEW.revisor_id AND r.rol = 'REVISOR')) THEN
            RAISE EXCEPTION 'REVISOR_INVALIDO: el revisor debe ser un integrante activo con rol Revisor' USING ERRCODE = '23514';
        END IF;
    ELSIF v_rep.estado <> 'APROBADA' THEN
        RAISE EXCEPTION 'PODER_TRANSICION_INVALIDA: solo se revoca un poder aprobado' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_decision_representacion_a_validar
    BEFORE INSERT ON portal.decision_representacion
    FOR EACH ROW EXECUTE FUNCTION portal.tg_decision_representacion_validar();

-- Reglas de la representacion: nace EN_REVISION, datos inmutables, transiciones validas y decision previa.
CREATE FUNCTION portal.tg_representacion_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_activo   boolean;
    v_decision text;
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.estado <> 'EN_REVISION' THEN
            RAISE EXCEPTION 'PODER_TRANSICION_INVALIDA: un poder nace en revision; no se aprueba por casilla'
                USING ERRCODE = '23514';
        END IF;
        SELECT m.activo INTO v_activo FROM portal.miembro m
         WHERE m.bufete_id = NEW.bufete_id AND m.usuario_id = NEW.abogado_id;
        IF FOUND AND (NOT v_activo OR NOT EXISTS (SELECT 1 FROM portal.miembro_rol r
                                                   WHERE r.usuario_id = NEW.abogado_id AND r.rol = 'ABOGADO')) THEN
            RAISE EXCEPTION 'ABOGADO_PODER_INVALIDO: el poder se otorga a un abogado activo del bufete' USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    IF (NEW.cliente_id, NEW.abogado_id, NEW.alcance, NEW.facultades, NEW.desde, NEW.hasta, NEW.registrada_por,
        NEW.registrada_en)
       IS DISTINCT FROM (OLD.cliente_id, OLD.abogado_id, OLD.alcance, OLD.facultades, OLD.desde, OLD.hasta,
                         OLD.registrada_por, OLD.registrada_en) THEN
        RAISE EXCEPTION 'PODER_INMUTABLE: los datos de un poder registrado no se modifican' USING ERRCODE = '55000';
    END IF;
    IF (NEW.documento_id IS DISTINCT FROM OLD.documento_id
        OR NEW.referencia_documental IS DISTINCT FROM OLD.referencia_documental) AND OLD.estado <> 'EN_REVISION' THEN
        RAISE EXCEPTION 'PODER_INMUTABLE: el soporte solo cambia mientras el poder esta en revision' USING ERRCODE = '55000';
    END IF;
    IF NEW.estado = OLD.estado THEN
        IF (NEW.revocada_en, NEW.revocada_por, NEW.motivo_revocacion)
           IS DISTINCT FROM (OLD.revocada_en, OLD.revocada_por, OLD.motivo_revocacion) THEN
            RAISE EXCEPTION 'PODER_TRANSICION_INVALIDA: la revocacion solo ocurre al revocar' USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    IF NOT ((OLD.estado = 'EN_REVISION' AND NEW.estado IN ('APROBADA', 'RECHAZADA'))
            OR (OLD.estado = 'APROBADA' AND NEW.estado = 'REVOCADA')) THEN
        RAISE EXCEPTION 'PODER_TRANSICION_INVALIDA: transicion de estado no permitida' USING ERRCODE = '23514';
    END IF;
    v_decision := CASE NEW.estado WHEN 'APROBADA' THEN 'APROBADO' WHEN 'RECHAZADA' THEN 'RECHAZADO' ELSE 'REVOCADO' END;
    IF NOT EXISTS (SELECT 1 FROM portal.decision_representacion d
                    WHERE d.bufete_id = NEW.bufete_id AND d.representacion_id = NEW.representacion_id
                      AND d.decision = v_decision) THEN
        RAISE EXCEPTION 'PODER_SIN_DECISION: el cambio de estado exige la decision correspondiente de un revisor'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_representacion_a_validar
    BEFORE INSERT OR UPDATE ON portal.representacion
    FOR EACH ROW EXECUTE FUNCTION portal.tg_representacion_validar();

-- ===== autorizacion_consulta (HU-040, 041): finalidad + base + version del aviso + IP real; la casilla aislada no basta =====
CREATE TABLE portal.autorizacion_consulta (
    autorizacion_id        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id              uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    cliente_id             uuid NOT NULL,
    finalidad              text NOT NULL CHECK (length(trim(finalidad)) > 0),
    base_aplicable         text NOT NULL CHECK (length(trim(base_aplicable)) > 0),
    -- La version del aviso queda fijada: publicar un aviso nuevo no altera autorizaciones ya registradas (HU-041).
    aviso_id               uuid NOT NULL REFERENCES catalogo.aviso_privacidad (aviso_id),
    entidades              text[] NOT NULL
                           CHECK (cardinality(entidades) > 0 AND entidades <@ ARRAY['TE', 'CSS', 'RP']::text[]),
    registrada_por         uuid NOT NULL,
    registrada_en          timestamptz NOT NULL DEFAULT now(),
    -- IP real de la peticion (leccion del legacy); nunca un valor fijo.
    ip_registro            inet NOT NULL,
    -- FK compuesta a documento en V13.
    evidencia_documento_id uuid,
    vigente_hasta          date,
    revocada_en            timestamptz,
    revocada_por           uuid,
    motivo_revocacion      text,
    UNIQUE (bufete_id, autorizacion_id),
    FOREIGN KEY (bufete_id, cliente_id) REFERENCES portal.cliente (bufete_id, cliente_id),
    FOREIGN KEY (bufete_id, registrada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, revocada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK ((revocada_en IS NULL) = (revocada_por IS NULL))
);
CREATE INDEX ix_autorizacion_cliente ON portal.autorizacion_consulta (bufete_id, cliente_id, registrada_en DESC);

-- Solo se puede revocar (una vez); el resto del registro es inmutable.
CREATE FUNCTION portal.tg_autorizacion_consulta_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF (NEW.cliente_id, NEW.finalidad, NEW.base_aplicable, NEW.aviso_id, NEW.entidades, NEW.registrada_por,
        NEW.registrada_en, NEW.ip_registro, NEW.evidencia_documento_id, NEW.vigente_hasta)
       IS DISTINCT FROM (OLD.cliente_id, OLD.finalidad, OLD.base_aplicable, OLD.aviso_id, OLD.entidades,
                         OLD.registrada_por, OLD.registrada_en, OLD.ip_registro, OLD.evidencia_documento_id,
                         OLD.vigente_hasta) THEN
        RAISE EXCEPTION 'AUTORIZACION_INMUTABLE: una autorizacion registrada solo se puede revocar' USING ERRCODE = '55000';
    END IF;
    IF OLD.revocada_en IS NOT NULL THEN
        RAISE EXCEPTION 'AUTORIZACION_INMUTABLE: la autorizacion ya fue revocada' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_autorizacion_consulta_a_validar
    BEFORE UPDATE ON portal.autorizacion_consulta
    FOR EACH ROW EXECUTE FUNCTION portal.tg_autorizacion_consulta_validar();

-- ===== fn_puede_actuar (D04): actuar = asignacion operativa + idoneidad vigente + poder aprobado, vigente y que cubre el acto =====
-- Preparar el borrador NO la usa: un poder en revision, vencido o revocado no impide preparar (HU-035).
CREATE FUNCTION portal.fn_puede_actuar(p_expediente uuid, p_fecha date, p_facultad text DEFAULT NULL) RETURNS boolean
    LANGUAGE sql STABLE
    AS $$
    SELECT EXISTS (
        SELECT 1
          FROM portal.expediente e
          JOIN portal.miembro m ON m.bufete_id = e.bufete_id AND m.usuario_id = e.responsable_id
         WHERE e.expediente_id = p_expediente AND e.bufete_id = portal.ctx_bufete()
           AND m.activo
           AND m.idoneidad_vigente_hasta IS NOT NULL AND m.idoneidad_vigente_hasta >= portal.fn_hoy()
           AND EXISTS (SELECT 1 FROM portal.miembro_rol r WHERE r.usuario_id = m.usuario_id AND r.rol = 'ABOGADO')
           AND EXISTS (SELECT 1 FROM portal.representacion p
                        WHERE p.bufete_id = e.bufete_id AND p.cliente_id = e.cliente_id
                          AND p.abogado_id = e.responsable_id
                          AND p.estado = 'APROBADA' AND p.revocada_en IS NULL
                          AND p.desde <= p_fecha AND (p.hasta IS NULL OR p.hasta >= p_fecha)
                          AND p.desde <= portal.fn_hoy() AND (p.hasta IS NULL OR p.hasta >= portal.fn_hoy())
                          AND (p_facultad IS NULL OR p_facultad = ANY (p.facultades)))
    )
$$;
REVOKE ALL ON FUNCTION portal.fn_puede_actuar(uuid, date, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.fn_puede_actuar(uuid, date, text) TO ${app_role};

-- ===== RLS y privilegios minimos =====
SELECT portal.habilitar_rls('portal.representacion'::regclass);
SELECT portal.habilitar_rls('portal.decision_representacion'::regclass);
SELECT portal.habilitar_rls('portal.autorizacion_consulta'::regclass);
SELECT portal.permitir_owner('portal.representacion'::regclass);
SELECT portal.permitir_owner('portal.decision_representacion'::regclass);
SELECT portal.permitir_owner('portal.autorizacion_consulta'::regclass);

GRANT SELECT, INSERT, UPDATE ON portal.representacion TO ${app_role};
GRANT SELECT, INSERT ON portal.decision_representacion TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.autorizacion_consulta TO ${app_role};
