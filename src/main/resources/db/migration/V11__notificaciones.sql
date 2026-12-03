-- V11 (F4): avisos dentro del portal (HU-030). Deduplicados por (usuario, clave_dedup): un mismo evento no se repite.
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

CREATE TABLE portal.notificacion (
    notificacion_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id       uuid NOT NULL,
    usuario_id      uuid NOT NULL,
    tipo            text NOT NULL CHECK (tipo IN ('PLAZO_CERCANO', 'ASIGNACION', 'REVISION_SOLICITADA', 'DECISION_REVISION',
                                                  'PODER_PENDIENTE', 'COMPROBACION_CADUCADA', 'CUARENTENA', 'LICENCIA',
                                                  'SISTEMA')),
    titulo          text NOT NULL CHECK (length(trim(titulo)) > 0),
    cuerpo          text,
    ref_tipo        text,
    ref_id          uuid,
    clave_dedup     text NOT NULL CHECK (length(trim(clave_dedup)) > 0),
    leida_en        timestamptz,
    creada_en       timestamptz NOT NULL DEFAULT now(),
    UNIQUE (usuario_id, clave_dedup),
    FOREIGN KEY (bufete_id, usuario_id) REFERENCES portal.miembro (bufete_id, usuario_id)
);
CREATE INDEX ix_notificacion_usuario ON portal.notificacion (bufete_id, usuario_id, creada_en DESC);
CREATE INDEX ix_notificacion_no_leida ON portal.notificacion (bufete_id, usuario_id) WHERE leida_en IS NULL;

SELECT portal.habilitar_rls('portal.notificacion'::regclass);
SELECT portal.permitir_owner('portal.notificacion'::regclass);

-- DELETE permitido solo aqui (retencion de avisos, F9); sin UPDATE de contenido salvo leida_en (lo controla el servicio).
GRANT SELECT, INSERT, UPDATE, DELETE ON portal.notificacion TO ${app_role};
