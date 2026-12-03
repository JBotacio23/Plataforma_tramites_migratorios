package pa.tramites.portal.reportes.infra;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.reportes.app.ReportesRepositorio;
import pa.tramites.portal.reportes.dominio.ReportesVistas.DisponibilidadEntidad;
import pa.tramites.portal.reportes.dominio.ReportesVistas.IntentoTecnico;
import pa.tramites.portal.reportes.dominio.ReportesVistas.LineaBase;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Periodo;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Reutilizado;
import pa.tramites.portal.reportes.dominio.ReportesVistas.SubsanacionRequisito;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Tablero;

/**
 * SQL de los reportes. Filtra por bufete (ademas de RLS) y por periodo en hora de Panama. Las fechas del periodo son
 * inclusivas: {@code [desde 00:00, hasta + 1 dia 00:00)}.
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class ReportesJdbcRepo implements ReportesRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_DESDE = "desde";
    private static final String P_HASTA = "hasta";
    private static final String P_USUARIO = "usuario";
    private static final String C_CODIGO = "codigo";
    private static final String D_CREADO_EN = "d.creado_en";
    /** Rango del periodo sobre una columna timestamptz, en hora de Panama. */
    private static final String EN_PERIODO = " >= (CAST(:desde AS date)::timestamp AT TIME ZONE 'America/Panama')"
            + " AND %s < ((CAST(:hasta AS date) + 1)::timestamp AT TIME ZONE 'America/Panama')";

    private final JdbcClient jdbc;

    public ReportesJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static String periodo(String columna) {
        return columna + EN_PERIODO.formatted(columna);
    }

    @Override
    public Tablero tablero(UUID bufeteId, UUID usuarioId, LocalDate hoy) {
        return jdbc.sql("""
                WITH umbral AS (SELECT umbral_alerta_dias AS dias FROM portal.bufete WHERE bufete_id = :bufete),
                     exp AS (SELECT e.* FROM portal.expediente e
                              WHERE e.bufete_id = :bufete AND e.cerrado_en IS NULL
                                AND portal.fn_acceso_expediente(e.expediente_id))
                SELECT (SELECT count(*) FROM portal.cliente c
                         WHERE c.bufete_id = :bufete AND c.estado = 'ACTIVO'
                           AND portal.fn_acceso_cliente(c.cliente_id)) AS clientes,
                       count(*) FILTER (WHERE fase = 'BORRADOR') AS borradores,
                       count(*) FILTER (WHERE fase = 'EN_REVISION_INTERNA') AS revision,
                       count(*) FILTER (WHERE fase = 'REQUIERE_SUBSANACION') AS subsanacion,
                       count(*) FILTER (WHERE fase = 'LISTO_PARA_PRESENTAR') AS listos,
                       count(*) FILTER (WHERE vence_en < :hoy) AS vencidos,
                       count(*) FILTER (WHERE vence_en >= :hoy AND vence_en <= :hoy + (SELECT dias FROM umbral)) AS cercanos,
                       (SELECT dias FROM umbral) AS dias,
                       count(*) FILTER (WHERE fase = 'EN_REVISION_INTERNA' AND revisor_id = :usuario) AS asignadas
                  FROM exp
                """)
                .param(P_BUFETE, bufeteId).param(P_USUARIO, usuarioId).param("hoy", hoy)
                .query((rs, i) -> new Tablero(rs.getLong("clientes"), rs.getLong("borradores"), rs.getLong("revision"),
                        rs.getLong("subsanacion"), rs.getLong("listos"), rs.getLong("vencidos"), rs.getLong("cercanos"),
                        rs.getInt("dias"), rs.getLong("asignadas")))
                .single();
    }

    @Override
    public UUID insertarLineaBase(UUID bufeteId, UUID usuarioId, LocalDate desde, LocalDate hasta, int muestra,
                                  String metodo, BigDecimal tiempoMedianoMin, String observaciones) {
        return jdbc.sql("""
                INSERT INTO portal.linea_base (bufete_id, periodo_desde, periodo_hasta, muestra, metodo,
                                               tiempo_mediano_min, observaciones, registrada_por)
                VALUES (:bufete, :desde, :hasta, :muestra, :metodo, :tiempo, :obs, :usuario)
                RETURNING linea_base_id
                """)
                .param(P_BUFETE, bufeteId).param(P_DESDE, desde).param(P_HASTA, hasta).param("muestra", muestra)
                .param("metodo", metodo).param("tiempo", tiempoMedianoMin).param("obs", observaciones)
                .param(P_USUARIO, usuarioId)
                .query(UUID.class).single();
    }

    @Override
    public List<LineaBase> lineasBase(UUID bufeteId) {
        return jdbc.sql("""
                SELECT l.linea_base_id, l.periodo_desde, l.periodo_hasta, l.muestra, l.metodo, l.tiempo_mediano_min,
                       l.observaciones, m.nombre_completo, l.registrada_en
                  FROM portal.linea_base l
                  JOIN portal.miembro m ON m.bufete_id = l.bufete_id AND m.usuario_id = l.registrada_por
                 WHERE l.bufete_id = :bufete
                 ORDER BY l.registrada_en DESC
                """)
                .param(P_BUFETE, bufeteId)
                .query((rs, i) -> new LineaBase(rs.getObject("linea_base_id", UUID.class),
                        new Periodo(rs.getObject("periodo_desde", LocalDate.class),
                                rs.getObject("periodo_hasta", LocalDate.class)),
                        rs.getInt("muestra"), rs.getString("metodo"), rs.getBigDecimal("tiempo_mediano_min"),
                        rs.getString("observaciones"), rs.getString("nombre_completo"),
                        rs.getObject("registrada_en", OffsetDateTime.class)))
                .list();
    }

    @Override
    public List<HitosExpediente> hitosPreparacion(UUID bufeteId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql("""
                SELECT e.codigo, e.es_demostracion,
                       (SELECT min(h.ocurrido_en) FROM portal.expediente_hito h
                         WHERE h.bufete_id = e.bufete_id AND h.expediente_id = e.expediente_id
                           AND h.tipo = 'APERTURA' AND NOT h.excluido) AS apertura,
                       (SELECT min(h.ocurrido_en) FROM portal.expediente_hito h
                         WHERE h.bufete_id = e.bufete_id AND h.expediente_id = e.expediente_id
                           AND h.tipo = 'REMISION' AND NOT h.excluido) AS remision,
                       (SELECT string_agg(DISTINCT h.motivo_exclusion, '; ') FROM portal.expediente_hito h
                         WHERE h.bufete_id = e.bufete_id AND h.expediente_id = e.expediente_id AND h.excluido) AS motivos
                  FROM portal.expediente e
                 WHERE e.bufete_id = :bufete AND\s""" + periodo("e.creado_en") + " ORDER BY e.codigo")
                .param(P_BUFETE, bufeteId).param(P_DESDE, desde).param(P_HASTA, hasta)
                .query((rs, i) -> new HitosExpediente(rs.getString(C_CODIGO), rs.getBoolean("es_demostracion"),
                        rs.getObject("apertura", OffsetDateTime.class), rs.getObject("remision", OffsetDateTime.class),
                        rs.getString("motivos")))
                .list();
    }

    @Override
    public long expedientesRevisados(UUID bufeteId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql("SELECT count(DISTINCT d.expediente_id) FROM portal.decision_revision d WHERE d.bufete_id = :bufete AND "
                        + periodo(D_CREADO_EN))
                .param(P_BUFETE, bufeteId).param(P_DESDE, desde).param(P_HASTA, hasta).query(Long.class).single();
    }

    @Override
    public long expedientesObservados(UUID bufeteId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql("SELECT count(DISTINCT d.expediente_id) FROM portal.decision_revision d WHERE d.bufete_id = :bufete "
                        + "AND d.tipo IN ('OBSERVAR_DOCUMENTO', 'OBSERVAR_EXPEDIENTE') AND " + periodo(D_CREADO_EN))
                .param(P_BUFETE, bufeteId).param(P_DESDE, desde).param(P_HASTA, hasta).query(Long.class).single();
    }

    @Override
    public List<SubsanacionRequisito> subsanaciones(UUID bufeteId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql("""
                SELECT COALESCE(rd.nombre, 'Expediente completo') AS requisito,
                       count(DISTINCT d.expediente_id) AS casos, count(*) AS observaciones
                  FROM portal.decision_revision d
                  LEFT JOIN portal.requisito_expediente r ON r.bufete_id = d.bufete_id AND r.requisito_id = d.requisito_id
                  LEFT JOIN catalogo.requisito_def rd ON rd.requisito_def_id = r.requisito_def_id
                 WHERE d.bufete_id = :bufete AND d.tipo IN ('OBSERVAR_DOCUMENTO', 'OBSERVAR_EXPEDIENTE') AND\s"""
                        + periodo(D_CREADO_EN) + " GROUP BY 1 ORDER BY casos DESC, requisito")
                .param(P_BUFETE, bufeteId).param(P_DESDE, desde).param(P_HASTA, hasta)
                .query((rs, i) -> new SubsanacionRequisito(rs.getString("requisito"), rs.getLong("casos"),
                        rs.getLong("observaciones")))
                .list();
    }

    @Override
    public List<Reutilizado> reutilizados(UUID bufeteId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql("""
                SELECT a.adjunto_id, a.documento_id, e.codigo, rd.nombre AS requisito, a.creado_en
                  FROM portal.adjunto a
                  JOIN portal.expediente_version v ON v.bufete_id = a.bufete_id AND v.version_id = a.version_id
                  JOIN portal.expediente e ON e.bufete_id = v.bufete_id AND e.expediente_id = v.expediente_id
                  JOIN portal.requisito_expediente r ON r.bufete_id = a.bufete_id AND r.requisito_id = a.requisito_id
                  JOIN catalogo.requisito_def rd ON rd.requisito_def_id = r.requisito_def_id
                 WHERE a.bufete_id = :bufete AND a.origen = 'REUTILIZADO' AND\s"""
                        + periodo("a.creado_en") + " ORDER BY a.creado_en DESC")
                .param(P_BUFETE, bufeteId).param(P_DESDE, desde).param(P_HASTA, hasta)
                .query((rs, i) -> new Reutilizado(rs.getObject("adjunto_id", UUID.class),
                        rs.getObject("documento_id", UUID.class), rs.getString(C_CODIGO), rs.getString("requisito"),
                        rs.getObject("creado_en", OffsetDateTime.class)))
                .list();
    }

    @Override
    public long cargasNuevas(UUID bufeteId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql("SELECT count(*) FROM portal.adjunto a WHERE a.bufete_id = :bufete AND a.origen = 'CARGA_NUEVA' AND "
                        + periodo("a.creado_en"))
                .param(P_BUFETE, bufeteId).param(P_DESDE, desde).param(P_HASTA, hasta).query(Long.class).single();
    }

    @Override
    public List<DisponibilidadEntidad> disponibilidad(UUID bufeteId, LocalDate desde, LocalDate hasta) {
        // Una consulta caducada o invalidada se clasifica por la respuesta que tuvo (estado_previo). Las copiadas al
        // abrir una subsanacion no se cuentan: no hubo una nueva consulta a la entidad.
        return jdbc.sql("""
                WITH c AS (
                    SELECT ce.entidad_codigo, ce.origen,
                           CASE WHEN ce.estado IN ('CADUCADA', 'INVALIDADA') THEN COALESCE(ce.estado_previo, ce.estado)
                                ELSE ce.estado END AS respuesta
                      FROM portal.consulta_externa ce
                     WHERE ce.bufete_id = :bufete AND ce.copiada_de_consulta_id IS NULL AND\s"""
                        + periodo("ce.consultada_en") + """
                )
                SELECT ent.codigo, ent.nombre, count(c.entidad_codigo) AS consultas,
                       count(*) FILTER (WHERE c.respuesta = 'COINCIDE') AS coincide,
                       count(*) FILTER (WHERE c.respuesta = 'NO_COINCIDE') AS no_coincide,
                       count(*) FILTER (WHERE c.respuesta = 'SIN_CONEXION') AS sin_conexion,
                       count(*) FILTER (WHERE c.respuesta IN ('DESCONOCIDO', 'PENDIENTE')) AS desconocido,
                       count(*) FILTER (WHERE c.origen = 'SIMULADO') AS simuladas,
                       count(*) FILTER (WHERE c.origen = 'MANUAL') AS manuales,
                       count(*) FILTER (WHERE c.origen = 'ENTIDAD') AS reales
                  FROM catalogo.entidad_externa ent
                  LEFT JOIN c ON c.entidad_codigo = ent.codigo
                 GROUP BY ent.codigo, ent.nombre
                 ORDER BY ent.codigo
                """)
                .param(P_BUFETE, bufeteId).param(P_DESDE, desde).param(P_HASTA, hasta)
                .query((rs, i) -> new DisponibilidadEntidad(rs.getString(C_CODIGO), rs.getString("nombre"),
                        rs.getLong("consultas"), rs.getLong("coincide"), rs.getLong("no_coincide"),
                        rs.getLong("sin_conexion"), rs.getLong("desconocido"), rs.getLong("simuladas"),
                        rs.getLong("manuales"), rs.getLong("reales")))
                .list();
    }

    @Override
    public List<IntentoTecnico> intentos(UUID bufeteId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql("""
                SELECT ce.entidad_codigo, ci.resultado_tecnico, ci.simulado, count(*) AS n
                  FROM portal.consulta_intento ci
                  JOIN portal.consulta_externa ce ON ce.bufete_id = ci.bufete_id AND ce.consulta_id = ci.consulta_id
                 WHERE ci.bufete_id = :bufete AND\s""" + periodo("ci.inicio") + """
                 GROUP BY 1, 2, 3 ORDER BY 1, 2, 3
                """)
                .param(P_BUFETE, bufeteId).param(P_DESDE, desde).param(P_HASTA, hasta)
                .query((rs, i) -> new IntentoTecnico(rs.getString("entidad_codigo"), rs.getString("resultado_tecnico"),
                        rs.getBoolean("simulado"), rs.getLong("n")))
                .list();
    }

    @Override
    public void registrarExportacion(UUID bufeteId, UUID usuarioId, String tipo, String formato, String filtrosJson) {
        jdbc.sql("""
                INSERT INTO portal.exportacion_log (bufete_id, usuario_id, tipo, formato, filtros)
                VALUES (:bufete, :usuario, :tipo, :formato, CAST(:filtros AS jsonb))
                """)
                .param(P_BUFETE, bufeteId).param(P_USUARIO, usuarioId).param("tipo", tipo).param("formato", formato)
                .param("filtros", filtrosJson)
                .update();
    }
}
