package pa.tramites.portal;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.auditoria.dominio.ActorTipo;
import pa.tramites.portal.catalogo.dominio.AccionCatalogo;
import pa.tramites.portal.catalogo.dominio.AlcanceModalidad;
import pa.tramites.portal.catalogo.dominio.EntidadExterna;
import pa.tramites.portal.catalogo.dominio.EstadoFormulario;
import pa.tramites.portal.catalogo.dominio.ReglaFecha;
import pa.tramites.portal.catalogo.dominio.TipoCampo;
import pa.tramites.portal.catalogo.dominio.TipoRequisito;
import pa.tramites.portal.catalogo.dominio.TipoVerificacion;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.TipoAsignacion;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.expedientes.dominio.Fase;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.expedientes.dominio.TipoHito;
import pa.tramites.portal.notificaciones.dominio.TipoNotificacion;
import pa.tramites.portal.bufete.dominio.ModoBufete;
import pa.tramites.portal.equipo.dominio.EstadoInvitacion;
import pa.tramites.portal.notificaciones.app.Mensajero;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.testsupport.PostgresTestSupport;

/**
 * R-09 (leccion del legacy): los literales de los CHECK y los valores que escribe el codigo viven en UN enum Java y se
 * prueban por paridad contra {@code pg_constraint}.
 */
@Tag("R-09")
class EnumsVsCheckTest {

    private static final Pattern LITERAL = Pattern.compile("'([A-Z0-9_]+)'");

    private static Set<String> literalesDelCheck(String tabla, String columna) throws SQLException {
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "select pg_get_constraintdef(oid) from pg_constraint where contype = 'c' and conrelid = ?::regclass")) {
            ps.setString(1, tabla);
            Set<String> literales = new TreeSet<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String def = rs.getString(1);
                    if (def.contains(columna)) {
                        Matcher m = LITERAL.matcher(def);
                        while (m.find()) {
                            literales.add(m.group(1));
                        }
                    }
                }
            }
            return literales;
        }
    }

    private static <E extends Enum<E>> Set<String> nombres(Class<E> tipo) {
        return new TreeSet<>(Arrays.stream(tipo.getEnumConstants()).map(Enum::name).toList());
    }

    @Test
    void rolesDeMiembroCoincidenConElCheckDeMiembroRolEInvitacion() throws SQLException {
        Set<String> deMiembro = new TreeSet<>(Rol.deMiembro().stream().map(Enum::name).toList());
        assertThat(literalesDelCheck("portal.miembro_rol", "rol")).isEqualTo(deMiembro);
        assertThat(literalesDelCheck("portal.invitacion", "roles")).isEqualTo(deMiembro);
        assertThat(Rol.values()).as("PROVEEDOR es el unico rol fuera de miembro_rol").hasSize(deMiembro.size() + 1);
    }

    @Test
    void estadoDeInvitacionCoincideConElCheck() throws SQLException {
        assertThat(literalesDelCheck("portal.invitacion", "estado")).isEqualTo(nombres(EstadoInvitacion.class));
    }

    @Test
    void modoDeBufeteCoincideConElCheck() throws SQLException {
        assertThat(literalesDelCheck("portal.bufete", "modo")).isEqualTo(nombres(ModoBufete.class));
    }

    @Test
    void tipoDeOrganizacionCoincideConElCheck() throws SQLException {
        assertThat(literalesDelCheck("portal.bufete", "tipo_organizacion"))
                .isEqualTo(nombres(pa.tramites.portal.bufete.dominio.TipoOrganizacion.class));
    }

    @Test
    void tipoDeActorDeAuditoriaCoincideConElCheck() throws SQLException {
        assertThat(literalesDelCheck("portal.auditoria_evento", "actor_tipo")).isEqualTo(nombres(ActorTipo.class));
    }

    @Test
    void tipoDeMensajeSalienteCoincideConElCheck() throws SQLException {
        assertThat(literalesDelCheck("portal.mensaje_saliente", "tipo")).isEqualTo(nombres(Mensajero.Tipo.class));
    }

    /** Literales de la lista 'columna = ANY (ARRAY[...])' de los CHECK de una tabla (ignora los CHECK que mezclan columnas). */
    private static Set<String> literalesDeLista(String tabla, String columna) throws SQLException {
        Pattern lista = Pattern.compile("(?<![a-z_])" + columna + " = ANY \\(ARRAY\\[(.*?)\\]\\)");
        try (Connection c = PostgresTestSupport.dataSourceOwner().getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "select pg_get_constraintdef(oid) from pg_constraint where contype = 'c' and conrelid = ?::regclass")) {
            ps.setString(1, tabla);
            Set<String> literales = new TreeSet<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Matcher m = lista.matcher(rs.getString(1));
                    while (m.find()) {
                        Matcher valores = LITERAL.matcher(m.group(1));
                        while (valores.find()) {
                            literales.add(valores.group(1));
                        }
                    }
                }
            }
            return literales;
        }
    }

    @Test
    void enumsDeF5F6CoincidenConLosCheckDeSusTablas() throws SQLException {
        assertThat(literalesDeLista("portal.representacion", "estado")).isEqualTo(nombres(pa.tramites.portal.poder.dominio.EstadoRepresentacion.class));
        assertThat(literalesDeLista("portal.decision_representacion", "decision")).isEqualTo(nombres(pa.tramites.portal.poder.dominio.TipoDecision.class));
        assertThat(literalesDelCheck("portal.representacion", "facultades")).isEqualTo(nombres(pa.tramites.portal.poder.dominio.Facultad.class));
        assertThat(literalesDeLista("portal.documento", "estado_seguridad")).isEqualTo(nombres(pa.tramites.portal.documentos.dominio.EstadoSeguridad.class));
        assertThat(literalesDeLista("portal.adjunto", "estado")).isEqualTo(nombres(pa.tramites.portal.documentos.dominio.EstadoAdjunto.class));
        assertThat(literalesDeLista("portal.adjunto", "origen")).isEqualTo(nombres(pa.tramites.portal.documentos.dominio.OrigenAdjunto.class));
    }

    @Test
    void enumsDeF3F4CoincidenConLosCheckDeSusTablas() throws SQLException {
        assertThat(literalesDeLista("portal.cliente", "estado")).isEqualTo(nombres(ClienteEstado.class));
        assertThat(literalesDeLista("portal.asignacion_historial", "tipo")).isEqualTo(nombres(TipoAsignacion.class));
        assertThat(literalesDeLista("catalogo.modalidad", "alcance")).isEqualTo(nombres(AlcanceModalidad.class));
        assertThat(literalesDeLista("catalogo.formulario_version", "estado")).isEqualTo(nombres(EstadoFormulario.class));
        assertThat(literalesDeLista("catalogo.formulario_campo", "tipo")).isEqualTo(nombres(TipoCampo.class));
        assertThat(literalesDeLista("catalogo.formulario_campo", "regla_fecha")).isEqualTo(nombres(ReglaFecha.class));
        assertThat(literalesDeLista("catalogo.requisito_def", "tipo")).isEqualTo(nombres(TipoRequisito.class));
        assertThat(literalesDeLista("catalogo.requisito_def", "verificacion_tipo")).isEqualTo(nombres(TipoVerificacion.class));
        assertThat(literalesDeLista("catalogo.catalogo_cambio", "accion")).isEqualTo(nombres(AccionCatalogo.class));
        assertThat(literalesDeLista("catalogo.entidad_externa", "codigo")).isEqualTo(nombres(EntidadExterna.class));
        assertThat(literalesDeLista("portal.expediente", "fase")).isEqualTo(nombres(Fase.class));
        assertThat(literalesDeLista("portal.expediente", "seguimiento")).isEqualTo(nombres(Seguimiento.class));
        assertThat(literalesDeLista("portal.expediente_version", "estado")).isEqualTo(nombres(EstadoVersion.class));
        assertThat(literalesDeLista("portal.expediente_hito", "tipo")).isEqualTo(nombres(TipoHito.class));
        assertThat(literalesDeLista("portal.requisito_expediente", "estado")).isEqualTo(nombres(EstadoRequisito.class));
        assertThat(literalesDeLista("portal.notificacion", "tipo")).isEqualTo(nombres(TipoNotificacion.class));
    }

    @Test
    void enumsDeF7F8CoincidenConLosCheckDeSusTablas() throws SQLException {
        assertThat(literalesDeLista("portal.consulta_externa", "estado")).isEqualTo(nombres(pa.tramites.portal.verificaciones.dominio.EstadoConsulta.class));
        assertThat(literalesDeLista("portal.consulta_externa", "origen")).isEqualTo(nombres(pa.tramites.portal.verificaciones.dominio.OrigenConsulta.class));
        assertThat(literalesDeLista("portal.consulta_intento", "resultado_tecnico")).isEqualTo(nombres(pa.tramites.portal.integraciones.dominio.ResultadoTecnico.class));
        assertThat(literalesDeLista("catalogo.integracion_config", "modo")).isEqualTo(nombres(pa.tramites.portal.integraciones.dominio.ModoIntegracion.class));
        assertThat(literalesDeLista("portal.decision_revision", "tipo")).isEqualTo(nombres(pa.tramites.portal.revision.dominio.TipoDecisionRevision.class));
        assertThat(literalesDeLista("portal.actuacion_snm", "tipo")).isEqualTo(nombres(pa.tramites.portal.seguimiento.dominio.TipoActuacion.class));
    }

    @Test
    void enumsDeS9CoincidenConLosCheckDeSusTablas() throws SQLException {
        assertThat(literalesDeLista("portal.exportacion_log", "tipo")).isEqualTo(nombres(pa.tramites.portal.reportes.dominio.TipoInforme.class));
        assertThat(literalesDeLista("portal.exportacion_log", "formato")).isEqualTo(nombres(pa.tramites.portal.reportes.dominio.FormatoInforme.class));
        assertThat(literalesDeLista("portal.retencion_politica", "tipo_dato")).isEqualTo(nombres(pa.tramites.portal.privacidad.dominio.TipoDato.class));
        assertThat(literalesDeLista("portal.retencion_politica", "accion")).isEqualTo(nombres(pa.tramites.portal.privacidad.dominio.AccionRetencion.class));
        assertThat(literalesDeLista("portal.solicitud_derechos", "tipo")).isEqualTo(nombres(pa.tramites.portal.privacidad.dominio.TipoSolicitud.class));
        assertThat(literalesDeLista("portal.solicitud_derechos", "estado")).isEqualTo(nombres(pa.tramites.portal.privacidad.dominio.EstadoSolicitud.class));
        assertThat(literalesDeLista("portal.incidente_seguridad", "impacto")).isEqualTo(nombres(pa.tramites.portal.privacidad.dominio.Impacto.class));
        assertThat(literalesDeLista("portal.incidente_seguridad", "estado")).isEqualTo(nombres(pa.tramites.portal.privacidad.dominio.EstadoIncidente.class));
    }
}
