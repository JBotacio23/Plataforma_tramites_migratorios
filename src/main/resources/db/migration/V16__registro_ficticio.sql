-- V16 (Sprint 6): registro FICTICIO de TE / CSS / RP para los adaptadores simulados. El primer campo del contrato
-- minimo del requisito es la clave; "valores" guarda el resto de los campos en el mismo orden del contrato.
-- Solo datos inventados: no hay ninguna conexion real con las entidades. Si una clave no esta aqui, el adaptador
-- simulado sigue usando la regla determinista por digito (ReglasSimulacion).

CREATE TABLE catalogo.registro_ficticio (
    registro_id       uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    entidad_codigo    text        NOT NULL REFERENCES catalogo.entidad_externa (codigo),
    verificacion_tipo text        NOT NULL CHECK (verificacion_tipo IN ('IDENTIDAD', 'VINCULO_CIVIL', 'AFILIACION',
                                                                        'RELACION_LABORAL', 'INSCRIPCION',
                                                                        'VINCULO_REGISTRAL')),
    clave             text        NOT NULL CHECK (length(trim(clave)) > 0),
    valores           text[]      NOT NULL DEFAULT '{}',
    descripcion       text,
    creado_en         timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX ux_registro_ficticio_clave
    ON catalogo.registro_ficticio (entidad_codigo, verificacion_tipo,
                                   upper(regexp_replace(clave, '[^A-Za-z0-9]', '', 'g')));

-- RLS como el resto del catalogo: lectura abierta; escritura solo con contexto de proveedor.
ALTER TABLE catalogo.registro_ficticio ENABLE ROW LEVEL SECURITY;
ALTER TABLE catalogo.registro_ficticio FORCE ROW LEVEL SECURITY;
CREATE POLICY p_lectura ON catalogo.registro_ficticio FOR SELECT USING (true);
CREATE POLICY p_proveedor_ins ON catalogo.registro_ficticio FOR INSERT WITH CHECK (portal.ctx_es_proveedor());
CREATE POLICY p_proveedor_upd ON catalogo.registro_ficticio FOR UPDATE USING (portal.ctx_es_proveedor())
    WITH CHECK (portal.ctx_es_proveedor());
CREATE POLICY p_proveedor_del ON catalogo.registro_ficticio FOR DELETE USING (portal.ctx_es_proveedor());
SELECT portal.permitir_owner('catalogo.registro_ficticio'::regclass);
GRANT SELECT, INSERT, UPDATE, DELETE ON catalogo.registro_ficticio TO ${app_role};

-- Registros de demostracion (personas, empresas y folios inventados).
INSERT INTO catalogo.registro_ficticio (entidad_codigo, verificacion_tipo, clave, valores, descripcion) VALUES
    ('TE',  'IDENTIDAD',        '8-888-1001',   ARRAY['Cónyuge De Prueba'],                     'Cédula ficticia 1'),
    ('TE',  'IDENTIDAD',        '8-888-1002',   ARRAY['María Fernanda Ríos Pérez'],             'Cédula ficticia 2'),
    ('TE',  'IDENTIDAD',        '8-888-1003',   ARRAY['Carlos Andrés Mendoza Vega'],            'Cédula ficticia 3'),
    ('TE',  'VINCULO_CIVIL',    '8-888-1001',   ARRAY['2025-03-15'],                            'Matrimonio ficticio 1'),
    ('TE',  'VINCULO_CIVIL',    '8-888-1002',   ARRAY['2024-06-21'],                            'Matrimonio ficticio 2'),
    ('CSS', 'RELACION_LABORAL', 'PA-DEMO-5001', ARRAY['Constructora Ficticia del Istmo, S.A.'], 'Relación laboral ficticia'),
    ('RP',  'INSCRIPCION',      '155-DEMO-777', '{}',                                          'Sociedad ficticia inscrita');
