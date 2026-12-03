package pa.tramites.portal.auditoria.infra;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaRepositorio;
import pa.tramites.portal.auditoria.dominio.EventoAuditoria;
import pa.tramites.portal.comun.Pagina;

/** SQL parametrizado de la auditoria. Los filtros opcionales son parte de una consulta estatica (sin concatenar). */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class AuditoriaJdbcRepo implements AuditoriaRepositorio {
    private static final String P_BUFETE = "bufete";
    private static final String P_ACCION = "accion";


    private static final String SQL_INSERTAR = """
            select portal.registrar_auditoria(
                CAST(:bufete AS uuid), :actorTipo, CAST(:actorId AS uuid), :accion, CAST(:objetoTipo AS text),
                CAST(:objetoId AS uuid), CAST(:detalle AS jsonb), CAST(:ip AS inet), CAST(:correlacion AS uuid))""";

    private static final String FILTROS = """
             WHERE (bufete_id = portal.ctx_bufete() OR (bufete_id IS NULL AND portal.ctx_es_proveedor()))
               AND (CAST(:actor AS uuid) IS NULL OR actor_id = CAST(:actor AS uuid))
               AND (CAST(:accion AS text) IS NULL OR accion = CAST(:accion AS text))
               AND (CAST(:objetoTipo AS text) IS NULL OR objeto_tipo = CAST(:objetoTipo AS text))
               AND (CAST(:objetoId AS uuid) IS NULL OR objeto_id = CAST(:objetoId AS uuid))
               AND (CAST(:desde AS timestamptz) IS NULL OR ocurrido_en >= CAST(:desde AS timestamptz))
               AND (CAST(:hasta AS timestamptz) IS NULL OR ocurrido_en <= CAST(:hasta AS timestamptz))
               AND (NOT :soloPermisos OR accion IN ('MIEMBRO_CREADO', 'MIEMBRO_DESACTIVADO', 'MIEMBRO_REACTIVADO',
                    'ROLES_CAMBIADOS', 'IDONEIDAD_ACTUALIZADA', 'INVITACION_CREADA', 'INVITACION_REVOCADA',
                    'INVITACION_ACEPTADA', 'ACCESO_DENEGADO', 'RECUPERACION_ENLACE_GENERADO', 'TITULAR_ASIGNADO',
                    'DELEGACION_OTORGADA', 'DELEGACION_REVOCADA', 'RESPONSABLE_REASIGNADO', 'REVISOR_ASIGNADO'))""";

    private static final String SQL_LISTAR = """
            SELECT evento_id, bufete_id, actor_tipo, actor_id, accion, objeto_tipo, objeto_id, detalle::text AS detalle,
                   host(ip) AS ip, correlacion, ocurrido_en
              FROM portal.auditoria_evento""" + " " + FILTROS + """
             ORDER BY evento_id DESC
             LIMIT :limite OFFSET :desplazamiento""";

    private static final String SQL_CONTAR = "SELECT count(*) FROM portal.auditoria_evento " + FILTROS;

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public AuditoriaJdbcRepo(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public long insertar(UUID bufeteId, String actorTipo, UUID actorId, String accion, String objetoTipo,
                         UUID objetoId, String detalleJson, String ip, UUID correlacion) {
        return jdbc.sql(SQL_INSERTAR)
                .param(P_BUFETE, texto(bufeteId))
                .param("actorTipo", actorTipo)
                .param("actorId", texto(actorId))
                .param(P_ACCION, accion)
                .param("objetoTipo", objetoTipo)
                .param("objetoId", texto(objetoId))
                .param("detalle", detalleJson)
                .param("ip", ip)
                .param("correlacion", texto(correlacion))
                .query(Long.class)
                .single();
    }

    @Override
    public Pagina<EventoAuditoria> listar(Filtro f, int pagina, int tamano) {
        List<EventoAuditoria> items = jdbc.sql(SQL_LISTAR)
                .params(parametros(f))
                .param("limite", tamano)
                .param("desplazamiento", (long) pagina * tamano)
                .query(this::mapear)
                .list();
        long total = jdbc.sql(SQL_CONTAR).params(parametros(f)).query(Long.class).single();
        return new Pagina<>(items, pagina, tamano, total);
    }

    @Override
    public Long primeraRuptura(UUID bufeteId) {
java.util.List<Long> filas = jdbc.sql("select portal.verificar_cadena_auditoria(CAST(:bufete AS uuid))")                .param(P_BUFETE, texto(bufeteId))                .query((rs, n) -> {                    long v = rs.getLong(1);                    return rs.wasNull() ? null : v;                })                .list();        return filas.isEmpty() ? null : filas.get(0);
    }

    @Override
    public long contar(UUID bufeteId) {
        return jdbc.sql("SELECT count(*) FROM portal.auditoria_evento WHERE bufete_id IS NOT DISTINCT FROM CAST(:bufete AS uuid)")
                .param(P_BUFETE, texto(bufeteId))
                .query(Long.class)
                .single();
    }

    private static Map<String, Object> parametros(Filtro f) {
        java.util.HashMap<String, Object> p = new java.util.HashMap<>();
        p.put("actor", texto(f.actor()));
        p.put(P_ACCION, f.accion());
        p.put("objetoTipo", f.objetoTipo());
        p.put("objetoId", texto(f.objetoId()));
        p.put("desde", f.desde() == null ? null : f.desde().toString());
        p.put("hasta", f.hasta() == null ? null : f.hasta().toString());
        p.put("soloPermisos", f.soloPermisos());
        return p;
    }

    private static String texto(UUID id) {
        return id == null ? null : id.toString();
    }

    private EventoAuditoria mapear(ResultSet rs, int fila) throws SQLException {
        try {
            Map<String, Object> detalle = mapper.readValue(rs.getString("detalle"), new TypeReference<>() { });
            return new EventoAuditoria(rs.getLong("evento_id"), rs.getObject("bufete_id", UUID.class),
                    rs.getString("actor_tipo"), rs.getObject("actor_id", UUID.class), rs.getString(P_ACCION),
                    rs.getString("objeto_tipo"), rs.getObject("objeto_id", UUID.class), detalle, rs.getString("ip"),
                    rs.getObject("correlacion", UUID.class), rs.getObject("ocurrido_en", OffsetDateTime.class));
        } catch (JsonProcessingException e) {
            throw new SQLException("Detalle de auditoria ilegible", e);
        }
    }
}
