-- V20 (Sprint 9): privacidad (HU-N02 = HU-125 retencion, HU-126 solicitudes de derechos) e incidentes de seguridad
-- (HU-128). Ley 81 de 2019: los plazos legales se marcan "a validar" con asesoria legal; no hay valores por defecto.
-- Ninguna tabla admite DELETE desde la aplicacion; la auditoria nunca se borra.
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

-- HU-125: politica de retencion por tipo de dato. Distingue borrado, obligacion de conservacion y anonimizacion.
CREATE TABLE portal.retencion_politica (
    politica_id    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id      uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    tipo_dato      text NOT NULL
                   CHECK (tipo_dato IN ('CLIENTE_ARCHIVADO', 'EXPEDIENTE_CERRADO', 'DOCUMENTO', 'NOTIFICACION', 'SESION')),
    accion         text NOT NULL CHECK (accion IN ('BORRAR', 'CONSERVAR_LEGAL', 'ANONIMIZAR')),
    plazo_meses    int CHECK (plazo_meses IS NULL OR plazo_meses BETWEEN 1 AND 600),
    base_legal     text CHECK (base_legal IS NULL OR length(base_legal) <= 1000),
    a_validar      boolean NOT NULL DEFAULT true,
    revision       int NOT NULL DEFAULT 1 CHECK (revision > 0),
    actualizada_por uuid NOT NULL,
    actualizada_en timestamptz NOT NULL DEFAULT now(),
    UNIQUE (bufete_id, tipo_dato),
    FOREIGN KEY (bufete_id, actualizada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    -- Borrar o anonimizar exige un plazo; conservar por obligacion legal puede ser indefinido.
    CHECK (accion = 'CONSERVAR_LEGAL' OR plazo_meses IS NOT NULL)
);

-- HU-125: cada simulacro o ejecucion deja solo conteos, nunca contenido.
CREATE TABLE portal.retencion_ejecucion (
    ejecucion_id  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id     uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    simulacro     boolean NOT NULL,
    resumen       jsonb NOT NULL,
    ejecutada_por uuid NOT NULL,
    ejecutada_en  timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (bufete_id, ejecutada_por) REFERENCES portal.miembro (bufete_id, usuario_id)
);
CREATE INDEX ix_retencion_ejecucion ON portal.retencion_ejecucion (bufete_id, ejecutada_en DESC);

-- HU-126: solicitud de derechos (acceso, rectificacion, cancelacion, oposicion, portabilidad) con plazo y respuesta.
CREATE TABLE portal.solicitud_derechos (
    solicitud_id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id               uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    cliente_id              uuid,
    tipo                    text NOT NULL
                            CHECK (tipo IN ('ACCESO', 'RECTIFICACION', 'CANCELACION', 'OPOSICION', 'PORTABILIDAD')),
    solicitante             text NOT NULL CHECK (length(trim(solicitante)) BETWEEN 3 AND 200),
    legitimacion            text NOT NULL CHECK (length(trim(legitimacion)) BETWEEN 5 AND 1000),
    legitimacion_verificada boolean NOT NULL DEFAULT false,
    recibida_en             date NOT NULL,
    vence_en                date NOT NULL,
    estado                  text NOT NULL DEFAULT 'RECIBIDA'
                            CHECK (estado IN ('RECIBIDA', 'EN_TRAMITE', 'RESPONDIDA', 'RECHAZADA')),
    respuesta               text CHECK (respuesta IS NULL OR length(respuesta) <= 4000),
    respondida_en           timestamptz,
    respondida_por          uuid,
    revision                int NOT NULL DEFAULT 1 CHECK (revision > 0),
    registrada_por          uuid NOT NULL,
    registrada_en           timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (bufete_id, cliente_id) REFERENCES portal.cliente (bufete_id, cliente_id),
    FOREIGN KEY (bufete_id, registrada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, respondida_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK (vence_en >= recibida_en),
    -- Cerrada = con respuesta trazable (quien y cuando). Responder favorablemente exige legitimacion verificada.
    CHECK (estado NOT IN ('RESPONDIDA', 'RECHAZADA')
           OR (length(trim(COALESCE(respuesta, ''))) > 0 AND respondida_en IS NOT NULL AND respondida_por IS NOT NULL)),
    CHECK (estado <> 'RESPONDIDA' OR legitimacion_verificada)
);
CREATE INDEX ix_solicitud_derechos ON portal.solicitud_derechos (bufete_id, estado, vence_en);

-- HU-128: incidente de seguridad. Conserva responsable, impacto, medidas y fechas; la descripcion no debe contener
-- datos personales (lo valida el servicio) para no ampliar la exposicion.
CREATE TABLE portal.incidente_seguridad (
    incidente_id   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id      uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    titulo         text NOT NULL CHECK (length(trim(titulo)) BETWEEN 5 AND 150),
    descripcion    text NOT NULL CHECK (length(trim(descripcion)) BETWEEN 10 AND 4000),
    impacto        text NOT NULL CHECK (impacto IN ('BAJO', 'MEDIO', 'ALTO', 'CRITICO')),
    medidas        text CHECK (medidas IS NULL OR length(medidas) <= 4000),
    responsable_id uuid NOT NULL,
    detectado_en   timestamptz NOT NULL,
    contenido_en   timestamptz,
    cerrado_en     timestamptz,
    estado         text NOT NULL DEFAULT 'ABIERTO' CHECK (estado IN ('ABIERTO', 'CONTENIDO', 'CERRADO')),
    revision       int NOT NULL DEFAULT 1 CHECK (revision > 0),
    registrado_por uuid NOT NULL,
    registrado_en  timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (bufete_id, responsable_id) REFERENCES portal.miembro (bufete_id, usuario_id),
    FOREIGN KEY (bufete_id, registrado_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK (contenido_en IS NULL OR contenido_en >= detectado_en),
    CHECK (cerrado_en IS NULL OR cerrado_en >= detectado_en),
    CHECK (estado = 'ABIERTO' OR contenido_en IS NOT NULL),
    CHECK (estado <> 'CERRADO' OR (cerrado_en IS NOT NULL AND length(trim(COALESCE(medidas, ''))) > 0))
);
CREATE INDEX ix_incidente_seguridad ON portal.incidente_seguridad (bufete_id, estado, detectado_en DESC);

SELECT portal.habilitar_rls('portal.retencion_politica'::regclass);
SELECT portal.permitir_owner('portal.retencion_politica'::regclass);
SELECT portal.habilitar_rls('portal.retencion_ejecucion'::regclass);
SELECT portal.permitir_owner('portal.retencion_ejecucion'::regclass);
SELECT portal.habilitar_rls('portal.solicitud_derechos'::regclass);
SELECT portal.permitir_owner('portal.solicitud_derechos'::regclass);
SELECT portal.habilitar_rls('portal.incidente_seguridad'::regclass);
SELECT portal.permitir_owner('portal.incidente_seguridad'::regclass);

GRANT SELECT, INSERT, UPDATE ON portal.retencion_politica TO ${app_role};
GRANT SELECT, INSERT ON portal.retencion_ejecucion TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.solicitud_derechos TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.incidente_seguridad TO ${app_role};
