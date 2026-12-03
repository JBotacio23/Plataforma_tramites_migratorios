package pa.tramites.portal.privacidad.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.privacidad.app.PrivacidadRepositorio;
import pa.tramites.portal.privacidad.dominio.AccionRetencion;
import pa.tramites.portal.privacidad.dominio.EstadoIncidente;
import pa.tramites.portal.privacidad.dominio.EstadoSolicitud;
import pa.tramites.portal.privacidad.dominio.Impacto;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Incidente;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Persona;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Politica;
import pa.tramites.portal.privacidad.dominio.PrivacidadVistas.Solicitud;
import pa.tramites.portal.privacidad.dominio.TipoDato;
import pa.tramites.portal.privacidad.dominio.TipoSolicitud;

/** SQL parametrizado de V20. Los CHECK de la tabla son la ultima linea de defensa de las reglas del servicio. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class PrivacidadJdbcRepo implements PrivacidadRepositorio {

    private static final String P_BUFETE = "bufete";
    private static final String P_ID = "id";
    private static final String P_REVISION = "revision";
    private static final String P_PLAZO = "plazo";
    private static final String C_IMPACTO = "impacto";
    private static final String C_MEDIDAS = "medidas";
    private static final String C_ESTADO = "estado";
    private static final String C_ACCION = "accion";
    private static final String P_USUARIO = "usuario";

    private static final String SELECT_INCIDENTE = """
            SELECT i.incidente_id, i.titulo, i.descripcion, i.impacto, i.medidas, i.responsable_id, mr.nombre_completo AS resp,
                   i.detectado_en, i.contenido_en, i.cerrado_en, i.estado, i.registrado_por, mg.nombre_completo AS reg,
                   i.registrado_en, i.revision
              FROM portal.incidente_seguridad i
              JOIN portal.miembro mr ON mr.bufete_id = i.bufete_id AND mr.usuario_id = i.responsable_id
              JOIN portal.miembro mg ON mg.bufete_id = i.bufete_id AND mg.usuario_id = i.registrado_por
            """;

    private static final String SELECT_SOLICITUD = """
            SELECT s.solicitud_id, s.cliente_id, CASE WHEN c.cliente_id IS NULL THEN NULL
                   ELSE c.nombres || ' ' || c.apellidos END AS cliente, s.tipo, s.solicitante, s.legitimacion,
                   s.legitimacion_verificada, s.recibida_en, s.vence_en, s.estado, s.respuesta, s.respondida_en,
                   s.respondida_por, mr.nombre_completo AS resp, s.registrada_por, mg.nombre_completo AS reg, s.revision
              FROM portal.solicitud_derechos s
              LEFT JOIN portal.cliente c ON c.bufete_id = s.bufete_id AND c.cliente_id = s.cliente_id
              LEFT JOIN portal.miembro mr ON mr.bufete_id = s.bufete_id AND mr.usuario_id = s.respondida_por
              JOIN portal.miembro mg ON mg.bufete_id = s.bufete_id AND mg.usuario_id = s.registrada_por
            """;

    private final JdbcClient jdbc;

    public PrivacidadJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ===== incidentes =====

    @Override
    public UUID insertarIncidente(UUID bufeteId, UUID registradoPor, NuevoIncidente n) {
        return jdbc.sql("""
                INSERT INTO portal.incidente_seguridad (bufete_id, titulo, descripcion, impacto, medidas, responsable_id,
                                                        detectado_en, registrado_por)
                VALUES (:bufete, :titulo, :descripcion, :impacto, :medidas, :responsable, :detectado, :registrado)
                RETURNING incidente_id
                """)
                .param(P_BUFETE, bufeteId).param("titulo", n.titulo()).param("descripcion", n.descripcion())
                .param(C_IMPACTO, n.impacto().name()).param(C_MEDIDAS, n.medidas())
                .param("responsable", n.responsableId()).param("detectado", n.detectadoEn())
                .param("registrado", registradoPor)
                .query(UUID.class).single();
    }

    @Override
    public List<Incidente> incidentes(UUID bufeteId, EstadoIncidente estado) {
        return jdbc.sql(SELECT_INCIDENTE + """
                 WHERE i.bufete_id = :bufete AND (CAST(:estado AS text) IS NULL OR i.estado = :estado)
                 ORDER BY (i.estado = 'CERRADO'), i.detectado_en DESC
                """)
                .param(P_BUFETE, bufeteId).param(C_ESTADO, estado == null ? null : estado.name())
                .query(PrivacidadJdbcRepo::incidente).list();
    }

    @Override
    public Optional<Incidente> incidente(UUID bufeteId, UUID incidenteId) {
        return jdbc.sql(SELECT_INCIDENTE + " WHERE i.bufete_id = :bufete AND i.incidente_id = :id")
                .param(P_BUFETE, bufeteId).param(P_ID, incidenteId)
                .query(PrivacidadJdbcRepo::incidente).optional();
    }

    @Override
    public int actualizarIncidente(UUID bufeteId, UUID incidenteId, CambioIncidente c, int revision) {
        return jdbc.sql("""
                UPDATE portal.incidente_seguridad
                   SET estado = :estado, impacto = :impacto, medidas = :medidas, responsable_id = :responsable,
                       contenido_en = :contenido, cerrado_en = :cerrado, revision = revision + 1
                 WHERE bufete_id = :bufete AND incidente_id = :id AND revision = :revision
                """)
                .param(C_ESTADO, c.estado().name()).param(C_IMPACTO, c.impacto().name()).param(C_MEDIDAS, c.medidas())
                .param("responsable", c.responsableId()).param("contenido", c.contenidoEn())
                .param("cerrado", c.cerradoEn()).param(P_BUFETE, bufeteId).param(P_ID, incidenteId)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public boolean esMiembroActivo(UUID bufeteId, UUID usuarioId) {
        return jdbc.sql("""
                SELECT count(*) FROM portal.miembro
                 WHERE bufete_id = :bufete AND usuario_id = :id AND activo
                """)
                .param(P_BUFETE, bufeteId).param(P_ID, usuarioId).query(Long.class).single() > 0;
    }

    private static Incidente incidente(ResultSet rs, int fila) throws SQLException {
        return new Incidente(rs.getObject("incidente_id", UUID.class), rs.getString("titulo"),
                rs.getString("descripcion"), Impacto.valueOf(rs.getString(C_IMPACTO)), rs.getString(C_MEDIDAS),
                new Persona(rs.getObject("responsable_id", UUID.class), rs.getString("resp")),
                rs.getObject("detectado_en", OffsetDateTime.class), rs.getObject("contenido_en", OffsetDateTime.class),
                rs.getObject("cerrado_en", OffsetDateTime.class), EstadoIncidente.valueOf(rs.getString(C_ESTADO)),
                new Persona(rs.getObject("registrado_por", UUID.class), rs.getString("reg")),
                rs.getObject("registrado_en", OffsetDateTime.class), rs.getInt(P_REVISION));
    }

    // ===== solicitudes =====

    @Override
    public UUID insertarSolicitud(UUID bufeteId, UUID registradaPor, NuevaSolicitud n) {
        return jdbc.sql("""
                INSERT INTO portal.solicitud_derechos (bufete_id, cliente_id, tipo, solicitante, legitimacion,
                                                       legitimacion_verificada, recibida_en, vence_en, registrada_por)
                VALUES (:bufete, :cliente, :tipo, :solicitante, :legitimacion, :verificada, :recibida, :vence, :registrada)
                RETURNING solicitud_id
                """)
                .param(P_BUFETE, bufeteId).param("cliente", n.clienteId()).param("tipo", n.tipo().name())
                .param("solicitante", n.solicitante()).param("legitimacion", n.legitimacion())
                .param("verificada", n.legitimacionVerificada()).param("recibida", n.recibidaEn())
                .param("vence", n.venceEn()).param("registrada", registradaPor)
                .query(UUID.class).single();
    }

    @Override
    public List<Solicitud> solicitudes(UUID bufeteId, EstadoSolicitud estado, LocalDate hoy) {
        return jdbc.sql(SELECT_SOLICITUD + """
                 WHERE s.bufete_id = :bufete AND (CAST(:estado AS text) IS NULL OR s.estado = :estado)
                 ORDER BY (s.estado IN ('RESPONDIDA', 'RECHAZADA')), s.vence_en, s.registrada_en
                """)
                .param(P_BUFETE, bufeteId).param(C_ESTADO, estado == null ? null : estado.name())
                .query((rs, i) -> solicitud(rs, hoy)).list();
    }

    @Override
    public Optional<Solicitud> solicitud(UUID bufeteId, UUID solicitudId, LocalDate hoy) {
        return jdbc.sql(SELECT_SOLICITUD + " WHERE s.bufete_id = :bufete AND s.solicitud_id = :id")
                .param(P_BUFETE, bufeteId).param(P_ID, solicitudId)
                .query((rs, i) -> solicitud(rs, hoy)).optional();
    }

    @Override
    public int responderSolicitud(UUID bufeteId, UUID solicitudId, EstadoSolicitud estado, String respuesta,
                                  boolean legitimacionVerificada, UUID respondidaPor, int revision) {
        return jdbc.sql("""
                UPDATE portal.solicitud_derechos
                   SET estado = :estado, respuesta = :respuesta, legitimacion_verificada = :verificada,
                       respondida_por = :por, respondida_en = now(), revision = revision + 1
                 WHERE bufete_id = :bufete AND solicitud_id = :id AND revision = :revision
                   AND estado IN ('RECIBIDA', 'EN_TRAMITE')
                """)
                .param(C_ESTADO, estado.name()).param("respuesta", respuesta).param("verificada", legitimacionVerificada)
                .param("por", respondidaPor).param(P_BUFETE, bufeteId).param(P_ID, solicitudId)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public int marcarEnTramite(UUID bufeteId, UUID solicitudId, int revision) {
        return jdbc.sql("""
                UPDATE portal.solicitud_derechos SET estado = 'EN_TRAMITE', revision = revision + 1
                 WHERE bufete_id = :bufete AND solicitud_id = :id AND revision = :revision AND estado = 'RECIBIDA'
                """)
                .param(P_BUFETE, bufeteId).param(P_ID, solicitudId).param(P_REVISION, revision).update();
    }

    @Override
    public boolean existeCliente(UUID bufeteId, UUID clienteId) {
        return jdbc.sql("SELECT count(*) FROM portal.cliente WHERE bufete_id = :bufete AND cliente_id = :id")
                .param(P_BUFETE, bufeteId).param(P_ID, clienteId).query(Long.class).single() > 0;
    }

    @Override
    public Integer plazoDerechos(UUID bufeteId) {
        return jdbc.sql("SELECT plazo_derechos_dias_habiles FROM portal.bufete WHERE bufete_id = :bufete")
                .param(P_BUFETE, bufeteId).query(Integer.class).optional().orElse(null);
    }

    private static Solicitud solicitud(ResultSet rs, LocalDate hoy) throws SQLException {
        LocalDate vence = rs.getObject("vence_en", LocalDate.class);
        EstadoSolicitud estado = EstadoSolicitud.valueOf(rs.getString(C_ESTADO));
        boolean abierta = estado == EstadoSolicitud.RECIBIDA || estado == EstadoSolicitud.EN_TRAMITE;
        long dias = ChronoUnit.DAYS.between(hoy, vence);
        UUID respondida = rs.getObject("respondida_por", UUID.class);
        return new Solicitud(rs.getObject("solicitud_id", UUID.class), rs.getObject("cliente_id", UUID.class),
                rs.getString("cliente"), TipoSolicitud.valueOf(rs.getString("tipo")), rs.getString("solicitante"),
                rs.getString("legitimacion"), rs.getBoolean("legitimacion_verificada"),
                rs.getObject("recibida_en", LocalDate.class), vence, dias, abierta && dias < 0, estado,
                rs.getString("respuesta"), rs.getObject("respondida_en", OffsetDateTime.class),
                respondida == null ? null : new Persona(respondida, rs.getString("resp")),
                new Persona(rs.getObject("registrada_por", UUID.class), rs.getString("reg")), rs.getInt(P_REVISION));
    }

    // ===== retencion =====

    @Override
    public List<Politica> politicas(UUID bufeteId) {
        Map<TipoDato, Politica> definidas = new EnumMap<>(TipoDato.class);
        jdbc.sql("""
                SELECT p.tipo_dato, p.accion, p.plazo_meses, p.base_legal, p.a_validar, p.actualizada_por,
                       m.nombre_completo, p.actualizada_en, p.revision
                  FROM portal.retencion_politica p
                  JOIN portal.miembro m ON m.bufete_id = p.bufete_id AND m.usuario_id = p.actualizada_por
                 WHERE p.bufete_id = :bufete
                """)
                .param(P_BUFETE, bufeteId)
                .query((rs, i) -> new Politica(TipoDato.valueOf(rs.getString("tipo_dato")), true,
                        AccionRetencion.valueOf(rs.getString(C_ACCION)), (Integer) rs.getObject("plazo_meses"),
                        rs.getString("base_legal"), rs.getBoolean("a_validar"),
                        new Persona(rs.getObject("actualizada_por", UUID.class), rs.getString("nombre_completo")),
                        rs.getObject("actualizada_en", OffsetDateTime.class), rs.getInt(P_REVISION)))
                .list().forEach(p -> definidas.put(p.tipoDato(), p));
        List<Politica> todas = new ArrayList<>();
        for (TipoDato t : TipoDato.values()) {
            todas.add(definidas.getOrDefault(t, new Politica(t, false, null, null, null, true, null, null, 0)));
        }
        return todas;
    }

    @Override
    public int guardarPolitica(UUID bufeteId, TipoDato tipo, AccionRetencion accion, Integer plazoMeses,
                               String baseLegal, boolean aValidar, UUID usuarioId, Integer revision) {
        if (revision == null || revision == 0) {
            return jdbc.sql("""
                    INSERT INTO portal.retencion_politica (bufete_id, tipo_dato, accion, plazo_meses, base_legal, a_validar,
                                                           actualizada_por)
                    VALUES (:bufete, :tipo, :accion, :plazo, :base, :validar, :usuario)
                    ON CONFLICT (bufete_id, tipo_dato) DO NOTHING
                    """)
                    .param(P_BUFETE, bufeteId).param("tipo", tipo.name()).param(C_ACCION, accion.name())
                    .param(P_PLAZO, plazoMeses).param("base", baseLegal).param("validar", aValidar)
                    .param(P_USUARIO, usuarioId)
                    .update();
        }
        return jdbc.sql("""
                UPDATE portal.retencion_politica
                   SET accion = :accion, plazo_meses = :plazo, base_legal = :base, a_validar = :validar,
                       actualizada_por = :usuario, actualizada_en = now(), revision = revision + 1
                 WHERE bufete_id = :bufete AND tipo_dato = :tipo AND revision = :revision
                """)
                .param(C_ACCION, accion.name()).param(P_PLAZO, plazoMeses).param("base", baseLegal)
                .param("validar", aValidar).param(P_USUARIO, usuarioId).param(P_BUFETE, bufeteId)
                .param("tipo", tipo.name()).param(P_REVISION, revision)
                .update();
    }

    @Override
    public long candidatos(UUID bufeteId, TipoDato tipo, int plazoMeses) {
        String sql = switch (tipo) {
            case CLIENTE_ARCHIVADO -> """
                    SELECT count(*) FROM portal.cliente
                     WHERE bufete_id = :bufete AND estado = 'ARCHIVADO'
                       AND archivado_en < now() - make_interval(months => :plazo)
                    """;
            case EXPEDIENTE_CERRADO -> """
                    SELECT count(*) FROM portal.expediente
                     WHERE bufete_id = :bufete AND cerrado_en < now() - make_interval(months => :plazo)
                    """;
            case DOCUMENTO -> """
                    SELECT count(*) FROM portal.documento d
                      JOIN portal.cliente c ON c.bufete_id = d.bufete_id AND c.cliente_id = d.cliente_id
                     WHERE d.bufete_id = :bufete AND c.estado = 'ARCHIVADO'
                       AND c.archivado_en < now() - make_interval(months => :plazo)
                    """;
            case NOTIFICACION -> """
                    SELECT count(*) FROM portal.notificacion
                     WHERE bufete_id = :bufete AND leida_en IS NOT NULL
                       AND creada_en < now() - make_interval(months => :plazo)
                    """;
            case SESION -> null;
        };
        if (sql == null) {
            return 0;
        }
        return jdbc.sql(sql).param(P_BUFETE, bufeteId).param(P_PLAZO, plazoMeses).query(Long.class).single();
    }

    @Override
    public int borrarNotificacionesLeidas(UUID bufeteId, int plazoMeses) {
        return jdbc.sql("""
                DELETE FROM portal.notificacion
                 WHERE bufete_id = :bufete AND leida_en IS NOT NULL
                   AND creada_en < now() - make_interval(months => :plazo)
                """)
                .param(P_BUFETE, bufeteId).param(P_PLAZO, plazoMeses).update();
    }

    @Override
    public Ejecucion registrarEjecucion(UUID bufeteId, boolean simulacro, String resumenJson, UUID usuarioId) {
        return jdbc.sql("""
                INSERT INTO portal.retencion_ejecucion (bufete_id, simulacro, resumen, ejecutada_por)
                VALUES (:bufete, :simulacro, CAST(:resumen AS jsonb), :usuario)
                RETURNING ejecucion_id, ejecutada_en
                """)
                .param(P_BUFETE, bufeteId).param("simulacro", simulacro).param("resumen", resumenJson)
                .param(P_USUARIO, usuarioId)
                .query((rs, i) -> new Ejecucion(rs.getObject("ejecucion_id", UUID.class),
                        rs.getObject("ejecutada_en", OffsetDateTime.class)))
                .single();
    }
}
