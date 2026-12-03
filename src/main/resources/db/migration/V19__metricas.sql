-- V19 (Sprint 9, HU-N01 = HU-137..143): metricas del problema. Linea base registrada por el bufete y bitacora de
-- exportaciones. Los indicadores se CALCULAN en el servicio con consultas filtradas por bufete y RLS sobre las tablas de
-- origen (expediente_hito, decision_revision, adjunto, consulta_externa). No se crean vistas: una vista sin
-- security_invoker se ejecutaria como el duenio (que tiene politica p_owner sin filtro) y mezclaria bufetes.
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

-- HU-137: linea base del proceso previo. Sin muestra no hay tiempo: nunca se guarda un tiempo inventado.
CREATE TABLE portal.linea_base (
    linea_base_id      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id          uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    periodo_desde      date NOT NULL,
    periodo_hasta      date NOT NULL,
    muestra            int  NOT NULL CHECK (muestra >= 0),
    metodo             text NOT NULL CHECK (length(trim(metodo)) BETWEEN 10 AND 2000),
    tiempo_mediano_min numeric(12, 2) CHECK (tiempo_mediano_min IS NULL OR tiempo_mediano_min >= 0),
    observaciones      text CHECK (observaciones IS NULL OR length(observaciones) <= 2000),
    registrada_por     uuid NOT NULL,
    registrada_en      timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (bufete_id, registrada_por) REFERENCES portal.miembro (bufete_id, usuario_id),
    CHECK (periodo_hasta >= periodo_desde),
    CHECK (tiempo_mediano_min IS NULL OR muestra > 0)
);
CREATE INDEX ix_linea_base_bufete ON portal.linea_base (bufete_id, registrada_en DESC);

-- HU-143: cada exportacion queda registrada (quien, que, con que filtros). Nunca guarda el contenido exportado.
CREATE TABLE portal.exportacion_log (
    exportacion_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id      uuid NOT NULL REFERENCES portal.bufete (bufete_id),
    usuario_id     uuid NOT NULL,
    tipo           text NOT NULL
                   CHECK (tipo IN ('PREPARACION', 'SUBSANACIONES', 'REUTILIZACION', 'DISPONIBILIDAD', 'COMPARACION')),
    formato        text NOT NULL CHECK (formato IN ('CSV', 'JSON')),
    filtros        jsonb NOT NULL DEFAULT '{}'::jsonb,
    creado_en      timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (bufete_id, usuario_id) REFERENCES portal.miembro (bufete_id, usuario_id)
);
CREATE INDEX ix_exportacion_bufete ON portal.exportacion_log (bufete_id, creado_en DESC);

SELECT portal.habilitar_rls('portal.linea_base'::regclass);
SELECT portal.permitir_owner('portal.linea_base'::regclass);
SELECT portal.habilitar_rls('portal.exportacion_log'::regclass);
SELECT portal.permitir_owner('portal.exportacion_log'::regclass);

-- Solo alta y lectura: la linea base y la bitacora de exportaciones no se editan ni se borran.
GRANT SELECT, INSERT ON portal.linea_base TO ${app_role};
GRANT SELECT, INSERT ON portal.exportacion_log TO ${app_role};
