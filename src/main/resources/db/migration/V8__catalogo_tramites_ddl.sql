-- V8 (F4): catalogo de tramites del proveedor (esquema catalogo): modalidades, versiones de formulario, secciones,
-- campos, requisitos y bitacora de cambios (HU-043, 044, 056, 057). Sin bufete_id: lectura para todos (los borradores
-- solo los ve el proveedor, salvo las ampliaciones, que son visibles con su insignia); escritura solo del proveedor.
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

CREATE TABLE catalogo.modalidad (
    modalidad_id  smallint PRIMARY KEY,
    codigo        text     NOT NULL UNIQUE,
    nombre        text     NOT NULL,
    descripcion   text,
    alcance       text     NOT NULL CHECK (alcance IN ('NUCLEO', 'AMPLIACION')),
    -- false para la visa de turista: la UI nunca la rotula "residencia" (HU-050).
    es_residencia boolean  NOT NULL,
    orden         smallint NOT NULL,
    activa        boolean  NOT NULL DEFAULT true
);

CREATE TABLE catalogo.formulario_version (
    formulario_version_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    modalidad_id          smallint NOT NULL REFERENCES catalogo.modalidad (modalidad_id),
    numero                int      NOT NULL CHECK (numero > 0),
    estado                text     NOT NULL DEFAULT 'BORRADOR_A_VALIDAR'
                          CHECK (estado IN ('BORRADOR_A_VALIDAR', 'PUBLICADA', 'RETIRADA')),
    fuente                text,
    fuente_url            text,
    fecha_revision        date,
    aprobador             text,
    a_validar             boolean  NOT NULL DEFAULT true,
    publicada_en          timestamptz,
    notas                 text,
    creado_en             timestamptz NOT NULL DEFAULT now(),
    creado_por            uuid,
    UNIQUE (modalidad_id, numero),
    -- HU-057: publicar exige fuente, fecha de revision y aprobador.
    CHECK (estado <> 'PUBLICADA'
           OR (fuente IS NOT NULL AND length(trim(fuente)) > 0 AND fecha_revision IS NOT NULL
               AND aprobador IS NOT NULL AND length(trim(aprobador)) > 0)),
    CHECK ((estado = 'PUBLICADA') = (publicada_en IS NOT NULL) OR estado = 'RETIRADA')
);
-- Una sola version publicada por modalidad.
CREATE UNIQUE INDEX ux_formulario_publicada ON catalogo.formulario_version (modalidad_id) WHERE estado = 'PUBLICADA';

CREATE TABLE catalogo.formulario_seccion (
    seccion_id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    formulario_version_id uuid     NOT NULL REFERENCES catalogo.formulario_version (formulario_version_id),
    codigo                text     NOT NULL CHECK (length(trim(codigo)) > 0),
    titulo                text     NOT NULL,
    orden                 smallint NOT NULL,
    UNIQUE (formulario_version_id, codigo),
    UNIQUE (formulario_version_id, seccion_id)
);

CREATE TABLE catalogo.formulario_campo (
    campo_id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    formulario_version_id uuid     NOT NULL,
    seccion_id            uuid     NOT NULL,
    clave                 text     NOT NULL CHECK (clave ~ '^[a-z][a-z0-9_]{1,59}$'),
    etiqueta              text     NOT NULL,
    ayuda                 text,
    tipo                  text     NOT NULL CHECK (tipo IN ('TEXTO', 'TEXTO_LARGO', 'NUMERO', 'MONEDA', 'FECHA', 'SELECCION',
                                                           'MULTISELECCION', 'BOOLEANO', 'PAIS', 'TELEFONO', 'EMAIL')),
    requerido             boolean  NOT NULL DEFAULT false,
    requerido_si          jsonb,
    visible_si            jsonb,
    opciones              jsonb,
    unidad                text,
    min_num               numeric,
    max_num               numeric,
    regla_fecha           text     CHECK (regla_fecha IN ('NO_FUTURA', 'FUTURA', 'HOY_O_FUTURA', 'NO_ANTERIOR_A_CAMPO')),
    regla_fecha_ref       text,
    moneda_campo          text,
    orden                 smallint NOT NULL,
    a_validar             boolean  NOT NULL DEFAULT true,
    UNIQUE (formulario_version_id, clave),
    -- El campo pertenece a una seccion de la MISMA version.
    FOREIGN KEY (formulario_version_id, seccion_id)
        REFERENCES catalogo.formulario_seccion (formulario_version_id, seccion_id),
    CHECK (min_num IS NULL OR max_num IS NULL OR min_num <= max_num),
    CHECK (regla_fecha IS DISTINCT FROM 'NO_ANTERIOR_A_CAMPO' OR regla_fecha_ref IS NOT NULL)
);

CREATE TABLE catalogo.requisito_def (
    requisito_def_id      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    formulario_version_id uuid     NOT NULL REFERENCES catalogo.formulario_version (formulario_version_id),
    codigo                text     NOT NULL CHECK (length(trim(codigo)) > 0),
    nombre                text     NOT NULL,
    tipo                  text     NOT NULL CHECK (tipo IN ('DOCUMENTO', 'VERIFICACION')),
    obligatorio           boolean  NOT NULL DEFAULT true,
    aplica_si             jsonb,
    -- Adjunto "por campo" (HU-058).
    campo_clave           text,
    tipo_documento_id     smallint REFERENCES catalogo.tipo_documento (tipo_documento_id),
    exige_vigencia        boolean  NOT NULL DEFAULT false,
    entidad_codigo        text     REFERENCES catalogo.entidad_externa (codigo),
    verificacion_tipo     text     CHECK (verificacion_tipo IN ('IDENTIDAD', 'VINCULO_CIVIL', 'AFILIACION',
                                                                'RELACION_LABORAL', 'INSCRIPCION', 'VINCULO_REGISTRAL')),
    -- Contrato minimo: unicas claves de campo transmisibles a la entidad (HU-072).
    parametros_campos     text[],
    a_validar             boolean  NOT NULL DEFAULT true,
    orden                 smallint NOT NULL,
    UNIQUE (formulario_version_id, codigo),
    CHECK ((tipo = 'DOCUMENTO' AND tipo_documento_id IS NOT NULL AND entidad_codigo IS NULL)
        OR (tipo = 'VERIFICACION' AND entidad_codigo IS NOT NULL AND verificacion_tipo IS NOT NULL
            AND parametros_campos IS NOT NULL))
);

CREATE TABLE catalogo.catalogo_cambio (
    cambio_id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    formulario_version_id uuid NOT NULL REFERENCES catalogo.formulario_version (formulario_version_id),
    proveedor_id          uuid,
    accion                text NOT NULL CHECK (accion IN ('CREAR', 'EDITAR', 'PUBLICAR', 'RETIRAR')),
    detalle               jsonb NOT NULL DEFAULT '{}'::jsonb,
    fuente                text,
    fecha_revision        date,
    aprobador             text,
    creado_en             timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_catalogo_cambio ON catalogo.catalogo_cambio (formulario_version_id, creado_en);
CREATE TRIGGER tg_catalogo_cambio_append_only
    BEFORE UPDATE OR DELETE ON catalogo.catalogo_cambio
    FOR EACH ROW EXECUTE FUNCTION portal.tg_append_only();

-- ===== Inmutabilidad (HU-056, HU-057): una version publicada NO se edita; el expediente conserva la suya =====
-- Los hijos solo se tocan mientras la version es BORRADOR_A_VALIDAR.
CREATE FUNCTION catalogo.tg_version_hijos_inmutables() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_version uuid;
    v_estado  text;
BEGIN
    IF TG_OP = 'DELETE' THEN
        v_version := OLD.formulario_version_id;
    ELSE
        v_version := NEW.formulario_version_id;
    END IF;
    SELECT v.estado INTO v_estado FROM catalogo.formulario_version v WHERE v.formulario_version_id = v_version;
    IF v_estado IS NOT NULL AND v_estado <> 'BORRADOR_A_VALIDAR' THEN
        RAISE EXCEPTION 'CATALOGO_INMUTABLE: una version publicada o retirada no se modifica; cree una version nueva'
            USING ERRCODE = '55000';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_seccion_inmutable BEFORE INSERT OR UPDATE OR DELETE ON catalogo.formulario_seccion
    FOR EACH ROW EXECUTE FUNCTION catalogo.tg_version_hijos_inmutables();
CREATE TRIGGER tg_campo_inmutable BEFORE INSERT OR UPDATE OR DELETE ON catalogo.formulario_campo
    FOR EACH ROW EXECUTE FUNCTION catalogo.tg_version_hijos_inmutables();
CREATE TRIGGER tg_requisito_def_inmutable BEFORE INSERT OR UPDATE OR DELETE ON catalogo.requisito_def
    FOR EACH ROW EXECUTE FUNCTION catalogo.tg_version_hijos_inmutables();

-- La cabecera: BORRADOR -> PUBLICADA/RETIRADA; PUBLICADA -> solo RETIRADA; RETIRADA es final.
-- Publicada: nada salvo el estado cambia.
CREATE FUNCTION catalogo.tg_version_transiciones() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF OLD.estado = 'RETIRADA' THEN
        RAISE EXCEPTION 'CATALOGO_INMUTABLE: una version retirada no se modifica' USING ERRCODE = '55000';
    END IF;
    IF OLD.estado = 'PUBLICADA' THEN
        IF NEW.estado <> 'RETIRADA' THEN
            RAISE EXCEPTION 'CATALOGO_INMUTABLE: una version publicada solo puede retirarse' USING ERRCODE = '55000';
        END IF;
        IF (NEW.modalidad_id, NEW.numero, NEW.fuente, NEW.fuente_url, NEW.fecha_revision, NEW.aprobador, NEW.a_validar,
            NEW.publicada_en, NEW.notas)
           IS DISTINCT FROM (OLD.modalidad_id, OLD.numero, OLD.fuente, OLD.fuente_url, OLD.fecha_revision, OLD.aprobador,
                             OLD.a_validar, OLD.publicada_en, OLD.notas) THEN
            RAISE EXCEPTION 'CATALOGO_INMUTABLE: al retirar una version no se editan sus datos' USING ERRCODE = '55000';
        END IF;
    END IF;
    IF OLD.estado = 'BORRADOR_A_VALIDAR' AND NEW.estado = 'RETIRADA' THEN
        RAISE EXCEPTION 'CATALOGO_INMUTABLE: un borrador no se retira; se edita o se publica' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tg_version_a_transiciones BEFORE UPDATE ON catalogo.formulario_version
    FOR EACH ROW EXECUTE FUNCTION catalogo.tg_version_transiciones();

-- ===== RLS y privilegios =====
-- Lectura: modalidades abiertas; versiones segun estado (borradores solo del proveedor, salvo ampliaciones que se
-- muestran "A validar"); hijos heredan la visibilidad de su version; la bitacora es solo del proveedor.
DO $rls$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['modalidad', 'formulario_version', 'formulario_seccion', 'formulario_campo',
                             'requisito_def', 'catalogo_cambio'] LOOP
        EXECUTE format('ALTER TABLE catalogo.%I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE catalogo.%I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY p_proveedor_ins ON catalogo.%I FOR INSERT WITH CHECK (portal.ctx_es_proveedor())', t);
        PERFORM portal.permitir_owner(format('catalogo.%I', t)::regclass);
        EXECUTE format('GRANT SELECT, INSERT ON catalogo.%I TO ${app_role}', t);
    END LOOP;
    FOREACH t IN ARRAY ARRAY['modalidad', 'formulario_version', 'formulario_seccion', 'formulario_campo',
                             'requisito_def'] LOOP
        EXECUTE format('CREATE POLICY p_proveedor_upd ON catalogo.%I FOR UPDATE USING (portal.ctx_es_proveedor()) '
                       'WITH CHECK (portal.ctx_es_proveedor())', t);
        EXECUTE format('GRANT UPDATE ON catalogo.%I TO ${app_role}', t);
    END LOOP;
    FOREACH t IN ARRAY ARRAY['formulario_seccion', 'formulario_campo', 'requisito_def'] LOOP
        EXECUTE format('CREATE POLICY p_proveedor_del ON catalogo.%I FOR DELETE USING (portal.ctx_es_proveedor())', t);
        EXECUTE format('GRANT DELETE ON catalogo.%I TO ${app_role}', t);
    END LOOP;
END
$rls$;

CREATE POLICY p_lectura ON catalogo.modalidad FOR SELECT USING (true);
CREATE POLICY p_lectura ON catalogo.formulario_version FOR SELECT USING (
    estado <> 'BORRADOR_A_VALIDAR'
    OR portal.ctx_es_proveedor()
    OR EXISTS (SELECT 1 FROM catalogo.modalidad m
                WHERE m.modalidad_id = formulario_version.modalidad_id AND m.alcance = 'AMPLIACION'));
CREATE POLICY p_lectura ON catalogo.formulario_seccion FOR SELECT USING (EXISTS (
    SELECT 1 FROM catalogo.formulario_version v WHERE v.formulario_version_id = formulario_seccion.formulario_version_id));
CREATE POLICY p_lectura ON catalogo.formulario_campo FOR SELECT USING (EXISTS (
    SELECT 1 FROM catalogo.formulario_version v WHERE v.formulario_version_id = formulario_campo.formulario_version_id));
CREATE POLICY p_lectura ON catalogo.requisito_def FOR SELECT USING (EXISTS (
    SELECT 1 FROM catalogo.formulario_version v WHERE v.formulario_version_id = requisito_def.formulario_version_id));
CREATE POLICY p_lectura ON catalogo.catalogo_cambio FOR SELECT USING (portal.ctx_es_proveedor());
