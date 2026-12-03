-- V17 (Sprint 6): modalidad de DEMOSTRACION «Ficha académica». Permite recorrer el flujo completo (formulario, PDF,
-- comprobación con el TE simulado, revisión) sin presentar requisitos inventados como si fueran un trámite oficial
-- de residencia. No es una residencia ni un trámite del SNM. Corre como dueño (p_owner), igual que V9.

INSERT INTO catalogo.modalidad (modalidad_id, codigo, nombre, descripcion, alcance, es_residencia, orden, activa) VALUES
    (8, 'FICHA_ACADEMICA', 'Ficha académica (demostración)',
        'Modalidad académica de demostración, sin valor legal: no es un trámite del SNM. Sirve para probar el recorrido '
        'con datos ficticios.', 'NUCLEO', false, 8, true);

DO $seed$
DECLARE
    v   uuid;
    sec uuid;
BEGIN
    INSERT INTO catalogo.formulario_version (modalidad_id, numero, estado, fuente, fecha_revision, aprobador, a_validar, notas)
    VALUES (8, 1, 'BORRADOR_A_VALIDAR', 'Ficha académica de demostración (Sprint 6). Sin fuente oficial: no es un trámite.',
            DATE '2026-11-07', 'SEMILLA-DEMO (sin revisión profesional)', true,
            'Formulario ficticio para demostrar el flujo. No constituye requisito legal de ningún trámite migratorio.')
    RETURNING formulario_version_id INTO v;

    INSERT INTO catalogo.formulario_seccion (formulario_version_id, codigo, titulo, orden)
    VALUES (v, 'ACADEMICA', 'Ficha académica', 1)
    RETURNING seccion_id INTO sec;

    INSERT INTO catalogo.formulario_campo (formulario_version_id, seccion_id, clave, etiqueta, ayuda, tipo, requerido,
                                           regla_fecha, orden, a_validar) VALUES
        (v, sec, 'nombre_completo', 'Nombre completo', 'Tal como figura en el documento de identidad.', 'TEXTO', true, NULL, 1, true),
        (v, sec, 'documento_id', 'Documento de identidad', 'Cédula o pasaporte (ficticio).', 'TEXTO', true, NULL, 2, true),
        (v, sec, 'institucion', 'Institución educativa', NULL, 'TEXTO', true, NULL, 3, true),
        (v, sec, 'programa', 'Programa o título', NULL, 'TEXTO', true, NULL, 4, true),
        (v, sec, 'fecha_emision', 'Fecha de emisión del título', NULL, 'FECHA', true, 'NO_FUTURA', 5, true);

    INSERT INTO catalogo.requisito_def (formulario_version_id, codigo, nombre, tipo, obligatorio, tipo_documento_id,
                                        exige_vigencia, a_validar, orden)
    SELECT v, 'DOC_RESPALDO', 'Respaldo académico (PDF)', 'DOCUMENTO', true, t.tipo_documento_id, false, true, 1
      FROM catalogo.tipo_documento t WHERE t.codigo = 'OTRO';

    INSERT INTO catalogo.requisito_def (formulario_version_id, codigo, nombre, tipo, obligatorio, entidad_codigo,
                                        verificacion_tipo, parametros_campos, a_validar, orden)
    VALUES (v, 'VER_TE_IDENTIDAD', 'Tribunal Electoral: identidad del titular', 'VERIFICACION', true, 'TE', 'IDENTIDAD',
            ARRAY['documento_id', 'nombre_completo'], true, 2);

    UPDATE catalogo.formulario_version SET estado = 'PUBLICADA', publicada_en = now() WHERE formulario_version_id = v;

    INSERT INTO catalogo.catalogo_cambio (formulario_version_id, proveedor_id, accion, detalle, fuente, fecha_revision, aprobador)
    SELECT fv.formulario_version_id, NULL, a.accion, jsonb_build_object('origen', 'semilla V17'),
           fv.fuente, fv.fecha_revision, fv.aprobador
      FROM catalogo.formulario_version fv, (VALUES ('CREAR'), ('PUBLICAR')) AS a (accion)
     WHERE fv.formulario_version_id = v;
END
$seed$;

-- Registro ficticio para la cliente demo Camila Restrepo Ortiz (DEMO-0001, cartera de abogado1).
INSERT INTO catalogo.registro_ficticio (entidad_codigo, verificacion_tipo, clave, valores, descripcion) VALUES
    ('TE', 'IDENTIDAD', '8-888-1004', ARRAY['Camila Restrepo Ortiz'], 'Cédula ficticia de la cliente demo DEMO-0001');
