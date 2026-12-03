-- Sanity de aislamiento: falla (excepcion) si la configuracion de roles/RLS es insegura.
-- Se ejecuta al inicializar el volumen y a demanda:
--   docker compose exec -T postgres psql -U postgres -d tramites -f /docker-entrypoint-initdb.d/01-comprobar-rls.sql
DO $comprobar$
DECLARE
  r record;
  n int;
BEGIN
  -- 1) tm_app / tm_owner: sin superusuario ni BYPASSRLS ni creacion de roles/BD.
  FOR r IN SELECT rolname, rolsuper, rolbypassrls, rolcreatedb, rolcreaterole
             FROM pg_roles WHERE rolname IN ('tm_app', 'tm_owner') LOOP
    IF r.rolsuper OR r.rolbypassrls OR r.rolcreatedb OR r.rolcreaterole THEN
      RAISE EXCEPTION 'Rol % con privilegios excesivos (super=%, bypassrls=%, createdb=%, createrole=%)',
        r.rolname, r.rolsuper, r.rolbypassrls, r.rolcreatedb, r.rolcreaterole;
    END IF;
  END LOOP;
  SELECT count(*) INTO n FROM pg_roles WHERE rolname = 'tm_app';
  IF n <> 1 THEN RAISE EXCEPTION 'No existe el rol tm_app'; END IF;

  -- 2) tm_app no debe ser duenio de la BD, de esquemas ni de tablas/vistas.
  IF EXISTS (SELECT 1 FROM pg_database d JOIN pg_roles o ON o.oid = d.datdba
              WHERE d.datname = current_database() AND o.rolname = 'tm_app') THEN
    RAISE EXCEPTION 'tm_app no debe ser duenio de la base de datos';
  END IF;
  IF EXISTS (SELECT 1 FROM pg_namespace s JOIN pg_roles o ON o.oid = s.nspowner
              WHERE o.rolname = 'tm_app') THEN
    RAISE EXCEPTION 'tm_app no debe ser duenio de esquemas';
  END IF;
  IF EXISTS (SELECT 1 FROM pg_class c JOIN pg_roles o ON o.oid = c.relowner
              WHERE o.rolname = 'tm_app' AND c.relkind IN ('r', 'p', 'v', 'm')) THEN
    RAISE EXCEPTION 'tm_app no debe ser duenio de tablas/vistas';
  END IF;

  -- 3) Toda tabla con columna bufete_id (esquemas portal/catalogo) debe tener RLS habilitado Y forzado.
  FOR r IN SELECT n.nspname, c.relname, c.relrowsecurity, c.relforcerowsecurity
             FROM pg_class c
             JOIN pg_namespace n ON n.oid = c.relnamespace
             JOIN pg_attribute a ON a.attrelid = c.oid AND a.attname = 'bufete_id' AND NOT a.attisdropped
            WHERE c.relkind IN ('r', 'p') AND n.nspname IN ('portal', 'catalogo') LOOP
    IF NOT (r.relrowsecurity AND r.relforcerowsecurity) THEN
      RAISE EXCEPTION 'Tabla %.% con bufete_id sin RLS ENABLE+FORCE', r.nspname, r.relname;
    END IF;
  END LOOP;

  RAISE NOTICE 'Comprobacion RLS/roles: OK';
END
$comprobar$;
