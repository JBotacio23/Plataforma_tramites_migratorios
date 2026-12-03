-- V18 (Sprint 6): practica individual (abogado independiente). Una organizacion INDIVIDUAL tiene UN solo abogado
-- principal (ABOGADO sin REVISOR). Para la revision independiente (D05, sin cambios) invita a un colega con
-- ABOGADO+REVISOR: el revisor nunca es el responsable ni el preparador, igual que en un bufete.

ALTER TABLE portal.bufete
    ADD COLUMN tipo_organizacion text NOT NULL DEFAULT 'FIRMA' CHECK (tipo_organizacion IN ('FIRMA', 'INDIVIDUAL'));

-- La consola del proveedor ve el tipo (columna nueva al final: CREATE OR REPLACE conserva los permisos).
CREATE OR REPLACE VIEW portal.v_bufete_proveedor AS
    SELECT bufete_id, razon_social, modo, activo, tipo_organizacion
      FROM portal.bufete
     WHERE portal.ctx_es_proveedor();

-- Alta con tipo de organizacion (la version de V4 sigue creando FIRMA).
CREATE FUNCTION portal.fn_crear_bufete(p_razon_social text, p_contacto_nombre text, p_contacto_email citext,
                                       p_contacto_telefono text, p_modo text, p_tipo text) RETURNS uuid
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
DECLARE
    v_id uuid;
BEGIN
    IF NOT portal.ctx_es_proveedor() THEN
        RAISE EXCEPTION 'PROHIBIDO: solo el proveedor puede registrar bufetes' USING ERRCODE = '42501';
    END IF;
    INSERT INTO portal.bufete (razon_social, contacto_nombre, contacto_email, contacto_telefono, modo, tipo_organizacion)
    VALUES (p_razon_social, p_contacto_nombre, p_contacto_email, p_contacto_telefono, p_modo, p_tipo)
    RETURNING bufete_id INTO v_id;
    RETURN v_id;
END
$$;
REVOKE ALL ON FUNCTION portal.fn_crear_bufete(text, text, citext, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.fn_crear_bufete(text, text, citext, text, text, text) TO ${app_role};

-- Un solo abogado principal activo por practica individual. Se valida el conjunto FINAL al confirmar
-- (DEFERRABLE INITIALLY DEFERRED), como las demas reglas de roles de V4.
CREATE FUNCTION portal.tg_practica_individual() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
DECLARE
    v_bufete     uuid := COALESCE(NEW.bufete_id, OLD.bufete_id);
    v_principales int;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM portal.bufete b
                    WHERE b.bufete_id = v_bufete AND b.tipo_organizacion = 'INDIVIDUAL') THEN
        RETURN NULL;
    END IF;
    SELECT count(*) INTO v_principales
      FROM portal.miembro m
     WHERE m.bufete_id = v_bufete
       AND m.activo
       AND EXISTS (SELECT 1 FROM portal.miembro_rol r WHERE r.usuario_id = m.usuario_id AND r.rol = 'ABOGADO')
       AND NOT EXISTS (SELECT 1 FROM portal.miembro_rol r WHERE r.usuario_id = m.usuario_id AND r.rol = 'REVISOR');
    IF v_principales > 1 THEN
        RAISE EXCEPTION 'PRACTICA_INDIVIDUAL_UN_ABOGADO: una práctica individual admite un solo abogado principal'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END
$$;

CREATE CONSTRAINT TRIGGER tg_miembro_rol_practica_individual
    AFTER INSERT OR UPDATE OR DELETE ON portal.miembro_rol
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION portal.tg_practica_individual();

CREATE CONSTRAINT TRIGGER tg_miembro_practica_individual
    AFTER UPDATE OF activo ON portal.miembro
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION portal.tg_practica_individual();
