-- V14 (F7): verificaciones con entidades externas TE / CSS / RP (HU-072..091; reglas D06, D07).
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).
-- D06: la respuesta es un booleano NULABLE + un estado tecnico. Un fallo de red, un timeout o la ausencia de contrato
-- NUNCA se persisten como "No coincide": el CHECK de coherencia lo hace imposible tambien por SQL directo.
-- D07: cada consulta guarda un hash de los parametros que se transmitieron y la revision de datos; si el abogado edita un
-- parametro, la consulta pasa a INVALIDADA (el historial se conserva). Nada de esto guarda copia de datos de la entidad.

ALTER TABLE catalogo.integracion_config ADD COLUMN actualizado_en timestamptz NOT NULL DEFAULT now();

-- La idempotencia de las comprobaciones reserva la clave antes de llamar a la entidad y la completa despues.
GRANT UPDATE, DELETE ON portal.idempotencia TO ${app_role};

-- ===== consulta_externa =====
CREATE TABLE portal.consulta_externa (
    consulta_id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id              uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    expediente_id          uuid NOT NULL,
    version_id             uuid NOT NULL,
    requisito_id           uuid NOT NULL,
    entidad_codigo         text NOT NULL REFERENCES catalogo.entidad_externa (codigo),
    -- SHA-256 de los parametros minimos transmitidos (nunca los valores).
    parametros_hash        bytea NOT NULL CHECK (octet_length(parametros_hash) = 32),
    datos_revision         int NOT NULL CHECK (datos_revision > 0),
    coincide               boolean,
    estado                 text NOT NULL
                           CHECK (estado IN ('PENDIENTE', 'COINCIDE', 'NO_COINCIDE', 'DESCONOCIDO', 'SIN_CONEXION',
                                             'CADUCADA', 'INVALIDADA')),
    origen                 text NOT NULL CHECK (origen IN ('ENTIDAD', 'SIMULADO', 'MANUAL')),
    referencia             text,
    autorizacion_id        uuid,
    -- Una sola consulta vigente (la ultima) por requisito; las anteriores quedan como historial.
    vigente                boolean NOT NULL DEFAULT true,
    consultada_en          timestamptz NOT NULL DEFAULT now(),
    valida_hasta           date,
    invalidada_en          timestamptz,
    invalidada_motivo      text,
    -- Estado que tenia antes de caducar / invalidarse (el historial no se pierde).
    estado_previo          text,
    fuente_manual          text,
    -- Consulta de la version anterior de la que se copio al abrir una subsanacion (sin volver a transmitir nada).
    copiada_de_consulta_id uuid,
    registrada_por         uuid NOT NULL,
    UNIQUE (bufete_id, consulta_id),
    FOREIGN KEY (bufete_id, expediente_id) REFERENCES portal.expediente (bufete_id, expediente_id),
    FOREIGN KEY (bufete_id, version_id) REFERENCES portal.expediente_version (bufete_id, version_id),
    FOREIGN KEY (bufete_id, requisito_id) REFERENCES portal.requisito_expediente (bufete_id, requisito_id),
    FOREIGN KEY (bufete_id, autorizacion_id) REFERENCES portal.autorizacion_consulta (bufete_id, autorizacion_id),
    FOREIGN KEY (bufete_id, registrada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, copiada_de_consulta_id) REFERENCES portal.consulta_externa (bufete_id, consulta_id),
    -- D06: coincidencia booleana solo con respuesta valida; el resto es NULL (nunca "false" por falta de conexion).
    CHECK ((coincide IS TRUE AND estado = 'COINCIDE')
        OR (coincide IS FALSE AND estado = 'NO_COINCIDE')
        OR (coincide IS NULL AND estado IN ('PENDIENTE', 'DESCONOCIDO', 'SIN_CONEXION', 'CADUCADA', 'INVALIDADA'))),
    -- Manual (HU-083): exige fuente, referencia y actor; solo registra una respuesta definitiva.
    CHECK (origen <> 'MANUAL' OR (length(trim(COALESCE(fuente_manual, ''))) > 0
                                  AND length(trim(COALESCE(referencia, ''))) > 0)),
    CHECK (origen <> 'MANUAL' OR estado IN ('COINCIDE', 'NO_COINCIDE', 'CADUCADA', 'INVALIDADA')),
    -- Toda consulta que no es manual se hizo con autorizacion registrada (HU-040); la copia hereda la de su origen.
    CHECK (origen = 'MANUAL' OR autorizacion_id IS NOT NULL),
    CHECK ((estado = 'INVALIDADA') = (invalidada_en IS NOT NULL)),
    CHECK (estado_previo IS NULL OR estado IN ('CADUCADA', 'INVALIDADA'))
);
CREATE UNIQUE INDEX ux_consulta_vigente ON portal.consulta_externa (requisito_id) WHERE vigente;
CREATE INDEX ix_consulta_version ON portal.consulta_externa (bufete_id, version_id);
CREATE INDEX ix_consulta_expediente ON portal.consulta_externa (bufete_id, expediente_id, consultada_en DESC);
CREATE INDEX ix_consulta_caducidad ON portal.consulta_externa (bufete_id, valida_hasta) WHERE estado = 'COINCIDE' AND vigente;

-- ===== consulta_intento (append-only): cada llamada al conector, sin pasaporte ni datos personales =====
CREATE TABLE portal.consulta_intento (
    intento_id        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id         uuid NOT NULL,
    consulta_id       uuid NOT NULL,
    numero            smallint NOT NULL CHECK (numero > 0),
    correlacion       uuid NOT NULL,
    inicio            timestamptz NOT NULL,
    fin               timestamptz NOT NULL,
    resultado_tecnico text NOT NULL
                      CHECK (resultado_tecnico IN ('OK', 'TIMEOUT', 'ERROR_RED', 'SIN_CONTRATO', 'LIMITE_PROVEEDOR',
                                                   'NO_AUTORIZADO')),
    codigo_error      text,
    simulado          boolean NOT NULL,
    UNIQUE (consulta_id, numero),
    FOREIGN KEY (bufete_id, consulta_id) REFERENCES portal.consulta_externa (bufete_id, consulta_id),
    CHECK (fin >= inicio)
);
CREATE INDEX ix_intento_consulta ON portal.consulta_intento (bufete_id, consulta_id, numero);
CREATE TRIGGER tg_consulta_intento_append_only
    BEFORE UPDATE OR DELETE ON portal.consulta_intento
    FOR EACH ROW EXECUTE FUNCTION portal.tg_append_only();

-- ===== reglas de la consulta (D06, D07, HU-040): se aplican tambien a SQL directo =====
CREATE FUNCTION portal.tg_consulta_validar() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_estado_version text;
    v_exp            uuid;
    v_cliente        uuid;
    v_tipo           text;
    v_entidad        text;
    v_version_req    uuid;
    v_aut_cliente    uuid;
    v_aut_entidades  text[];
    v_aut_revocada   timestamptz;
    v_aut_hasta      date;
BEGIN
    IF TG_OP = 'INSERT' THEN
        SELECT ev.estado, ev.expediente_id, e.cliente_id INTO v_estado_version, v_exp, v_cliente
          FROM portal.expediente_version ev
          JOIN portal.expediente e ON e.bufete_id = ev.bufete_id AND e.expediente_id = ev.expediente_id
         WHERE ev.bufete_id = NEW.bufete_id AND ev.version_id = NEW.version_id;
        IF NOT FOUND THEN
            RETURN NEW;   -- la FK compuesta rechaza lo que no es visible (HU-111)
        END IF;
        IF v_estado_version <> 'BORRADOR' THEN
            RAISE EXCEPTION 'VERSION_INMUTABLE: una version que no es borrador no admite nuevas comprobaciones'
                USING ERRCODE = '55000';
        END IF;
        IF v_exp <> NEW.expediente_id THEN
            RAISE EXCEPTION 'CONSULTA_INCOHERENTE: la version no pertenece al expediente' USING ERRCODE = '23514';
        END IF;
        SELECT rd.tipo, rd.entidad_codigo, re.version_id INTO v_tipo, v_entidad, v_version_req
          FROM portal.requisito_expediente re
          JOIN catalogo.requisito_def rd ON rd.requisito_def_id = re.requisito_def_id
         WHERE re.bufete_id = NEW.bufete_id AND re.requisito_id = NEW.requisito_id;
        IF NOT FOUND OR v_tipo <> 'VERIFICACION' OR v_entidad IS DISTINCT FROM NEW.entidad_codigo
           OR v_version_req <> NEW.version_id THEN
            RAISE EXCEPTION 'CONSULTA_INCOHERENTE: el requisito no es una verificacion de esa entidad en esa version'
                USING ERRCODE = '23514';
        END IF;
        IF NEW.estado NOT IN ('PENDIENTE', 'COINCIDE', 'NO_COINCIDE') THEN
            RAISE EXCEPTION 'CONSULTA_TRANSICION_INVALIDA: una consulta nace pendiente o con respuesta definitiva'
                USING ERRCODE = '23514';
        END IF;
        IF NEW.origen <> 'MANUAL' AND NEW.copiada_de_consulta_id IS NULL THEN
            SELECT a.cliente_id, a.entidades, a.revocada_en, a.vigente_hasta
              INTO v_aut_cliente, v_aut_entidades, v_aut_revocada, v_aut_hasta
              FROM portal.autorizacion_consulta a
             WHERE a.bufete_id = NEW.bufete_id AND a.autorizacion_id = NEW.autorizacion_id;
            IF NOT FOUND OR v_aut_cliente <> v_cliente OR NOT (NEW.entidad_codigo = ANY (v_aut_entidades))
               OR v_aut_revocada IS NOT NULL OR (v_aut_hasta IS NOT NULL AND v_aut_hasta < portal.fn_hoy()) THEN
                RAISE EXCEPTION 'SIN_AUTORIZACION_CONSULTA: no hay una autorizacion de consulta vigente del cliente para la entidad'
                    USING ERRCODE = '23514';
            END IF;
        END IF;
        RETURN NEW;
    END IF;

    -- UPDATE: la identidad de la consulta y lo transmitido no cambian; solo evoluciona el estado.
    IF (NEW.bufete_id, NEW.expediente_id, NEW.version_id, NEW.requisito_id, NEW.entidad_codigo, NEW.parametros_hash,
        NEW.autorizacion_id, NEW.registrada_por, NEW.fuente_manual, NEW.copiada_de_consulta_id)
       IS DISTINCT FROM (OLD.bufete_id, OLD.expediente_id, OLD.version_id, OLD.requisito_id, OLD.entidad_codigo,
                         OLD.parametros_hash, OLD.autorizacion_id, OLD.registrada_por, OLD.fuente_manual,
                         OLD.copiada_de_consulta_id) THEN
        RAISE EXCEPTION 'CONSULTA_INMUTABLE: la identidad y los parametros de una consulta no se modifican'
            USING ERRCODE = '55000';
    END IF;
    IF NEW.datos_revision < OLD.datos_revision OR (NEW.datos_revision > OLD.datos_revision AND NEW.estado = 'INVALIDADA') THEN
        RAISE EXCEPTION 'CONSULTA_INMUTABLE: la revision de datos solo avanza para una consulta que sigue valida'
            USING ERRCODE = '55000';
    END IF;
    IF OLD.origen = 'MANUAL' AND NEW.origen <> 'MANUAL' THEN
        RAISE EXCEPTION 'CONSULTA_INMUTABLE: una comprobacion manual no cambia de origen' USING ERRCODE = '55000';
    END IF;
    IF OLD.vigente = false AND NEW.vigente = true THEN
        RAISE EXCEPTION 'CONSULTA_INMUTABLE: una consulta reemplazada no vuelve a ser la vigente' USING ERRCODE = '55000';
    END IF;
    IF NEW.estado <> OLD.estado THEN
        IF NOT ((OLD.estado = 'PENDIENTE' AND NEW.estado IN ('COINCIDE', 'NO_COINCIDE', 'DESCONOCIDO', 'SIN_CONEXION'))
                OR (OLD.estado IN ('DESCONOCIDO', 'SIN_CONEXION') AND NEW.estado = 'PENDIENTE')
                OR (OLD.estado = 'COINCIDE' AND NEW.estado = 'CADUCADA')
                OR (OLD.estado <> 'INVALIDADA' AND NEW.estado = 'INVALIDADA')) THEN
            RAISE EXCEPTION 'CONSULTA_TRANSICION_INVALIDA: transicion de estado no permitida (% a %)', OLD.estado, NEW.estado
                USING ERRCODE = '23514';
        END IF;
    ELSIF OLD.estado = 'INVALIDADA' AND (NEW.coincide IS DISTINCT FROM OLD.coincide) THEN
        RAISE EXCEPTION 'CONSULTA_INMUTABLE: una consulta invalidada no cambia' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_consulta_a_validar
    BEFORE INSERT OR UPDATE ON portal.consulta_externa
    FOR EACH ROW EXECUTE FUNCTION portal.tg_consulta_validar();

-- ===== estado del requisito segun adjunto activo o, en verificaciones, segun la respuesta vigente =====
-- Verificacion: con respuesta definitiva (coincide / no coincide) hay evidencia; sin ella (pendiente, desconocido, sin
-- conexion, caducada, invalidada o sin consultar) el requisito sigue SIN_EVIDENCIA y bloquea la remision.
CREATE OR REPLACE FUNCTION portal.fn_recalcular_estado_requisito(p_requisito uuid) RETURNS void
    LANGUAGE sql
    AS $$
    UPDATE portal.requisito_expediente r
       SET estado = CASE
               WHEN NOT r.aplica THEN 'NO_APLICA'
               WHEN d.tipo = 'VERIFICACION' THEN
                   CASE WHEN EXISTS (SELECT 1 FROM portal.consulta_externa c
                                      WHERE c.bufete_id = r.bufete_id AND c.requisito_id = r.requisito_id AND c.vigente
                                        AND c.estado IN ('COINCIDE', 'NO_COINCIDE'))
                        THEN 'EN_REVISION' ELSE 'SIN_EVIDENCIA' END
               WHEN a.estado IS NULL THEN 'SIN_EVIDENCIA'
               WHEN a.estado = 'ACEPTADO' THEN 'ACEPTADO'
               WHEN a.estado = 'OBSERVADO' THEN 'OBSERVADO'
               ELSE 'EN_REVISION' END
      FROM catalogo.requisito_def d,
           (SELECT (SELECT x.estado FROM portal.adjunto x
                     WHERE x.requisito_id = p_requisito AND x.estado <> 'RETIRADO') AS estado) a
     WHERE r.requisito_id = p_requisito AND d.requisito_def_id = r.requisito_def_id
$$;

CREATE FUNCTION portal.tg_consulta_requisito() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    PERFORM portal.fn_recalcular_estado_requisito(NEW.requisito_id);
    RETURN NULL;
END
$$;
CREATE TRIGGER tg_consulta_a_requisito
    AFTER INSERT OR UPDATE OF estado, vigente ON portal.consulta_externa
    FOR EACH ROW EXECUTE FUNCTION portal.tg_consulta_requisito();

-- ===== RLS y privilegios minimos (sin DELETE) =====
SELECT portal.habilitar_rls('portal.consulta_externa'::regclass);
SELECT portal.habilitar_rls('portal.consulta_intento'::regclass);
SELECT portal.permitir_owner('portal.consulta_externa'::regclass);
SELECT portal.permitir_owner('portal.consulta_intento'::regclass);

GRANT SELECT, INSERT, UPDATE ON portal.consulta_externa TO ${app_role};
GRANT SELECT, INSERT ON portal.consulta_intento TO ${app_role};
