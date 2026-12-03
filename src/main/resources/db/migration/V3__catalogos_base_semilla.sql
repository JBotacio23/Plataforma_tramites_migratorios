-- V3 (F2): semilla de catalogos base (parte base de PLANIFICACION 4.8.1). Todo lo normativo queda marcado "A validar".

INSERT INTO catalogo.nacionalidad (nacionalidad_id, iso3, nombre) VALUES
    (1, 'PAN', 'Panameña'), (2, 'COL', 'Colombiana'), (3, 'VEN', 'Venezolana'), (4, 'CRI', 'Costarricense'),
    (5, 'NIC', 'Nicaragüense'), (6, 'HND', 'Hondureña'), (7, 'SLV', 'Salvadoreña'), (8, 'GTM', 'Guatemalteca'),
    (9, 'MEX', 'Mexicana'), (10, 'CUB', 'Cubana'), (11, 'DOM', 'Dominicana'), (12, 'HTI', 'Haitiana'),
    (13, 'ECU', 'Ecuatoriana'), (14, 'PER', 'Peruana'), (15, 'BOL', 'Boliviana'), (16, 'CHL', 'Chilena'),
    (17, 'ARG', 'Argentina'), (18, 'URY', 'Uruguaya'), (19, 'PRY', 'Paraguaya'), (20, 'BRA', 'Brasileña'),
    (21, 'USA', 'Estadounidense'), (22, 'CAN', 'Canadiense'), (23, 'ESP', 'Española'), (24, 'FRA', 'Francesa'),
    (25, 'DEU', 'Alemana'), (26, 'ITA', 'Italiana'), (27, 'PRT', 'Portuguesa'), (28, 'GBR', 'Británica'),
    (29, 'CHN', 'China'), (30, 'TWN', 'Taiwanesa'), (31, 'KOR', 'Surcoreana'), (32, 'JPN', 'Japonesa'),
    (33, 'IND', 'India'), (34, 'ISR', 'Israelí'), (35, 'LBN', 'Libanesa'), (36, 'RUS', 'Rusa'),
    (37, 'UKR', 'Ucraniana'), (38, 'NGA', 'Nigeriana'), (39, 'ZAF', 'Sudafricana'), (40, 'AUS', 'Australiana');

INSERT INTO catalogo.tipo_documento (tipo_documento_id, codigo, nombre, exige_vigencia, vigencia_meses, a_validar) VALUES
    (1, 'PASAPORTE', 'Pasaporte', true, NULL, true),
    (2, 'ANTECEDENTES_PENALES', 'Antecedentes penales', false, NULL, true),
    (3, 'CERT_MATRIMONIO', 'Certificado de matrimonio', false, NULL, true),
    (4, 'CONSTANCIA_PENSION', 'Constancia de pensión', false, NULL, true),
    (5, 'CARTA_MATRICULA', 'Carta de aceptación o matrícula', false, NULL, true),
    (6, 'CERT_DEPOSITO', 'Certificado de depósito', false, NULL, true),
    (7, 'ITINERARIO', 'Itinerario o alojamiento', false, NULL, true),
    (8, 'PRUEBA_PARENTESCO', 'Prueba de parentesco', false, NULL, true),
    (9, 'CONTRATO_LABORAL', 'Contrato laboral', false, NULL, true),
    (10, 'PODER_REPRESENTACION', 'Poder de representación', false, NULL, true),
    (11, 'EVIDENCIA_AUTORIZACION', 'Evidencia de autorización de consulta', false, NULL, true),
    (12, 'OTRO', 'Otro documento', false, NULL, true);

INSERT INTO catalogo.entidad_externa (codigo, nombre, descripcion) VALUES
    ('TE', 'Tribunal Electoral', 'Verificaciones de identidad y vínculo civil (respuesta booleana).'),
    ('CSS', 'Caja de Seguro Social', 'Verificaciones de afiliación y relación laboral (respuesta booleana).'),
    ('RP', 'Registro Público', 'Verificaciones de inscripción y vínculo registral (respuesta booleana).');

-- Estado inicial honesto: sin conexion real. Los secretos se referencian por NOMBRE de variable, nunca por valor.
INSERT INTO catalogo.integracion_config (entidad_codigo, modo, vigencia_dias, timeout_ms, max_intentos, limite_por_minuto, secreto_ref) VALUES
    ('TE', 'SIN_CONEXION', 30, 8000, 3, 30, 'TE_API_KEY'),
    ('CSS', 'SIN_CONEXION', 30, 8000, 3, 30, 'CSS_API_KEY'),
    ('RP', 'SIN_CONEXION', 30, 8000, 3, 30, 'RP_API_KEY');

-- Aviso de privacidad v1.0: texto de demostracion (A validar con asesoria legal) y su huella SHA-256.
INSERT INTO catalogo.aviso_privacidad (version, texto, hash_sha256, vigente_desde)
SELECT 'v1.0',
       t.texto,
       digest(convert_to(t.texto, 'UTF8'), 'sha256'),
       DATE '2026-01-01'
FROM (SELECT 'AVISO DE PRIVACIDAD (DEMOSTRACIÓN, A VALIDAR). El bufete trata los datos personales de sus clientes únicamente '
          || 'para preparar y dar seguimiento a trámites migratorios, con autorización previa registrada, datos mínimos y '
          || 'consultas a entidades limitadas a respuestas de sí/no. Este texto no ha sido revisado por asesoría legal.' AS texto) t;

-- Planes sin precios (G-26). Politica de licencia vencida por defecto: solo lectura (G-11).
INSERT INTO catalogo.plan_licencia (plan_id, codigo, nombre, descripcion, max_miembros, politica_vencida, gracia_dias, activo) VALUES
    (1, 'ESENCIAL', 'Esencial', 'Para bufetes pequeños: cartera, expedientes y formularios.', 5, 'SOLO_LECTURA', NULL, true),
    (2, 'PROFESIONAL', 'Profesional', 'Equipo completo con revisión independiente y verificaciones.', 25, 'SOLO_LECTURA', NULL, true),
    (3, 'INSTITUCIONAL', 'Institucional', 'Sin límite de integrantes y soporte prioritario.', NULL, 'SOLO_LECTURA', NULL, true);
