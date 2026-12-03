package pa.tramites.portal.clientes.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.clientes.app.ClienteRepositorio;
import pa.tramites.portal.clientes.dominio.AsignacionVista;
import pa.tramites.portal.clientes.dominio.ClienteAdmin;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.ClienteResumen;
import pa.tramites.portal.clientes.dominio.FichaCliente;
import pa.tramites.portal.clientes.dominio.TipoAsignacion;
import pa.tramites.portal.seguridad.NivelAcceso;

/**
 * SQL parametrizado de la cartera. El predicado de relacion ({@code fn_nivel_cliente}) se evalua EN SQL y el total se
 * cuenta con el MISMO predicado, de modo que paginacion y total son siempre posteriores a los permisos (HU-032).
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class ClienteJdbcRepo implements ClienteRepositorio {

    private static final String C_NOMBRES = "nombres";
    private static final String C_APELLIDOS = "apellidos";
    private static final String C_PASAPORTE = "pasaporte";
    private static final String C_TELEFONO = "telefono";
    private static final String P_CLIENTE = "cliente";
    private static final String COL_CLIENTE_ID = "cliente_id";
    private static final String COL_TITULAR_NOMBRE = "titular_nombre";
    private static final String COL_TITULAR_ID = "abogado_titular_id";

    private static final String P_BUFETE = "bufete";
    private static final String P_ID = "id";
    private static final String P_REVISION = "revision";
    private static final String P_ESTADO = "estado";
    private static final String P_TITULAR = "titular";
    private static final String P_TOKENS = "tokens";
    private static final String P_RUEX = "ruex";
    private static final String P_EMAIL = "email";
    private static final String P_NACIONALIDAD = "nacionalidad";

    private static final String SELECT_FICHA = """
            SELECT c.cliente_id, c.nombres, c.apellidos, c.nacionalidad_id, na.nombre AS nacionalidad, c.fecha_nacimiento,
                   c.pasaporte, c.ruex, c.telefono, c.email_contacto::text AS email_contacto, c.direccion_pa,
                   c.abogado_titular_id, t.nombre_completo AS titular_nombre, c.estado, c.archivado_en, c.revision,
                   c.creado_en
              FROM portal.cliente c
              JOIN catalogo.nacionalidad na ON na.nacionalidad_id = c.nacionalidad_id
              JOIN portal.miembro t ON t.bufete_id = c.bufete_id AND t.usuario_id = c.abogado_titular_id
             WHERE c.bufete_id = :bufete AND c.cliente_id = :id
            """;

    /** Filtros comunes (nombre por palabras, estado, titular). */
    private static final String FILTROS_BASE = """
               AND (CAST(:estado AS text) IS NULL OR c.estado = CAST(:estado AS text))
               AND (CAST(:titular AS uuid) IS NULL OR c.abogado_titular_id = CAST(:titular AS uuid))
               AND NOT EXISTS (SELECT 1 FROM unnest(CAST(:tokens AS text[])) tk
                                WHERE (c.nombres || ' ' || c.apellidos) NOT ILIKE '%' || tk || '%')
            """;

    private static final String FROM_CARTERA = """
              FROM portal.cliente c
              JOIN catalogo.nacionalidad na ON na.nacionalidad_id = c.nacionalidad_id
              JOIN portal.miembro t ON t.bufete_id = c.bufete_id AND t.usuario_id = c.abogado_titular_id
             CROSS JOIN LATERAL (SELECT portal.fn_nivel_cliente(c.cliente_id) AS nivel) nv
             WHERE c.bufete_id = :bufete AND nv.nivel IS NOT NULL
            """ + FILTROS_BASE + """
               AND (CAST(:ruex AS text) IS NULL
                    OR (c.ruex = CAST(:ruex AS text) AND nv.nivel IN ('TITULAR', 'DELEGADO')))
            """;

    private static final String SELECT_ADMIN = """
            SELECT c.cliente_id, c.nombres, c.apellidos, c.estado, c.abogado_titular_id,
                   t.nombre_completo AS titular_nombre, c.revision,
                   (SELECT count(*) FROM portal.expediente e
                     WHERE e.bufete_id = c.bufete_id AND e.cliente_id = c.cliente_id) AS expedientes,
                   (SELECT count(*) FROM portal.expediente e
                     WHERE e.bufete_id = c.bufete_id AND e.cliente_id = c.cliente_id
                       AND e.cerrado_en IS NULL) AS expedientes_abiertos
              FROM portal.cliente c
              JOIN portal.miembro t ON t.bufete_id = c.bufete_id AND t.usuario_id = c.abogado_titular_id
             WHERE c.bufete_id = :bufete
            """;

    private final JdbcClient jdbc;

    public ClienteJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<FichaCliente> buscar(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT_FICHA)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(ClienteJdbcRepo::mapearFicha)
                .optional();
    }

    @Override
    public boolean existeNacionalidad(short nacionalidadId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM catalogo.nacionalidad WHERE nacionalidad_id = :id)")
                .param(P_ID, nacionalidadId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public Optional<UUID> buscarPorIdentidad(UUID bufeteId, short nacionalidadId, String pasaporteNormalizado) {
        return jdbc.sql("""
                SELECT cliente_id FROM portal.cliente
                 WHERE bufete_id = :bufete AND nacionalidad_id = :nacionalidad AND pasaporte_norm = :norm
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_NACIONALIDAD, nacionalidadId)
                .param("norm", pasaporteNormalizado)
                .query(UUID.class)
                .optional();
    }

    @Override
    public Optional<UUID> buscarPorRuex(UUID bufeteId, String ruex) {
        return jdbc.sql("SELECT cliente_id FROM portal.cliente WHERE bufete_id = :bufete AND ruex = :ruex")
                .param(P_BUFETE, bufeteId)
                .param(P_RUEX, ruex)
                .query(UUID.class)
                .optional();
    }

    @Override
    public void insertar(Nuevo n) {
        jdbc.sql("""
                INSERT INTO portal.cliente (cliente_id, bufete_id, nombres, apellidos, fecha_nacimiento, nacionalidad_id,
                                            pasaporte, ruex, telefono, email_contacto, direccion_pa, abogado_titular_id,
                                            creado_por)
                VALUES (:id, :bufete, :nombres, :apellidos, CAST(:nacimiento AS date), :nacionalidad, :pasaporte,
                        CAST(:ruex AS text), :telefono, CAST(:email AS citext), :direccion, :titular, :creadoPor)
            """)
                .param(P_ID, n.id())
                .param(P_BUFETE, n.bufeteId())
                .param(C_NOMBRES, n.nombres())
                .param(C_APELLIDOS, n.apellidos())
                .param("nacimiento", n.fechaNacimiento())
                .param(P_NACIONALIDAD, n.nacionalidadId())
                .param(C_PASAPORTE, n.pasaporte())
                .param(P_RUEX, n.ruex())
                .param(C_TELEFONO, n.telefono())
                .param(P_EMAIL, n.emailContacto())
                .param("direccion", n.direccionPa())
                .param(P_TITULAR, n.titularId())
                .param("creadoPor", n.creadoPor())
                .update();
    }

    @Override
    public int actualizarDatos(UUID bufeteId, UUID id, Datos d, int revision) {
        return jdbc.sql("""
                UPDATE portal.cliente
                   SET nombres = :nombres, apellidos = :apellidos, fecha_nacimiento = CAST(:nacimiento AS date),
                       nacionalidad_id = :nacionalidad, pasaporte = :pasaporte, telefono = :telefono,
                       email_contacto = CAST(:email AS citext), direccion_pa = :direccion, revision = revision + 1
                 WHERE bufete_id = :bufete AND cliente_id = :id AND revision = :revision
            """)
                .param(C_NOMBRES, d.nombres())
                .param(C_APELLIDOS, d.apellidos())
                .param("nacimiento", d.fechaNacimiento())
                .param(P_NACIONALIDAD, d.nacionalidadId())
                .param(C_PASAPORTE, d.pasaporte())
                .param(C_TELEFONO, d.telefono())
                .param(P_EMAIL, d.emailContacto())
                .param("direccion", d.direccionPa())
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public int actualizarRuex(UUID bufeteId, UUID id, String ruex, int revision) {
        return jdbc.sql("""
                UPDATE portal.cliente SET ruex = CAST(:ruex AS text), revision = revision + 1
                 WHERE bufete_id = :bufete AND cliente_id = :id AND revision = :revision
            """)
                .param(P_RUEX, ruex)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public int cambiarTitular(UUID bufeteId, UUID id, UUID titularId, Integer revision) {
        return jdbc.sql("""
                UPDATE portal.cliente SET abogado_titular_id = :titular, revision = revision + 1
                 WHERE bufete_id = :bufete AND cliente_id = :id
                   AND (CAST(:revision AS int) IS NULL OR revision = CAST(:revision AS int))
            """)
                .param(P_TITULAR, titularId)
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public int cambiarEstado(UUID bufeteId, UUID id, ClienteEstado estado, Integer revision) {
        return jdbc.sql("""
                UPDATE portal.cliente
                   SET estado = CAST(:estado AS text),
                       archivado_en = CASE WHEN CAST(:estado AS text) = 'ARCHIVADO' THEN now() ELSE NULL END,
                       revision = revision + 1
                 WHERE bufete_id = :bufete AND cliente_id = :id
                   AND (CAST(:revision AS int) IS NULL OR revision = CAST(:revision AS int))
            """)
                .param(P_ESTADO, estado.name())
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public void fijarMotivo(String motivo) {
        jdbc.sql("select set_config('app.motivo', :motivo, true)")
                .param("motivo", motivo == null ? "" : motivo)
                .query((rs, n) -> 1)
                .list();
    }

    @Override
    public void registrarCambio(UUID bufeteId, UUID clienteId, UUID actorId, List<String> campos) {
        jdbc.sql("""
                INSERT INTO portal.cliente_cambio (bufete_id, cliente_id, actor_id, campos)
                VALUES (:bufete, :cliente, :actor, CAST(:campos AS text[]))
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .param("actor", actorId)
                .param("campos", campos.toArray(String[]::new))
                .update();
    }

    @Override
    public List<ClienteResumen> cartera(UUID bufeteId, Filtro f, int pagina, int tamano) {
        return jdbc.sql("""
                SELECT c.cliente_id, c.nombres, c.apellidos, na.nombre AS nacionalidad,
                       CASE WHEN nv.nivel IN ('TITULAR', 'DELEGADO') THEN c.ruex END AS ruex,
                       c.estado, c.abogado_titular_id, t.nombre_completo AS titular_nombre, nv.nivel, c.revision
                """ + FROM_CARTERA + """

                 ORDER BY c.apellidos, c.nombres, c.cliente_id
                 LIMIT :limite OFFSET :desplazamiento
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ESTADO, f.estado() == null ? null : f.estado().name())
                .param(P_TITULAR, f.titularId())
                .param(P_TOKENS, f.tokens().toArray(String[]::new))
                .param(P_RUEX, f.ruex())
                .param("limite", tamano)
                .param("desplazamiento", (long) pagina * tamano)
                .query(ClienteJdbcRepo::mapearResumen)
                .list();
    }

    @Override
    public long contarCartera(UUID bufeteId, Filtro f) {
        return jdbc.sql("SELECT count(*) " + FROM_CARTERA)
                .param(P_BUFETE, bufeteId)
                .param(P_ESTADO, f.estado() == null ? null : f.estado().name())
                .param(P_TITULAR, f.titularId())
                .param(P_TOKENS, f.tokens().toArray(String[]::new))
                .param(P_RUEX, f.ruex())
                .query(Long.class)
                .single();
    }

    @Override
    public List<ClienteAdmin> carteraAdmin(UUID bufeteId, Filtro f, int pagina, int tamano) {
        return jdbc.sql(SELECT_ADMIN + FILTROS_BASE + """

                 ORDER BY c.apellidos, c.nombres, c.cliente_id
                 LIMIT :limite OFFSET :desplazamiento
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_ESTADO, f.estado() == null ? null : f.estado().name())
                .param(P_TITULAR, f.titularId())
                .param(P_TOKENS, f.tokens().toArray(String[]::new))
                .param("limite", tamano)
                .param("desplazamiento", (long) pagina * tamano)
                .query(ClienteJdbcRepo::mapearAdmin)
                .list();
    }

    @Override
    public long contarCarteraAdmin(UUID bufeteId, Filtro f) {
        return jdbc.sql("""
                SELECT count(*) FROM portal.cliente c WHERE c.bufete_id = :bufete
            """ + FILTROS_BASE)
                .param(P_BUFETE, bufeteId)
                .param(P_ESTADO, f.estado() == null ? null : f.estado().name())
                .param(P_TITULAR, f.titularId())
                .param(P_TOKENS, f.tokens().toArray(String[]::new))
                .query(Long.class)
                .single();
    }

    @Override
    public Optional<ClienteAdmin> buscarAdmin(UUID bufeteId, UUID id) {
        return jdbc.sql(SELECT_ADMIN + " AND c.cliente_id = :id")
                .param(P_BUFETE, bufeteId)
                .param(P_ID, id)
                .query(ClienteJdbcRepo::mapearAdmin)
                .optional();
    }

    @Override
    public List<ClienteAdmin> clientesDeTitular(UUID bufeteId, UUID miembroId) {
        return jdbc.sql(SELECT_ADMIN + " AND c.abogado_titular_id = :miembro ORDER BY c.apellidos, c.nombres, c.cliente_id")
                .param(P_BUFETE, bufeteId)
                .param("miembro", miembroId)
                .query(ClienteJdbcRepo::mapearAdmin)
                .list();
    }

    @Override
    public List<AsignacionVista> historialTitular(UUID bufeteId, UUID clienteId) {
        return jdbc.sql("""
                SELECT a.asignacion_id, a.tipo, a.creado_en, a.actor_id, ac.nombre_completo AS actor_nombre,
                       a.anterior_id, an.nombre_completo AS anterior_nombre, a.nuevo_id,
                       nu.nombre_completo AS nuevo_nombre, a.motivo
                  FROM portal.asignacion_historial a
                  JOIN portal.miembro ac ON ac.bufete_id = a.bufete_id AND ac.usuario_id = a.actor_id
                  LEFT JOIN portal.miembro an ON an.bufete_id = a.bufete_id AND an.usuario_id = a.anterior_id
                  JOIN portal.miembro nu ON nu.bufete_id = a.bufete_id AND nu.usuario_id = a.nuevo_id
                 WHERE a.bufete_id = :bufete AND a.tipo = 'TITULAR' AND a.cliente_id = :cliente
                 ORDER BY a.creado_en DESC, a.asignacion_id
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .query((rs, n) -> new AsignacionVista(rs.getObject("asignacion_id", UUID.class),
                        TipoAsignacion.valueOf(rs.getString("tipo")), rs.getObject("creado_en", OffsetDateTime.class),
                        rs.getObject("actor_id", UUID.class), rs.getString("actor_nombre"),
                        rs.getObject("anterior_id", UUID.class), rs.getString("anterior_nombre"),
                        rs.getObject("nuevo_id", UUID.class), rs.getString("nuevo_nombre"), rs.getString("motivo")))
                .list();
    }

    @Override
    public long contarExpedientesAbiertos(UUID bufeteId, UUID clienteId) {
        return jdbc.sql("""
                SELECT count(*) FROM portal.expediente
                 WHERE bufete_id = :bufete AND cliente_id = :cliente AND cerrado_en IS NULL
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .query(Long.class)
                .single();
    }

    private static String nombreCompleto(String nombres, String apellidos) {
        return nombres + " " + apellidos;
    }

    private static FichaCliente mapearFicha(ResultSet rs, int fila) throws SQLException {
        String nombres = rs.getString(C_NOMBRES);
        String apellidos = rs.getString(C_APELLIDOS);
        return new FichaCliente(rs.getObject(COL_CLIENTE_ID, UUID.class), nombres, apellidos,
                nombreCompleto(nombres, apellidos), rs.getShort("nacionalidad_id"), rs.getString(P_NACIONALIDAD),
                rs.getObject("fecha_nacimiento", LocalDate.class), rs.getString(C_PASAPORTE), rs.getString(P_RUEX),
                rs.getString(C_TELEFONO), rs.getString("email_contacto"), rs.getString("direccion_pa"),
                rs.getObject(COL_TITULAR_ID, UUID.class), rs.getString(COL_TITULAR_NOMBRE),
                ClienteEstado.valueOf(rs.getString(P_ESTADO)), rs.getObject("archivado_en", OffsetDateTime.class),
                rs.getInt(P_REVISION), rs.getObject("creado_en", OffsetDateTime.class), null, false, null);
    }

    private static ClienteResumen mapearResumen(ResultSet rs, int fila) throws SQLException {
        String nombres = rs.getString(C_NOMBRES);
        String apellidos = rs.getString(C_APELLIDOS);
        return new ClienteResumen(rs.getObject(COL_CLIENTE_ID, UUID.class), nombres, apellidos,
                nombreCompleto(nombres, apellidos), rs.getString(P_NACIONALIDAD), rs.getString(P_RUEX),
                ClienteEstado.valueOf(rs.getString(P_ESTADO)), rs.getObject(COL_TITULAR_ID, UUID.class),
                rs.getString(COL_TITULAR_NOMBRE), NivelAcceso.valueOf(rs.getString("nivel")), rs.getInt(P_REVISION));
    }

    private static ClienteAdmin mapearAdmin(ResultSet rs, int fila) throws SQLException {
        String nombres = rs.getString(C_NOMBRES);
        String apellidos = rs.getString(C_APELLIDOS);
        return new ClienteAdmin(rs.getObject(COL_CLIENTE_ID, UUID.class), nombres, apellidos,
                nombreCompleto(nombres, apellidos), ClienteEstado.valueOf(rs.getString(P_ESTADO)),
                rs.getObject(COL_TITULAR_ID, UUID.class), rs.getString(COL_TITULAR_NOMBRE),
                rs.getLong("expedientes"), rs.getLong("expedientes_abiertos"), rs.getInt(P_REVISION));
    }
}
