-- V6 (F2): auditoria append-only con hash encadenado por bufete (HU-118).
-- tm_app NO puede insertar directamente: solo mediante portal.registrar_auditoria (SECURITY DEFINER).
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

CREATE TABLE portal.auditoria_evento (
    evento_id   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Sin FK a proposito: la auditoria sobrevive a cualquier cambio en las tablas de negocio.
    bufete_id   uuid,
    actor_tipo  text NOT NULL CHECK (actor_tipo IN ('MIEMBRO', 'PROVEEDOR', 'SISTEMA')),
    actor_id    uuid,
    accion      text NOT NULL,
    objeto_tipo text,
    objeto_id   uuid,
    -- Sanitizado: sin contrasenias, tokens, secretos ni pasaportes.
    detalle     jsonb NOT NULL DEFAULT '{}'::jsonb,
    ip          inet,
    correlacion uuid,
    ocurrido_en timestamptz NOT NULL DEFAULT clock_timestamp(),
    hash_previo bytea,
    hash        bytea NOT NULL CHECK (octet_length(hash) = 32)
);
CREATE INDEX ix_auditoria_bufete ON portal.auditoria_evento (bufete_id, evento_id);
CREATE INDEX ix_auditoria_accion ON portal.auditoria_evento (bufete_id, accion, ocurrido_en);
CREATE INDEX ix_auditoria_objeto ON portal.auditoria_evento (bufete_id, objeto_tipo, objeto_id);

-- Solo anexado: ni UPDATE ni DELETE ni TRUNCATE, ni siquiera para el duenio.
CREATE FUNCTION portal.tg_append_only() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    RAISE EXCEPTION 'La tabla % es de solo anexado (%).', TG_TABLE_NAME, TG_OP USING ERRCODE = '55000';
END
$$;

CREATE TRIGGER tg_auditoria_append_only
    BEFORE UPDATE OR DELETE ON portal.auditoria_evento
    FOR EACH ROW EXECUTE FUNCTION portal.tg_append_only();
CREATE TRIGGER tg_auditoria_no_truncate
    BEFORE TRUNCATE ON portal.auditoria_evento
    FOR EACH STATEMENT EXECUTE FUNCTION portal.tg_append_only();

-- Huella canonica de un evento: sha256(hash_previo || campos). Compartida por insercion y verificacion.
CREATE FUNCTION portal.hash_evento(p_previo bytea, p_bufete uuid, p_actor_tipo text, p_actor_id uuid, p_accion text,
                                   p_objeto_tipo text, p_objeto_id uuid, p_detalle jsonb, p_ip inet,
                                   p_correlacion uuid, p_ocurrido timestamptz) RETURNS bytea
    LANGUAGE sql STABLE
    SET search_path = public, pg_temp
    AS $$
    SELECT digest(
        COALESCE(p_previo, '\x'::bytea) || convert_to(concat_ws('|',
            COALESCE(p_bufete::text, ''), p_actor_tipo, COALESCE(p_actor_id::text, ''), p_accion,
            COALESCE(p_objeto_tipo, ''), COALESCE(p_objeto_id::text, ''), p_detalle::text,
            COALESCE(host(p_ip), ''), COALESCE(p_correlacion::text, ''),
            to_char(p_ocurrido AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US')), 'UTF8'),
        'sha256')
$$;

-- Unica via de insercion. Serializa por bufete con un advisory lock transaccional para mantener la cadena.
CREATE FUNCTION portal.registrar_auditoria(p_bufete uuid, p_actor_tipo text, p_actor_id uuid, p_accion text,
                                           p_objeto_tipo text, p_objeto_id uuid, p_detalle jsonb, p_ip inet,
                                           p_correlacion uuid) RETURNS bigint
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
DECLARE
    v_ctx     uuid := portal.ctx_bufete();
    v_previo  bytea;
    v_det     jsonb;
    v_ts      timestamptz := clock_timestamp();
    v_id      bigint;
BEGIN
    -- Con contexto de bufete solo se puede auditar ese bufete (la app no escribe en cadenas ajenas).
    IF v_ctx IS NOT NULL AND p_bufete IS DISTINCT FROM v_ctx THEN
        RAISE EXCEPTION 'auditoria: el bufete del evento no coincide con el contexto' USING ERRCODE = '42501';
    END IF;
    -- Sanitizacion defensiva: se descartan claves sensibles del detalle.
    IF p_detalle IS NOT NULL AND jsonb_typeof(p_detalle) = 'object' THEN
        SELECT COALESCE(jsonb_object_agg(e.k, e.v), '{}'::jsonb) INTO v_det
          FROM jsonb_each(p_detalle) AS e(k, v)
         WHERE e.k !~* '(password|clave|contrasena|secret|secreto|token|pasaporte|ruex|authorization)';
    ELSE
        v_det := '{}'::jsonb;
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(COALESCE(p_bufete::text, 'global'), 0));

    SELECT a.hash INTO v_previo
      FROM portal.auditoria_evento a
     WHERE a.bufete_id IS NOT DISTINCT FROM p_bufete
     ORDER BY a.evento_id DESC
     LIMIT 1;

    INSERT INTO portal.auditoria_evento (bufete_id, actor_tipo, actor_id, accion, objeto_tipo, objeto_id, detalle,
                                         ip, correlacion, ocurrido_en, hash_previo, hash)
    VALUES (p_bufete, p_actor_tipo, p_actor_id, p_accion, p_objeto_tipo, p_objeto_id, v_det, p_ip, p_correlacion,
            v_ts, v_previo,
            portal.hash_evento(v_previo, p_bufete, p_actor_tipo, p_actor_id, p_accion, p_objeto_tipo, p_objeto_id,
                               v_det, p_ip, p_correlacion, v_ts))
    RETURNING evento_id INTO v_id;
    RETURN v_id;
END
$$;

-- Recorre la cadena de un bufete y devuelve el primer evento roto (o NULL si es integra).
CREATE FUNCTION portal.verificar_cadena_auditoria(p_bufete uuid) RETURNS bigint
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
DECLARE
    v_previo bytea := NULL;
    r        record;
BEGIN
    IF NOT (portal.ctx_es_proveedor() OR p_bufete IS NOT DISTINCT FROM portal.ctx_bufete()) THEN
        RAISE EXCEPTION 'auditoria: sin permiso para verificar la cadena solicitada' USING ERRCODE = '42501';
    END IF;
    FOR r IN SELECT * FROM portal.auditoria_evento
              WHERE bufete_id IS NOT DISTINCT FROM p_bufete
              ORDER BY evento_id LOOP
        IF r.hash_previo IS DISTINCT FROM v_previo
           OR r.hash <> portal.hash_evento(r.hash_previo, r.bufete_id, r.actor_tipo, r.actor_id, r.accion,
                                           r.objeto_tipo, r.objeto_id, r.detalle, r.ip, r.correlacion, r.ocurrido_en) THEN
            RETURN r.evento_id;
        END IF;
        v_previo := r.hash;
    END LOOP;
    RETURN NULL;
END
$$;

-- RLS: lectura del bufete (o eventos globales para el proveedor). Sin politicas de escritura para tm_app.
ALTER TABLE portal.auditoria_evento ENABLE ROW LEVEL SECURITY;
ALTER TABLE portal.auditoria_evento FORCE ROW LEVEL SECURITY;
CREATE POLICY p_lectura ON portal.auditoria_evento FOR SELECT
    USING (bufete_id = portal.ctx_bufete() OR (bufete_id IS NULL AND portal.ctx_es_proveedor()));
SELECT portal.permitir_owner('portal.auditoria_evento'::regclass);

REVOKE ALL ON FUNCTION portal.hash_evento(bytea, uuid, text, uuid, text, text, uuid, jsonb, inet, uuid, timestamptz) FROM PUBLIC;
REVOKE ALL ON FUNCTION portal.registrar_auditoria(uuid, text, uuid, text, text, uuid, jsonb, inet, uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION portal.verificar_cadena_auditoria(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.registrar_auditoria(uuid, text, uuid, text, text, uuid, jsonb, inet, uuid) TO ${app_role};
GRANT EXECUTE ON FUNCTION portal.verificar_cadena_auditoria(uuid) TO ${app_role};
GRANT SELECT ON portal.auditoria_evento TO ${app_role};
