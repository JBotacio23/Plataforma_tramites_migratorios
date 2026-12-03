-- V5 (F2): seguridad de acceso: recuperacion, intentos de login, Spring Session JDBC, idempotencia, mensajes salientes
-- y funciones SECURITY DEFINER del flujo previo a la sesion (sin contexto de bufete).
-- ${app_role} = rol de la aplicacion (placeholder de Flyway).

CREATE TABLE portal.recuperacion_token (
    token_id     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sujeto_tipo  text NOT NULL CHECK (sujeto_tipo IN ('MIEMBRO', 'PROVEEDOR')),
    sujeto_id    uuid NOT NULL,
    proposito    text NOT NULL CHECK (proposito IN ('PASSWORD', 'MFA_RESET')),
    -- SHA-256 del token; el token se muestra una vez y NUNCA se registra en logs (HU-123).
    token_hash   bytea NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
    creado_en    timestamptz NOT NULL DEFAULT now(),
    expira_en    timestamptz NOT NULL,
    usado_en     timestamptz,
    generado_por uuid,
    CHECK (proposito <> 'PASSWORD' OR expira_en <= creado_en + interval '30 minutes')
);
CREATE INDEX ix_recuperacion_sujeto ON portal.recuperacion_token (sujeto_tipo, sujeto_id);

CREATE TABLE portal.mfa_codigo_recuperacion (
    codigo_id   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sujeto_tipo text NOT NULL CHECK (sujeto_tipo IN ('MIEMBRO', 'PROVEEDOR')),
    sujeto_id   uuid NOT NULL,
    codigo_hash bytea NOT NULL CHECK (octet_length(codigo_hash) = 32),
    usado_en    timestamptz
);

-- Intentos de login (previo a la sesion): sin RLS. Solo huella HMAC del correo e IP; nunca el correo ni la clave.
CREATE TABLE portal.intento_login (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email_hash  bytea NOT NULL,
    ip          inet,
    exito       boolean NOT NULL,
    ocurrido_en timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_intento_email ON portal.intento_login (email_hash, ocurrido_en);
CREATE INDEX ix_intento_ip ON portal.intento_login (ip, ocurrido_en);

-- DDL estandar de Spring Session JDBC (PostgreSQL) en el esquema portal. No contiene datos de negocio.
CREATE TABLE portal.spring_session (
    primary_id            char(36) NOT NULL,
    session_id            char(36) NOT NULL,
    creation_time         bigint NOT NULL,
    last_access_time      bigint NOT NULL,
    max_inactive_interval int NOT NULL,
    expiry_time           bigint NOT NULL,
    principal_name        varchar(100),
    CONSTRAINT spring_session_pk PRIMARY KEY (primary_id)
);
CREATE UNIQUE INDEX spring_session_ix1 ON portal.spring_session (session_id);
CREATE INDEX spring_session_ix2 ON portal.spring_session (expiry_time);
CREATE INDEX spring_session_ix3 ON portal.spring_session (principal_name);

CREATE TABLE portal.spring_session_attributes (
    session_primary_id char(36) NOT NULL,
    attribute_name     varchar(200) NOT NULL,
    attribute_bytes    bytea NOT NULL,
    CONSTRAINT spring_session_attributes_pk PRIMARY KEY (session_primary_id, attribute_name),
    CONSTRAINT spring_session_attributes_fk FOREIGN KEY (session_primary_id)
        REFERENCES portal.spring_session (primary_id) ON DELETE CASCADE
);

CREATE TABLE portal.idempotencia (
    usuario_id       uuid NOT NULL,
    clave            text NOT NULL,
    ruta             text NOT NULL,
    huella_peticion  bytea NOT NULL,
    estado_http      smallint NOT NULL,
    respuesta        jsonb,
    creado_en        timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (usuario_id, clave)
);

-- Mensajes salientes: el enlace se guarda CIFRADO (AES-GCM) y se purga al expirar. bufete_id puede ser NULL (global).
CREATE TABLE portal.mensaje_saliente (
    mensaje_id     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bufete_id      uuid,
    tipo           text NOT NULL CHECK (tipo IN ('INVITACION', 'RECUPERACION', 'MFA_RESET')),
    destinatario   citext NOT NULL,
    enlace_cifrado bytea NOT NULL,
    creado_en      timestamptz NOT NULL DEFAULT now(),
    expira_en      timestamptz NOT NULL,
    entregado_via  text NOT NULL CHECK (entregado_via IN ('PANTALLA', 'SMTP')),
    purgado_en     timestamptz
);
CREATE INDEX ix_mensaje_expira ON portal.mensaje_saliente (expira_en) WHERE purgado_en IS NULL;
SELECT portal.habilitar_rls('portal.mensaje_saliente'::regclass);
SELECT portal.permitir_owner('portal.mensaje_saliente'::regclass);

-- ===== Funciones SECURITY DEFINER del flujo previo a la sesion =====
-- Devuelven lo minimo; se ejecutan como duenio (la politica p_owner permite leer bajo FORCE RLS).

-- Credenciales por correo: miembro o proveedor. La respuesta al cliente HTTP nunca revela si la cuenta existe (HU-122).
CREATE FUNCTION portal.fn_credenciales(p_email citext)
    RETURNS TABLE (tipo text, usuario_id uuid, bufete_id uuid, nombre text, email citext, password_hash text,
                   activo boolean, bufete_activo boolean, bloqueado_hasta timestamptz, mfa_activo boolean,
                   roles text[])
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
    SELECT 'MIEMBRO'::text, m.usuario_id, m.bufete_id, m.nombre_completo, m.email, m.password_hash,
           m.activo, b.activo, m.bloqueado_hasta, m.mfa_activo,
           COALESCE((SELECT array_agg(r.rol ORDER BY r.rol) FROM portal.miembro_rol r WHERE r.usuario_id = m.usuario_id),
                    ARRAY[]::text[])
      FROM portal.miembro m
      JOIN portal.bufete b ON b.bufete_id = m.bufete_id
     WHERE m.email = p_email
    UNION ALL
    SELECT 'PROVEEDOR'::text, p.proveedor_id, NULL::uuid, p.nombre, p.email, p.password_hash,
           p.activo, true, p.bloqueado_hasta, p.mfa_activo, ARRAY['PROVEEDOR']::text[]
      FROM portal.proveedor_usuario p
     WHERE p.email = p_email
    LIMIT 1
$$;

-- Registra el resultado de un login sobre la cuenta (contador de fallos, bloqueo, ultimo acceso).
CREATE FUNCTION portal.fn_registrar_login(p_tipo text, p_id uuid, p_exito boolean, p_max_intentos int, p_bloqueo_min int)
    RETURNS void
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
BEGIN
    IF p_tipo = 'MIEMBRO' THEN
        IF p_exito THEN
            UPDATE portal.miembro SET intentos_fallidos = 0, bloqueado_hasta = NULL, ultimo_acceso = now()
             WHERE usuario_id = p_id;
        ELSE
            UPDATE portal.miembro
               SET intentos_fallidos = LEAST(intentos_fallidos + 1, 1000),
                   bloqueado_hasta = CASE WHEN intentos_fallidos + 1 >= p_max_intentos
                                          THEN now() + make_interval(mins => p_bloqueo_min) ELSE bloqueado_hasta END
             WHERE usuario_id = p_id;
        END IF;
    ELSIF p_tipo = 'PROVEEDOR' THEN
        IF p_exito THEN
            UPDATE portal.proveedor_usuario SET intentos_fallidos = 0, bloqueado_hasta = NULL, ultimo_acceso = now()
             WHERE proveedor_id = p_id;
        ELSE
            UPDATE portal.proveedor_usuario
               SET intentos_fallidos = LEAST(intentos_fallidos + 1, 1000),
                   bloqueado_hasta = CASE WHEN intentos_fallidos + 1 >= p_max_intentos
                                          THEN now() + make_interval(mins => p_bloqueo_min) ELSE bloqueado_hasta END
             WHERE proveedor_id = p_id;
        END IF;
    END IF;
END
$$;

-- Consume un token de recuperacion (un solo uso, con caducidad) y fija la nueva clave de forma atomica.
CREATE FUNCTION portal.fn_consumir_recuperacion(p_token_hash bytea, p_nuevo_hash text)
    RETURNS TABLE (r_tipo text, r_id uuid, r_bufete uuid)
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
DECLARE
    v_tipo text;
    v_id   uuid;
BEGIN
    UPDATE portal.recuperacion_token
       SET usado_en = now()
     WHERE token_hash = p_token_hash AND usado_en IS NULL AND expira_en > now() AND proposito = 'PASSWORD'
    RETURNING sujeto_tipo, sujeto_id INTO v_tipo, v_id;
    IF NOT FOUND THEN
        RETURN;
    END IF;
    IF v_tipo = 'MIEMBRO' THEN
        UPDATE portal.miembro
           SET password_hash = p_nuevo_hash, intentos_fallidos = 0, bloqueado_hasta = NULL, revision = revision + 1
         WHERE usuario_id = v_id AND activo;
        IF NOT FOUND THEN
            RETURN;
        END IF;
        RETURN QUERY SELECT v_tipo, v_id, m.bufete_id FROM portal.miembro m WHERE m.usuario_id = v_id;
    ELSE
        UPDATE portal.proveedor_usuario
           SET password_hash = p_nuevo_hash, intentos_fallidos = 0, bloqueado_hasta = NULL
         WHERE proveedor_id = v_id AND activo;
        IF NOT FOUND THEN
            RETURN;
        END IF;
        RETURN QUERY SELECT v_tipo, v_id, NULL::uuid;
    END IF;
END
$$;

-- Datos publicos minimos de una invitacion (EQP-07). Java decide si es utilizable (PENDIENTE y no vencida).
CREATE FUNCTION portal.fn_invitacion_por_token(p_token_hash bytea)
    RETURNS TABLE (invitacion_id uuid, bufete_id uuid, razon_social text, email citext, roles text[],
                   estado text, vigente boolean, expira_en timestamptz)
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
    SELECT i.invitacion_id, i.bufete_id, b.razon_social, i.email, i.roles, i.estado,
           (i.estado = 'PENDIENTE' AND i.expira_en > now() AND b.activo), i.expira_en
      FROM portal.invitacion i
      JOIN portal.bufete b ON b.bufete_id = i.bufete_id
     WHERE i.token_hash = p_token_hash
$$;

-- Verifica si un correo ya esta en uso en cualquier bufete o cuenta de proveedor (sin devolver datos).
CREATE FUNCTION portal.fn_email_en_uso(p_email citext) RETURNS boolean
    LANGUAGE sql STABLE SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
    SELECT EXISTS (SELECT 1 FROM portal.miembro WHERE email = p_email)
        OR EXISTS (SELECT 1 FROM portal.proveedor_usuario WHERE email = p_email)
$$;

-- Purga programada: al expirar, el enlace cifrado de los mensajes se destruye y se eliminan tokens vencidos.
-- Corre sin contexto de bufete (job del sistema), por eso es SECURITY DEFINER.
CREATE FUNCTION portal.fn_purgar_expirados() RETURNS int
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = portal, public, pg_temp
    AS $$
DECLARE
    v_mensajes int;
    v_tokens   int;
BEGIN
    UPDATE portal.mensaje_saliente SET enlace_cifrado = '\x'::bytea, purgado_en = now()
     WHERE expira_en <= now() AND purgado_en IS NULL;
    GET DIAGNOSTICS v_mensajes = ROW_COUNT;
    DELETE FROM portal.recuperacion_token WHERE expira_en <= now() - interval '1 day';
    GET DIAGNOSTICS v_tokens = ROW_COUNT;
    RETURN v_mensajes + v_tokens;
END
$$;
REVOKE ALL ON FUNCTION portal.fn_purgar_expirados() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.fn_purgar_expirados() TO ${app_role};

REVOKE ALL ON FUNCTION portal.fn_credenciales(citext) FROM PUBLIC;
REVOKE ALL ON FUNCTION portal.fn_registrar_login(text, uuid, boolean, int, int) FROM PUBLIC;
REVOKE ALL ON FUNCTION portal.fn_consumir_recuperacion(bytea, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION portal.fn_invitacion_por_token(bytea) FROM PUBLIC;
REVOKE ALL ON FUNCTION portal.fn_email_en_uso(citext) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION portal.fn_credenciales(citext) TO ${app_role};
GRANT EXECUTE ON FUNCTION portal.fn_registrar_login(text, uuid, boolean, int, int) TO ${app_role};
GRANT EXECUTE ON FUNCTION portal.fn_consumir_recuperacion(bytea, text) TO ${app_role};
GRANT EXECUTE ON FUNCTION portal.fn_invitacion_por_token(bytea) TO ${app_role};
GRANT EXECUTE ON FUNCTION portal.fn_email_en_uso(citext) TO ${app_role};

-- ===== Privilegios minimos =====
GRANT SELECT, INSERT, DELETE ON portal.recuperacion_token TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON portal.mfa_codigo_recuperacion TO ${app_role};
GRANT SELECT, INSERT, DELETE ON portal.intento_login TO ${app_role};
GRANT SELECT, INSERT, UPDATE, DELETE ON portal.spring_session TO ${app_role};
GRANT SELECT, INSERT, UPDATE, DELETE ON portal.spring_session_attributes TO ${app_role};
GRANT SELECT, INSERT ON portal.idempotencia TO ${app_role};
GRANT SELECT, INSERT, UPDATE, DELETE ON portal.mensaje_saliente TO ${app_role};
