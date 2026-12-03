-- V13 (F6): documentos del cliente, contenido (BYTEA en tabla aparte), adjuntos por requisito, cuarentena y reutilizacion
-- (HU-034, 058..071; reglas D03). ${app_role} = rol de la aplicacion (placeholder de Flyway).
-- Propiedad del documento = CLIENTE + BUFETE. No hay indice ni unicidad GLOBAL por hash: la huella no es un repositorio publico.

-- Fecha efectiva de vencimiento: la declarada o, si no, emision + vigencia configurada del tipo (si existe).
CREATE FUNCTION portal.fn_vence_efectivo(p_vence date, p_emitido date, p_vigencia_meses smallint) RETURNS date
    LANGUAGE sql IMMUTABLE
    AS $$
    SELECT COALESCE(p_vence,
                    CASE WHEN p_vigencia_meses IS NOT NULL AND p_emitido IS NOT NULL
                         THEN (p_emitido + make_interval(months => p_vigencia_meses))::date END)
$$;

-- ===== documento =====
CREATE TABLE portal.documento (
    documento_id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id              uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    cliente_id             uuid NOT NULL,
    tipo_documento_id      smallint NOT NULL REFERENCES catalogo.tipo_documento (tipo_documento_id),
    nombre_original        text NOT NULL CHECK (length(trim(nombre_original)) > 0 AND length(nombre_original) <= 200),
    -- Tipo detectado por el CONTENIDO (Tika), nunca el declarado por el cliente.
    mime_detectado         text NOT NULL,
    tamano_bytes           int NOT NULL CHECK (tamano_bytes > 0 AND tamano_bytes <= 26214400),
    -- SHA-256 calculado en el servidor (HU-065).
    sha256                 bytea NOT NULL CHECK (octet_length(sha256) = 32),
    estado_seguridad       text NOT NULL DEFAULT 'CUARENTENA'
                           CHECK (estado_seguridad IN ('CUARENTENA', 'DISPONIBLE', 'RECHAZADO')),
    motivo_rechazo         text,
    analizador             text,
    analizado_en           timestamptz,
    emitido_en             date,
    vence_en               date,
    version_doc            int NOT NULL DEFAULT 1 CHECK (version_doc > 0),
    reemplaza_documento_id uuid,
    subido_por             uuid NOT NULL,
    subido_en              timestamptz NOT NULL DEFAULT now(),
    UNIQUE (bufete_id, documento_id),
    FOREIGN KEY (bufete_id, cliente_id) REFERENCES portal.cliente (bufete_id, cliente_id),
    FOREIGN KEY (bufete_id, subido_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, reemplaza_documento_id) REFERENCES portal.documento (bufete_id, documento_id),
    CHECK (vence_en IS NULL OR emitido_en IS NULL OR vence_en >= emitido_en),
    CHECK (estado_seguridad <> 'RECHAZADO' OR length(trim(COALESCE(motivo_rechazo, ''))) > 0)
);
CREATE INDEX ix_documento_cliente_tipo ON portal.documento (bufete_id, cliente_id, tipo_documento_id);
-- Solo para detectar duplicados DENTRO del cliente; sin UNIQUE ni indice global por hash.
CREATE INDEX ix_documento_cliente_sha ON portal.documento (bufete_id, cliente_id, sha256);
CREATE INDEX ix_documento_estado ON portal.documento (bufete_id, estado_seguridad) WHERE estado_seguridad <> 'DISPONIBLE';

-- Contenido inmutable; estado: solo CUARENTENA -> DISPONIBLE | RECHAZADO; el tipo no cambia mientras este en uso.
CREATE FUNCTION portal.tg_documento_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF (NEW.bufete_id, NEW.cliente_id, NEW.nombre_original, NEW.mime_detectado, NEW.tamano_bytes, NEW.sha256,
        NEW.version_doc, NEW.reemplaza_documento_id, NEW.subido_por, NEW.subido_en)
       IS DISTINCT FROM (OLD.bufete_id, OLD.cliente_id, OLD.nombre_original, OLD.mime_detectado, OLD.tamano_bytes,
                         OLD.sha256, OLD.version_doc, OLD.reemplaza_documento_id, OLD.subido_por, OLD.subido_en) THEN
        RAISE EXCEPTION 'DOCUMENTO_INMUTABLE: el contenido y la huella de un documento no se modifican' USING ERRCODE = '55000';
    END IF;
    IF NEW.estado_seguridad <> OLD.estado_seguridad AND OLD.estado_seguridad <> 'CUARENTENA' THEN
        RAISE EXCEPTION 'DOCUMENTO_ESTADO_INVALIDO: solo un documento en cuarentena cambia su estado de seguridad'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.tipo_documento_id IS DISTINCT FROM OLD.tipo_documento_id AND EXISTS (
           SELECT 1 FROM portal.adjunto a WHERE a.bufete_id = OLD.bufete_id AND a.documento_id = OLD.documento_id
              AND a.estado <> 'RETIRADO') THEN
        RAISE EXCEPTION 'DOCUMENTO_EN_USO: el tipo no cambia mientras el documento este adjunto a un requisito'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

-- ===== documento_blob (tabla aparte: los listados nunca cargan el BYTEA) =====
CREATE TABLE portal.documento_blob (
    documento_id uuid PRIMARY KEY,
    bufete_id    uuid NOT NULL,
    contenido    bytea NOT NULL CHECK (octet_length(contenido) > 0 AND octet_length(contenido) <= 26214400),
    FOREIGN KEY (bufete_id, documento_id) REFERENCES portal.documento (bufete_id, documento_id)
);

-- Solo se purga el contenido de un documento RECHAZADO (no se conserva material malicioso). Retencion general: F9.
CREATE FUNCTION portal.tg_documento_blob_purga() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM portal.documento d WHERE d.bufete_id = OLD.bufete_id AND d.documento_id = OLD.documento_id
                      AND d.estado_seguridad = 'RECHAZADO') THEN
        RAISE EXCEPTION 'DOCUMENTO_INMUTABLE: solo se purga el contenido de un documento rechazado' USING ERRCODE = '55000';
    END IF;
    RETURN OLD;
END
$$;
CREATE TRIGGER tg_documento_blob_a_purga
    BEFORE DELETE ON portal.documento_blob
    FOR EACH ROW EXECUTE FUNCTION portal.tg_documento_blob_purga();

-- ===== adjunto =====
CREATE TABLE portal.adjunto (
    adjunto_id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id            uuid NOT NULL,
    version_id           uuid NOT NULL,
    requisito_id         uuid NOT NULL,
    documento_id         uuid NOT NULL,
    estado               text NOT NULL DEFAULT 'EN_REVISION'
                         CHECK (estado IN ('EN_REVISION', 'ACEPTADO', 'OBSERVADO', 'VENCIDO', 'RETIRADO')),
    -- Un adjunto recibido tiene coincidencia NULA ("sin comprobar"); nunca true/false por la sola carga (HU-061, D06).
    coincide             boolean CHECK (coincide IS NULL),
    origen               text NOT NULL CHECK (origen IN ('CARGA_NUEVA', 'REUTILIZADO')),
    reemplaza_adjunto_id uuid,
    observacion          text,
    revisado_por         uuid,
    revisado_en          timestamptz,
    creado_por           uuid NOT NULL,
    creado_en            timestamptz NOT NULL DEFAULT now(),
    retirado_por         uuid,
    retirado_en          timestamptz,
    UNIQUE (bufete_id, adjunto_id),
    FOREIGN KEY (bufete_id, version_id) REFERENCES portal.expediente_version (bufete_id, version_id),
    FOREIGN KEY (bufete_id, requisito_id) REFERENCES portal.requisito_expediente (bufete_id, requisito_id),
    FOREIGN KEY (bufete_id, documento_id) REFERENCES portal.documento (bufete_id, documento_id),
    FOREIGN KEY (bufete_id, reemplaza_adjunto_id) REFERENCES portal.adjunto (bufete_id, adjunto_id),
    FOREIGN KEY (bufete_id, creado_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, revisado_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, retirado_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK ((estado = 'RETIRADO') = (retirado_en IS NOT NULL))
);
-- Un solo adjunto activo por requisito.
CREATE UNIQUE INDEX ux_adjunto_activo ON portal.adjunto (requisito_id) WHERE estado <> 'RETIRADO';
CREATE INDEX ix_adjunto_version ON portal.adjunto (bufete_id, version_id);
CREATE INDEX ix_adjunto_documento ON portal.adjunto (bufete_id, documento_id);

-- Estado del requisito a partir de su adjunto activo (y de si aplica). Lo usan el trigger y el motor de formularios.
CREATE FUNCTION portal.fn_recalcular_estado_requisito(p_requisito uuid) RETURNS void
    LANGUAGE sql
    AS $$
    UPDATE portal.requisito_expediente r
       SET estado = CASE
               WHEN NOT r.aplica THEN 'NO_APLICA'
               WHEN a.estado IS NULL THEN 'SIN_EVIDENCIA'
               WHEN a.estado = 'ACEPTADO' THEN 'ACEPTADO'
               WHEN a.estado = 'OBSERVADO' THEN 'OBSERVADO'
               ELSE 'EN_REVISION' END
      FROM (SELECT (SELECT x.estado FROM portal.adjunto x
                     WHERE x.requisito_id = p_requisito AND x.estado <> 'RETIRADO') AS estado) a
     WHERE r.requisito_id = p_requisito
$$;

CREATE FUNCTION portal.tg_adjunto_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_estado_version text;
    v_cliente        uuid;
    v_seguridad      text;
    v_tipo_doc       smallint;
    v_cliente_doc    uuid;
    v_tipo_req       smallint;
    v_tipo_def       text;
BEGIN
    SELECT ev.estado, e.cliente_id INTO v_estado_version, v_cliente
      FROM portal.expediente_version ev
      JOIN portal.expediente e ON e.bufete_id = ev.bufete_id AND e.expediente_id = ev.expediente_id
     WHERE ev.bufete_id = NEW.bufete_id AND ev.version_id = NEW.version_id;
    IF TG_OP = 'INSERT' THEN
        IF FOUND THEN
            IF v_estado_version <> 'BORRADOR' THEN
                RAISE EXCEPTION 'VERSION_INMUTABLE: una version que no es borrador no admite nuevos adjuntos' USING ERRCODE = '55000';
            END IF;
            SELECT rd.tipo, rd.tipo_documento_id INTO v_tipo_def, v_tipo_req
              FROM portal.requisito_expediente re
              JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
             WHERE re.bufete_id = NEW.bufete_id AND re.requisito_id = NEW.requisito_id AND re.version_id = NEW.version_id;
            IF NOT FOUND OR v_tipo_def <> 'DOCUMENTO' THEN
                RAISE EXCEPTION 'ADJUNTO_INCOHERENTE: el requisito no es documental o no pertenece a la version' USING ERRCODE = '23514';
            END IF;
            SELECT d.cliente_id, d.tipo_documento_id, d.estado_seguridad INTO v_cliente_doc, v_tipo_doc, v_seguridad
              FROM portal.documento d WHERE d.bufete_id = NEW.bufete_id AND d.documento_id = NEW.documento_id;
            IF FOUND THEN
                IF v_cliente_doc <> v_cliente THEN
                    RAISE EXCEPTION 'DOCUMENTO_OTRO_CLIENTE: el documento pertenece a otro cliente' USING ERRCODE = '23514';
                END IF;
                IF v_tipo_doc <> v_tipo_req THEN
                    RAISE EXCEPTION 'ADJUNTO_INCOHERENTE: el tipo del documento no coincide con el del requisito' USING ERRCODE = '23514';
                END IF;
                IF v_seguridad = 'RECHAZADO' THEN
                    RAISE EXCEPTION 'DOCUMENTO_NO_DISPONIBLE: un documento rechazado no se adjunta' USING ERRCODE = '23514';
                END IF;
            END IF;
        END IF;
        RETURN NEW;
    END IF;
    IF (NEW.bufete_id, NEW.version_id, NEW.requisito_id, NEW.documento_id, NEW.origen, NEW.reemplaza_adjunto_id,
        NEW.creado_por, NEW.creado_en)
       IS DISTINCT FROM (OLD.bufete_id, OLD.version_id, OLD.requisito_id, OLD.documento_id, OLD.origen,
                         OLD.reemplaza_adjunto_id, OLD.creado_por, OLD.creado_en) THEN
        RAISE EXCEPTION 'ADJUNTO_INMUTABLE: el vinculo de un adjunto no se modifica' USING ERRCODE = '55000';
    END IF;
    IF NEW.estado <> OLD.estado THEN
        IF NOT ((OLD.estado = 'EN_REVISION' AND NEW.estado IN ('ACEPTADO', 'OBSERVADO', 'VENCIDO', 'RETIRADO'))
                OR (OLD.estado = 'OBSERVADO' AND NEW.estado IN ('EN_REVISION', 'VENCIDO', 'RETIRADO'))
                OR (OLD.estado = 'ACEPTADO' AND NEW.estado IN ('VENCIDO', 'RETIRADO'))
                OR (OLD.estado = 'VENCIDO' AND NEW.estado IN ('EN_REVISION', 'RETIRADO'))) THEN
            RAISE EXCEPTION 'ADJUNTO_TRANSICION_INVALIDA: transicion de estado no permitida' USING ERRCODE = '23514';
        END IF;
        IF NEW.estado = 'RETIRADO' AND v_estado_version <> 'BORRADOR' THEN
            RAISE EXCEPTION 'RETIRO_VERSION_REMITIDA: no se retira un adjunto de una version remitida' USING ERRCODE = '55000';
        END IF;
        IF NEW.estado = 'ACEPTADO' THEN
            SELECT d.estado_seguridad INTO v_seguridad
              FROM portal.documento d WHERE d.bufete_id = NEW.bufete_id AND d.documento_id = NEW.documento_id;
            IF v_seguridad IS DISTINCT FROM 'DISPONIBLE' THEN
                RAISE EXCEPTION 'DOCUMENTO_NO_DISPONIBLE: solo se acepta un documento disponible (fuera de cuarentena)'
                    USING ERRCODE = '23514';
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_adjunto_a_validar
    BEFORE INSERT OR UPDATE ON portal.adjunto
    FOR EACH ROW EXECUTE FUNCTION portal.tg_adjunto_validar();

CREATE FUNCTION portal.tg_adjunto_requisito() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    PERFORM portal.fn_recalcular_estado_requisito(NEW.requisito_id);
    RETURN NULL;
END
$$;
CREATE TRIGGER tg_adjunto_a_requisito
    AFTER INSERT OR UPDATE OF estado ON portal.adjunto
    FOR EACH ROW EXECUTE FUNCTION portal.tg_adjunto_requisito();

CREATE TRIGGER tg_documento_a_validar
    BEFORE UPDATE ON portal.documento
    FOR EACH ROW EXECUTE FUNCTION portal.tg_documento_validar();

-- ===== Soporte documental de poder y autorizacion (FK compuestas + coherencia de cliente y tipo) =====
ALTER TABLE portal.representacion
    ADD FOREIGN KEY (bufete_id, documento_id) REFERENCES portal.documento (bufete_id, documento_id);
ALTER TABLE portal.autorizacion_consulta
    ADD FOREIGN KEY (bufete_id, evidencia_documento_id) REFERENCES portal.documento (bufete_id, documento_id);

CREATE FUNCTION portal.tg_soporte_documental() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_doc     uuid;
    v_tipo    text;
    v_cliente uuid;
    v_seg     text;
BEGIN
    IF TG_TABLE_NAME = 'representacion' THEN
        v_doc := NEW.documento_id;
        v_tipo := 'PODER_REPRESENTACION';
    ELSE
        v_doc := NEW.evidencia_documento_id;
        v_tipo := 'EVIDENCIA_AUTORIZACION';
    END IF;
    IF v_doc IS NULL THEN
        RETURN NEW;
    END IF;
    SELECT d.cliente_id, d.estado_seguridad INTO v_cliente, v_seg
      FROM portal.documento d
      JOIN catalogo.tipo_documento t ON t.tipo_documento_id = d.tipo_documento_id
     WHERE d.bufete_id = NEW.bufete_id AND d.documento_id = v_doc AND t.codigo = v_tipo;
    IF NOT FOUND OR v_cliente <> NEW.cliente_id OR v_seg = 'RECHAZADO' THEN
        RAISE EXCEPTION 'DOCUMENTO_INCOHERENTE: el soporte debe ser un documento del mismo cliente y del tipo % no rechazado', v_tipo
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_representacion_a_documento
    BEFORE INSERT OR UPDATE OF documento_id ON portal.representacion
    FOR EACH ROW EXECUTE FUNCTION portal.tg_soporte_documental();
CREATE TRIGGER tg_autorizacion_a_documento
    BEFORE INSERT ON portal.autorizacion_consulta
    FOR EACH ROW EXECUTE FUNCTION portal.tg_soporte_documental();

-- ===== Relacion de acceso al documento (misma idea que fn_nivel_cliente / fn_nivel_expediente) =====
-- CLIENTE: titular o delegado de todo el cliente. EXPEDIENTE: prepara algun caso donde el documento esta adjunto.
-- REVISION: revisor asignado de un caso con el documento adjunto. PODER: registro o representado por el poder.
-- PODER_REVISION: revisor independiente de un poder pendiente (o que ya decidio).
CREATE FUNCTION portal.fn_nivel_documento(p_doc uuid) RETURNS text
    LANGUAGE sql STABLE
    AS $$
    SELECT CASE
             WHEN portal.fn_nivel_cliente(d.cliente_id) IN ('TITULAR', 'DELEGADO') THEN 'CLIENTE'
             WHEN EXISTS (SELECT 1 FROM portal.adjunto a
                            JOIN portal.expediente_version v ON v.bufete_id = a.bufete_id AND v.version_id = a.version_id
                           WHERE a.bufete_id = d.bufete_id AND a.documento_id = d.documento_id
                             AND portal.fn_nivel_expediente(v.expediente_id)
                                 IN ('TITULAR', 'RESPONSABLE', 'DELEGADO', 'DELEGADO_EXPEDIENTE'))
                  THEN 'EXPEDIENTE'
             WHEN EXISTS (SELECT 1 FROM portal.adjunto a
                            JOIN portal.expediente_version v ON v.bufete_id = a.bufete_id AND v.version_id = a.version_id
                           WHERE a.bufete_id = d.bufete_id AND a.documento_id = d.documento_id
                             AND portal.fn_nivel_expediente(v.expediente_id) = 'REVISOR')
                  THEN 'REVISION'
             WHEN EXISTS (SELECT 1 FROM portal.representacion r
                           WHERE r.bufete_id = d.bufete_id AND r.documento_id = d.documento_id
                             AND portal.ctx_usuario() IN (r.registrada_por, r.abogado_id))
                  THEN 'PODER'
             WHEN EXISTS (SELECT 1 FROM portal.representacion r
                           WHERE r.bufete_id = d.bufete_id AND r.documento_id = d.documento_id
                             AND portal.ctx_usuario() NOT IN (r.registrada_por, r.abogado_id)
                             AND EXISTS (SELECT 1 FROM portal.miembro_rol mr
                                          WHERE mr.usuario_id = portal.ctx_usuario() AND mr.rol = 'REVISOR')
                             AND (r.estado = 'EN_REVISION'
                                  OR EXISTS (SELECT 1 FROM portal.decision_representacion dr
                                              WHERE dr.bufete_id = r.bufete_id AND dr.representacion_id = r.representacion_id
                                                AND dr.revisor_id = portal.ctx_usuario())))
                  THEN 'PODER_REVISION'
             ELSE NULL
           END
      FROM portal.documento d
     WHERE d.documento_id = p_doc AND d.bufete_id = portal.ctx_bufete()
$$;

CREATE FUNCTION portal.fn_acceso_documento(p_doc uuid) RETURNS boolean
    LANGUAGE sql STABLE
    AS $$ SELECT COALESCE(portal.fn_nivel_documento(p_doc) IS NOT NULL, false) $$;

REVOKE ALL ON FUNCTION portal.fn_vence_efectivo(date, date, smallint), portal.fn_recalcular_estado_requisito(uuid),
    portal.fn_nivel_documento(uuid), portal.fn_acceso_documento(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.fn_vence_efectivo(date, date, smallint), portal.fn_recalcular_estado_requisito(uuid),
    portal.fn_nivel_documento(uuid), portal.fn_acceso_documento(uuid) TO ${app_role};

-- ===== RLS y privilegios minimos =====
SELECT portal.habilitar_rls('portal.documento'::regclass);
SELECT portal.habilitar_rls('portal.documento_blob'::regclass);
SELECT portal.habilitar_rls('portal.adjunto'::regclass);
SELECT portal.permitir_owner('portal.documento'::regclass);
SELECT portal.permitir_owner('portal.documento_blob'::regclass);
SELECT portal.permitir_owner('portal.adjunto'::regclass);

GRANT SELECT, INSERT, UPDATE ON portal.documento TO ${app_role};
-- DELETE solo del contenido (el trigger lo limita a documentos RECHAZADOS); sin UPDATE: el contenido no se reescribe.
GRANT SELECT, INSERT, DELETE ON portal.documento_blob TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.adjunto TO ${app_role};
