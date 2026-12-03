-- V9 (F4): semilla del catalogo de tramites (PLANIFICACION 4.8.1). Cinco modalidades de nucleo (publicadas) y dos de
-- ampliacion (borrador, no creables). TODO queda marcado "A validar": no hay montos minimos legales ni vigencias
-- inventadas, y la fuente es un marcador honesto hasta cargar la ficha oficial vigente del SNM.
-- Esta migracion corre como duenio (p_owner); las versiones se publican AL FINAL, cuando ya tienen su contenido.

CREATE FUNCTION pg_temp.nueva_version(p_modalidad text) RETURNS uuid
    LANGUAGE plpgsql
    AS $$
DECLARE
    v uuid;
BEGIN
    INSERT INTO catalogo.formulario_version (modalidad_id, numero, estado, fuente, fecha_revision, aprobador, a_validar, notas)
    SELECT m.modalidad_id, 1, 'BORRADOR_A_VALIDAR', 'Pendiente: ficha oficial vigente del SNM', DATE '2026-10-20',
           'SEMILLA-DEMO (sin revisión profesional)', true,
           'Configuración de demostración. No constituye interpretación legal; validar contra la ficha oficial del SNM.'
      FROM catalogo.modalidad m WHERE m.codigo = p_modalidad
    RETURNING formulario_version_id INTO v;
    RETURN v;
END
$$;

CREATE FUNCTION pg_temp.sec(p_ver uuid, p_codigo text, p_titulo text, p_orden int) RETURNS void
    LANGUAGE sql
    AS $$ INSERT INTO catalogo.formulario_seccion (formulario_version_id, codigo, titulo, orden)
          VALUES (p_ver, p_codigo, p_titulo, p_orden) $$;

CREATE FUNCTION pg_temp.campo(p_ver uuid, p_sec text, p_clave text, p_etiqueta text, p_tipo text, p_req boolean,
                              p_orden int, p_opts jsonb DEFAULT NULL, p_req_si jsonb DEFAULT NULL,
                              p_vis_si jsonb DEFAULT NULL, p_min numeric DEFAULT NULL, p_regla text DEFAULT NULL,
                              p_ref text DEFAULT NULL, p_unidad text DEFAULT NULL, p_moneda text DEFAULT NULL,
                              p_ayuda text DEFAULT NULL) RETURNS void
    LANGUAGE sql
    AS $$ INSERT INTO catalogo.formulario_campo (formulario_version_id, seccion_id, clave, etiqueta, ayuda, tipo, requerido,
                                                 requerido_si, visible_si, opciones, unidad, min_num, regla_fecha,
                                                 regla_fecha_ref, moneda_campo, orden, a_validar)
          VALUES (p_ver, (SELECT s.seccion_id FROM catalogo.formulario_seccion s
                           WHERE s.formulario_version_id = p_ver AND s.codigo = p_sec),
                  p_clave, p_etiqueta, p_ayuda, p_tipo, p_req, p_req_si, p_vis_si, p_opts, p_unidad, p_min, p_regla,
                  p_ref, p_moneda, p_orden, true) $$;

CREATE FUNCTION pg_temp.req_doc(p_ver uuid, p_codigo text, p_nombre text, p_tipo_doc text, p_orden int,
                                p_aplica_si jsonb DEFAULT NULL, p_vigencia boolean DEFAULT false) RETURNS void
    LANGUAGE sql
    AS $$ INSERT INTO catalogo.requisito_def (formulario_version_id, codigo, nombre, tipo, obligatorio, aplica_si,
                                              tipo_documento_id, exige_vigencia, a_validar, orden)
          VALUES (p_ver, p_codigo, p_nombre, 'DOCUMENTO', true, p_aplica_si,
                  (SELECT t.tipo_documento_id FROM catalogo.tipo_documento t WHERE t.codigo = p_tipo_doc),
                  p_vigencia, true, p_orden) $$;

CREATE FUNCTION pg_temp.req_ver(p_ver uuid, p_codigo text, p_nombre text, p_entidad text, p_vtipo text,
                                p_params text[], p_orden int) RETURNS void
    LANGUAGE sql
    AS $$ INSERT INTO catalogo.requisito_def (formulario_version_id, codigo, nombre, tipo, obligatorio, entidad_codigo,
                                              verificacion_tipo, parametros_campos, a_validar, orden)
          VALUES (p_ver, p_codigo, p_nombre, 'VERIFICACION', true, p_entidad, p_vtipo, p_params, true, p_orden) $$;

-- Seccion COMUN (HU-045): comun a todas las modalidades.
CREATE FUNCTION pg_temp.comun(p_ver uuid) RETURNS void
    LANGUAGE plpgsql
    AS $$
BEGIN
    PERFORM pg_temp.sec(p_ver, 'COMUN', 'Datos del solicitante', 1);
    PERFORM pg_temp.campo(p_ver, 'COMUN', 'nombres', 'Nombres', 'TEXTO', true, 1);
    PERFORM pg_temp.campo(p_ver, 'COMUN', 'apellidos', 'Apellidos', 'TEXTO', true, 2);
    PERFORM pg_temp.campo(p_ver, 'COMUN', 'fecha_nacimiento', 'Fecha de nacimiento', 'FECHA', true, 3,
                          p_regla => 'NO_FUTURA');
    PERFORM pg_temp.campo(p_ver, 'COMUN', 'nacionalidad', 'Nacionalidad', 'PAIS', true, 4);
    PERFORM pg_temp.campo(p_ver, 'COMUN', 'pasaporte_numero', 'Número de pasaporte', 'TEXTO', true, 5);
    PERFORM pg_temp.campo(p_ver, 'COMUN', 'pasaporte_vence', 'Vencimiento del pasaporte', 'FECHA', true, 6,
                          p_regla => 'FUTURA');
    PERFORM pg_temp.campo(p_ver, 'COMUN', 'email', 'Correo electrónico', 'EMAIL', false, 7);
    PERFORM pg_temp.campo(p_ver, 'COMUN', 'telefono', 'Teléfono', 'TELEFONO', false, 8);
    PERFORM pg_temp.campo(p_ver, 'COMUN', 'direccion_panama', 'Dirección en Panamá', 'TEXTO_LARGO', false, 9);
END
$$;

INSERT INTO catalogo.modalidad (modalidad_id, codigo, nombre, descripcion, alcance, es_residencia, orden, activa) VALUES
    (1, 'MATRIMONIO', 'Residencia por matrimonio',
        'Trámite piloto del producto. Requisitos y fuentes por validar contra la ficha oficial.', 'NUCLEO', true, 1, true),
    (2, 'PENSIONADO', 'Residencia como pensionado',
        'Sin monto mínimo legal configurado: el importe se registra tal como lo declara el solicitante.', 'NUCLEO', true, 2, true),
    (3, 'EDUCACION', 'Residencia por estudios',
        'Sin campos laborales. Requisitos y fuentes por validar contra la ficha oficial.', 'NUCLEO', true, 3, true),
    (4, 'SOLVENCIA', 'Residencia por solvencia económica',
        'Campos condicionales según la opción económica elegida. Por validar.', 'NUCLEO', true, 4, true),
    (5, 'VISA_TURISTA', 'Visa de turista',
        'No es una residencia: es una visa de visita temporal. Por validar contra la ficha oficial.', 'NUCLEO', false, 5, true),
    (6, 'DEPENDIENTE_RESIDENTE_PERM', 'Dependiente de residente permanente',
        'Ampliación posterior (F10): visible, no se puede abrir un expediente hasta que se valide y habilite.', 'AMPLIACION', true, 6, true),
    (7, 'PERSONAL_PANAMA_PACIFICO', 'Personal en Panamá Pacífico',
        'Ampliación posterior (F10): visible, no se puede abrir un expediente hasta que se valide y habilite.', 'AMPLIACION', true, 7, true);

DO $seed$
DECLARE
    v uuid;
BEGIN
    -- 1. MATRIMONIO (piloto, G-01)
    v := pg_temp.nueva_version('MATRIMONIO');
    PERFORM pg_temp.comun(v);
    PERFORM pg_temp.sec(v, 'MATRIMONIO', 'Datos del matrimonio', 2);
    PERFORM pg_temp.campo(v, 'MATRIMONIO', 'conyuge_nombre', 'Nombre completo del cónyuge', 'TEXTO', true, 1);
    PERFORM pg_temp.campo(v, 'MATRIMONIO', 'conyuge_documento_id', 'Documento de identidad del cónyuge', 'TEXTO', true, 2);
    PERFORM pg_temp.campo(v, 'MATRIMONIO', 'conyuge_nacionalidad', 'Nacionalidad del cónyuge', 'PAIS', true, 3);
    PERFORM pg_temp.campo(v, 'MATRIMONIO', 'fecha_matrimonio', 'Fecha del matrimonio', 'FECHA', true, 4, p_regla => 'NO_FUTURA');
    PERFORM pg_temp.campo(v, 'MATRIMONIO', 'lugar_matrimonio', 'Lugar del matrimonio', 'TEXTO', true, 5);
    PERFORM pg_temp.campo(v, 'MATRIMONIO', 'pais_matrimonio', 'País del matrimonio', 'PAIS', true, 6);
    PERFORM pg_temp.req_doc(v, 'DOC_PASAPORTE', 'Pasaporte', 'PASAPORTE', 1, NULL, true);
    PERFORM pg_temp.req_doc(v, 'DOC_CERT_MATRIMONIO', 'Certificado de matrimonio', 'CERT_MATRIMONIO', 2);
    PERFORM pg_temp.req_doc(v, 'DOC_ANTECEDENTES', 'Antecedentes penales', 'ANTECEDENTES_PENALES', 3);
    PERFORM pg_temp.req_ver(v, 'VER_TE_IDENTIDAD', 'Tribunal Electoral: identidad del cónyuge', 'TE', 'IDENTIDAD',
                            ARRAY['conyuge_documento_id', 'conyuge_nombre'], 4);
    PERFORM pg_temp.req_ver(v, 'VER_TE_VINCULO', 'Tribunal Electoral: vínculo civil', 'TE', 'VINCULO_CIVIL',
                            ARRAY['conyuge_documento_id', 'fecha_matrimonio'], 5);

    -- 2. PENSIONADO
    v := pg_temp.nueva_version('PENSIONADO');
    PERFORM pg_temp.comun(v);
    PERFORM pg_temp.sec(v, 'PENSIONADO', 'Datos de la pensión', 2);
    PERFORM pg_temp.campo(v, 'PENSIONADO', 'entidad_pensionadora', 'Entidad pensionadora', 'TEXTO', true, 1);
    PERFORM pg_temp.campo(v, 'PENSIONADO', 'pais_pension', 'País de la pensión', 'PAIS', true, 2);
    PERFORM pg_temp.campo(v, 'PENSIONADO', 'tipo_pension', 'Tipo de pensión', 'SELECCION', true, 3,
        p_opts => '[{"valor":"VEJEZ","etiqueta":"Vejez o jubilación"},{"valor":"INVALIDEZ","etiqueta":"Invalidez"},{"valor":"SOBREVIVIENTE","etiqueta":"Sobreviviente"},{"valor":"OTRA","etiqueta":"Otra"}]'::jsonb);
    PERFORM pg_temp.campo(v, 'PENSIONADO', 'pension_moneda', 'Moneda de la pensión', 'SELECCION', true, 4,
        p_opts => '[{"valor":"USD","etiqueta":"Dólar estadounidense"},{"valor":"EUR","etiqueta":"Euro"},{"valor":"OTRA","etiqueta":"Otra"}]'::jsonb);
    PERFORM pg_temp.campo(v, 'PENSIONADO', 'pension_importe_mensual', 'Importe mensual de la pensión', 'MONEDA', true, 5,
        p_min => 0.01, p_moneda => 'pension_moneda',
        p_ayuda => 'Se registra lo declarado. No se aplica ningún mínimo legal hasta validarlo con la fuente oficial.');
    PERFORM pg_temp.campo(v, 'PENSIONADO', 'fecha_inicio_pension', 'Fecha de inicio de la pensión', 'FECHA', true, 6,
        p_regla => 'NO_FUTURA');
    PERFORM pg_temp.req_doc(v, 'DOC_PASAPORTE', 'Pasaporte', 'PASAPORTE', 1, NULL, true);
    PERFORM pg_temp.req_doc(v, 'DOC_CONSTANCIA_PENSION', 'Constancia de pensión', 'CONSTANCIA_PENSION', 2);
    PERFORM pg_temp.req_doc(v, 'DOC_ANTECEDENTES', 'Antecedentes penales', 'ANTECEDENTES_PENALES', 3);

    -- 3. EDUCACION (sin campos laborales, HU-048)
    v := pg_temp.nueva_version('EDUCACION');
    PERFORM pg_temp.comun(v);
    PERFORM pg_temp.sec(v, 'EDUCACION', 'Datos de los estudios', 2);
    PERFORM pg_temp.campo(v, 'EDUCACION', 'institucion', 'Institución educativa', 'TEXTO', true, 1);
    PERFORM pg_temp.campo(v, 'EDUCACION', 'programa', 'Programa de estudios', 'TEXTO', true, 2);
    PERFORM pg_temp.campo(v, 'EDUCACION', 'nivel', 'Nivel', 'SELECCION', true, 3,
        p_opts => '[{"valor":"SECUNDARIA","etiqueta":"Secundaria"},{"valor":"TECNICO","etiqueta":"Técnico"},{"valor":"LICENCIATURA","etiqueta":"Licenciatura"},{"valor":"POSGRADO","etiqueta":"Posgrado"},{"valor":"OTRO","etiqueta":"Otro"}]'::jsonb);
    PERFORM pg_temp.campo(v, 'EDUCACION', 'fecha_inicio_estudios', 'Inicio de estudios', 'FECHA', true, 4);
    PERFORM pg_temp.campo(v, 'EDUCACION', 'fecha_fin_estudios', 'Fin previsto de estudios', 'FECHA', true, 5,
        p_regla => 'NO_ANTERIOR_A_CAMPO', p_ref => 'fecha_inicio_estudios');
    PERFORM pg_temp.campo(v, 'EDUCACION', 'modalidad_estudio', 'Modalidad de estudio', 'SELECCION', true, 6,
        p_opts => '[{"valor":"PRESENCIAL","etiqueta":"Presencial"},{"valor":"VIRTUAL","etiqueta":"Virtual"},{"valor":"MIXTA","etiqueta":"Mixta"}]'::jsonb);
    PERFORM pg_temp.req_doc(v, 'DOC_PASAPORTE', 'Pasaporte', 'PASAPORTE', 1, NULL, true);
    PERFORM pg_temp.req_doc(v, 'DOC_CARTA_MATRICULA', 'Carta de aceptación o matrícula', 'CARTA_MATRICULA', 2);
    PERFORM pg_temp.req_doc(v, 'DOC_ANTECEDENTES', 'Antecedentes penales', 'ANTECEDENTES_PENALES', 3);

    -- 4. SOLVENCIA (campos y requisito condicionales a la opcion economica, HU-049/051)
    v := pg_temp.nueva_version('SOLVENCIA');
    PERFORM pg_temp.comun(v);
    PERFORM pg_temp.sec(v, 'SOLVENCIA', 'Solvencia económica', 2);
    PERFORM pg_temp.campo(v, 'SOLVENCIA', 'opcion_economica', 'Opción económica', 'SELECCION', true, 1,
        p_opts => '[{"valor":"DEPOSITO_PLAZO_FIJO","etiqueta":"Depósito a plazo fijo"},{"valor":"OTRA_CONFIGURADA","etiqueta":"Otra opción configurada"}]'::jsonb);
    PERFORM pg_temp.campo(v, 'SOLVENCIA', 'entidad_bancaria', 'Entidad bancaria', 'TEXTO', false, 2,
        p_req_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb,
        p_vis_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb);
    PERFORM pg_temp.campo(v, 'SOLVENCIA', 'deposito_monto', 'Monto del depósito', 'MONEDA', false, 3,
        p_req_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb,
        p_vis_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb,
        p_min => 0.01, p_moneda => 'deposito_moneda',
        p_ayuda => 'Se registra lo declarado. No se aplica ningún mínimo legal hasta validarlo con la fuente oficial.');
    PERFORM pg_temp.campo(v, 'SOLVENCIA', 'deposito_moneda', 'Moneda del depósito', 'SELECCION', false, 4,
        p_opts => '[{"valor":"USD","etiqueta":"Dólar estadounidense"},{"valor":"EUR","etiqueta":"Euro"},{"valor":"OTRA","etiqueta":"Otra"}]'::jsonb,
        p_req_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb,
        p_vis_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb);
    PERFORM pg_temp.campo(v, 'SOLVENCIA', 'deposito_plazo_meses', 'Plazo del depósito', 'NUMERO', false, 5,
        p_req_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb,
        p_vis_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb,
        p_min => 1, p_unidad => 'meses');
    PERFORM pg_temp.campo(v, 'SOLVENCIA', 'fecha_apertura', 'Fecha de apertura del depósito', 'FECHA', false, 6,
        p_req_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb,
        p_vis_si => '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb,
        p_regla => 'NO_FUTURA');
    PERFORM pg_temp.req_doc(v, 'DOC_PASAPORTE', 'Pasaporte', 'PASAPORTE', 1, NULL, true);
    PERFORM pg_temp.req_doc(v, 'DOC_CERT_DEPOSITO', 'Certificado de depósito', 'CERT_DEPOSITO', 2,
        '{"campo":"opcion_economica","op":"EQ","valor":"DEPOSITO_PLAZO_FIJO"}'::jsonb);
    PERFORM pg_temp.req_doc(v, 'DOC_ANTECEDENTES', 'Antecedentes penales', 'ANTECEDENTES_PENALES', 3);

    -- 5. VISA_TURISTA (es_residencia = false, HU-050)
    v := pg_temp.nueva_version('VISA_TURISTA');
    PERFORM pg_temp.comun(v);
    PERFORM pg_temp.sec(v, 'VISITA', 'Datos de la visita', 2);
    PERFORM pg_temp.campo(v, 'VISITA', 'motivo_visita', 'Motivo de la visita', 'TEXTO_LARGO', true, 1);
    PERFORM pg_temp.campo(v, 'VISITA', 'fecha_prevista_entrada', 'Fecha prevista de entrada', 'FECHA', true, 2,
        p_regla => 'HOY_O_FUTURA');
    PERFORM pg_temp.campo(v, 'VISITA', 'duracion_estancia_dias', 'Duración de la estancia', 'NUMERO', true, 3,
        p_min => 1, p_unidad => 'días');
    PERFORM pg_temp.campo(v, 'VISITA', 'alojamiento_previsto', 'Alojamiento previsto', 'TEXTO_LARGO', true, 4);
    PERFORM pg_temp.req_doc(v, 'DOC_PASAPORTE', 'Pasaporte', 'PASAPORTE', 1, NULL, true);
    PERFORM pg_temp.req_doc(v, 'DOC_ITINERARIO', 'Itinerario o alojamiento', 'ITINERARIO', 2);

    -- 6. DEPENDIENTE_RESIDENTE_PERM (ampliacion; CSS no aplica, HU-075)
    v := pg_temp.nueva_version('DEPENDIENTE_RESIDENTE_PERM');
    PERFORM pg_temp.comun(v);
    PERFORM pg_temp.sec(v, 'DEPENDIENTE', 'Datos del vínculo', 2);
    PERFORM pg_temp.campo(v, 'DEPENDIENTE', 'parentesco', 'Parentesco', 'SELECCION', true, 1,
        p_opts => '[{"valor":"CONYUGE","etiqueta":"Cónyuge"},{"valor":"HIJO","etiqueta":"Hijo o hija"},{"valor":"PADRE","etiqueta":"Padre o madre"},{"valor":"OTRO","etiqueta":"Otro"}]'::jsonb);
    PERFORM pg_temp.campo(v, 'DEPENDIENTE', 'residente_nombre', 'Nombre del residente', 'TEXTO', true, 2);
    PERFORM pg_temp.campo(v, 'DEPENDIENTE', 'residente_documento_id', 'Documento del residente', 'TEXTO', true, 3);
    PERFORM pg_temp.campo(v, 'DEPENDIENTE', 'fecha_vinculo', 'Fecha del vínculo', 'FECHA', true, 4, p_regla => 'NO_FUTURA');
    PERFORM pg_temp.req_doc(v, 'DOC_PASAPORTE', 'Pasaporte', 'PASAPORTE', 1, NULL, true);
    PERFORM pg_temp.req_doc(v, 'DOC_PRUEBA_PARENTESCO', 'Prueba de parentesco', 'PRUEBA_PARENTESCO', 2);
    PERFORM pg_temp.req_doc(v, 'DOC_RESIDENTE', 'Documento del residente', 'OTRO', 3);

    -- 7. PERSONAL_PANAMA_PACIFICO (ampliacion; sin formulario generico, HU-169)
    v := pg_temp.nueva_version('PERSONAL_PANAMA_PACIFICO');
    PERFORM pg_temp.comun(v);
    PERFORM pg_temp.sec(v, 'EMPLEO', 'Datos laborales', 2);
    PERFORM pg_temp.campo(v, 'EMPLEO', 'empleador', 'Empleador', 'TEXTO', true, 1);
    PERFORM pg_temp.campo(v, 'EMPLEO', 'cargo', 'Cargo', 'TEXTO', true, 2);
    PERFORM pg_temp.campo(v, 'EMPLEO', 'fecha_inicio_contrato', 'Inicio del contrato', 'FECHA', true, 3);
    PERFORM pg_temp.campo(v, 'EMPLEO', 'identificador_registral_empleador', 'Identificador registral del empleador',
                          'TEXTO', true, 4);
    PERFORM pg_temp.req_doc(v, 'DOC_PASAPORTE', 'Pasaporte', 'PASAPORTE', 1, NULL, true);
    PERFORM pg_temp.req_doc(v, 'DOC_CONTRATO', 'Contrato laboral', 'CONTRATO_LABORAL', 2);
    PERFORM pg_temp.req_doc(v, 'DOC_ANTECEDENTES', 'Antecedentes penales', 'ANTECEDENTES_PENALES', 3);
    PERFORM pg_temp.req_ver(v, 'VER_CSS_RELACION', 'Caja de Seguro Social: relación laboral', 'CSS', 'RELACION_LABORAL',
                            ARRAY['pasaporte_numero', 'empleador'], 4);
    PERFORM pg_temp.req_ver(v, 'VER_RP_INSCRIPCION', 'Registro Público: inscripción del empleador', 'RP', 'INSCRIPCION',
                            ARRAY['identificador_registral_empleador'], 5);

    -- Publicacion de las cinco modalidades de nucleo (ya con su contenido). Las ampliaciones quedan en borrador.
    UPDATE catalogo.formulario_version fv
       SET estado = 'PUBLICADA', publicada_en = now()
      FROM catalogo.modalidad m
     WHERE m.modalidad_id = fv.modalidad_id AND m.alcance = 'NUCLEO';
END
$seed$;

INSERT INTO catalogo.catalogo_cambio (formulario_version_id, proveedor_id, accion, detalle, fuente, fecha_revision, aprobador)
SELECT fv.formulario_version_id, NULL, 'CREAR', jsonb_build_object('origen', 'semilla V9'),
       fv.fuente, fv.fecha_revision, fv.aprobador
  FROM catalogo.formulario_version fv;
INSERT INTO catalogo.catalogo_cambio (formulario_version_id, proveedor_id, accion, detalle, fuente, fecha_revision, aprobador)
SELECT fv.formulario_version_id, NULL, 'PUBLICAR', jsonb_build_object('origen', 'semilla V9'),
       fv.fuente, fv.fecha_revision, fv.aprobador
  FROM catalogo.formulario_version fv WHERE fv.estado = 'PUBLICADA';
