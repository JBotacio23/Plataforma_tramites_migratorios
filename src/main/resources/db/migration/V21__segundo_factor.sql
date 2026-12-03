-- V21 (S10, HU-165/166): segundo factor obligatorio para todas las cuentas.
-- Las columnas mfa_activo / mfa_secreto_cifrado y la tabla mfa_codigo_recuperacion existen desde V4/V5.

-- Ultimo paso TOTP aceptado: un mismo codigo no se acepta dos veces (RFC 6238, 5.2).
ALTER TABLE portal.miembro ADD COLUMN mfa_ultimo_paso bigint;
ALTER TABLE portal.proveedor_usuario ADD COLUMN mfa_ultimo_paso bigint;

CREATE INDEX ix_mfa_codigo_sujeto ON portal.mfa_codigo_recuperacion (sujeto_id) WHERE usado_en IS NULL;

-- Desde esta version no hay sesiones sin segundo factor: se cierran todas las abiertas.
DELETE FROM portal.spring_session;
