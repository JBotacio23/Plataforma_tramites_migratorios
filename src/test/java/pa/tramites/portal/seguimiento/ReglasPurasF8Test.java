package pa.tramites.portal.seguimiento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.expedientes.dominio.Seguimiento;
import pa.tramites.portal.revision.dominio.PreflightEvaluador;
import pa.tramites.portal.revision.dominio.PreflightEvaluador.FilaDocumento;
import pa.tramites.portal.revision.dominio.PreflightEvaluador.Resultado;
import pa.tramites.portal.seguimiento.dominio.ReglasSeguimiento;
import pa.tramites.portal.seguimiento.dominio.TipoActuacion;
import pa.tramites.portal.verificaciones.dominio.FilaComprobacion;

/** Reglas puras de la F8 (sin BD): maquina de estados del seguimiento y bloqueos de aprobacion. */
@Tag("HU-104")
@Tag("HU-097")
class ReglasPurasF8Test {

    private static final LocalDate HOY = LocalDate.of(2026, 10, 20);

    @Test
    void laMaquinaDeEstadosDelSeguimientoNoSaltaPasos() {
        assertThat(ReglasSeguimiento.siguientes(Seguimiento.NO_PRESENTADO)).containsExactly(TipoActuacion.PRESENTACION);
        assertThat(ReglasSeguimiento.permite(Seguimiento.NO_PRESENTADO, TipoActuacion.EN_TRAMITE)).as("no desde borrador").isFalse();
        assertThat(ReglasSeguimiento.siguientes(Seguimiento.PRESENTADO)).contains(TipoActuacion.EN_TRAMITE, TipoActuacion.CITA,
                TipoActuacion.NOTIFICACION, TipoActuacion.RESOLUCION_FAVORABLE, TipoActuacion.RESOLUCION_DESFAVORABLE)
                .doesNotContain(TipoActuacion.PRESENTACION, TipoActuacion.CIERRE);
        assertThat(ReglasSeguimiento.permite(Seguimiento.EN_TRAMITE, TipoActuacion.EN_TRAMITE)).isFalse();
        assertThat(ReglasSeguimiento.siguientes(Seguimiento.RESUELTO_FAVORABLE)).containsExactly(TipoActuacion.CITA,
                TipoActuacion.NOTIFICACION, TipoActuacion.CIERRE);
        assertThat(ReglasSeguimiento.siguientes(Seguimiento.CERRADO)).isEmpty();
        assertThat(ReglasSeguimiento.resultante(Seguimiento.PRESENTADO, TipoActuacion.CITA)).as("la cita no cambia el estado")
                .isEqualTo(Seguimiento.PRESENTADO);
        assertThat(ReglasSeguimiento.resultante(Seguimiento.RESUELTO_DESFAVORABLE, TipoActuacion.CIERRE)).isEqualTo(Seguimiento.CERRADO);
        assertThat(ReglasSeguimiento.codigoRechazo(Seguimiento.PRESENTADO, TipoActuacion.CIERRE)).isEqualTo("CIERRE_SIN_RESOLUCION");
    }

    private static FilaDocumento doc(String estado, String seguridad, LocalDate vence) {
        return new FilaDocumento(UUID.randomUUID(), "DOC", "Pasaporte", true, true, estado, seguridad, true, vence);
    }

    private static FilaComprobacion ver(String estado, String origen, LocalDate valida, boolean desactualizada) {
        return new FilaComprobacion(UUID.randomUUID(), "VER", "Identidad", true, true, estado, origen, valida, desactualizada);
    }

    private static List<String> codigos(Resultado r) {
        return r.bloqueos().stream().map(b -> b.codigo()).toList();
    }

    @Test
    void elPreflightNoDejaPasarNadaQueNoSeaDefinitivoVigenteYActual() {
        FilaDocumento bueno = doc("ACEPTADO", "DISPONIBLE", HOY.plusDays(30));
        assertThat(PreflightEvaluador.evaluar(List.of(bueno), List.of(ver("COINCIDE", "ENTIDAD", HOY.plusDays(5), false)), false, HOY)
                .bloqueos()).isEmpty();
        assertThat(codigos(PreflightEvaluador.evaluar(List.of(doc("ACEPTADO", "DISPONIBLE", HOY.minusDays(1))), List.of(), false, HOY)))
                .containsExactly(PreflightEvaluador.DOCUMENTO_VENCIDO);
        assertThat(codigos(PreflightEvaluador.evaluar(List.of(doc("EN_REVISION", "DISPONIBLE", null)), List.of(), false, HOY)))
                .containsExactly(PreflightEvaluador.DOCUMENTO_PENDIENTE);
        assertThat(codigos(PreflightEvaluador.evaluar(List.of(doc("ACEPTADO", "CUARENTENA", null)), List.of(), false, HOY)))
                .containsExactly(PreflightEvaluador.DOCUMENTO_NO_DISPONIBLE);
        for (String estado : List.of("NO_COINCIDE", "DESCONOCIDO", "SIN_CONEXION", "PENDIENTE", "CADUCADA", "INVALIDADA")) {
            assertThat(PreflightEvaluador.evaluar(List.of(bueno), List.of(ver(estado, "ENTIDAD", null, false)), false, HOY).bloqueos())
                    .as(estado).hasSize(1);
        }
        assertThat(codigos(PreflightEvaluador.evaluar(List.of(), List.of(ver("COINCIDE", "ENTIDAD", HOY.minusDays(1), false)), false, HOY)))
                .containsExactly(PreflightEvaluador.VERIFICACION_CADUCADA);
        assertThat(codigos(PreflightEvaluador.evaluar(List.of(), List.of(ver("COINCIDE", "ENTIDAD", null, true)), false, HOY)))
                .containsExactly(PreflightEvaluador.VERIFICACION_DESACTUALIZADA);
        assertThat(codigos(PreflightEvaluador.evaluar(List.of(), List.of(ver(null, null, null, false)), false, HOY)))
                .containsExactly(PreflightEvaluador.VERIFICACION_SIN_COMPROBAR);
    }

    @Test
    void simuladoSoloHabilitaEnDemostracionYSiempreRotulado() {
        FilaComprobacion simulada = ver("COINCIDE", "SIMULADO", HOY.plusDays(5), false);
        assertThat(codigos(PreflightEvaluador.evaluar(List.of(), List.of(simulada), false, HOY)))
                .containsExactly(PreflightEvaluador.VERIFICACION_SIMULADA_EN_PRODUCCION);
        Resultado demo = PreflightEvaluador.evaluar(List.of(), List.of(simulada), true, HOY);
        assertThat(demo.bloqueos()).isEmpty();
        assertThat(demo.advertencias()).extracting(a -> a.codigo()).containsExactly(PreflightEvaluador.VERIFICACION_SIMULADA);
        Resultado manual = PreflightEvaluador.evaluar(List.of(), List.of(ver("COINCIDE", "MANUAL", HOY.plusDays(5), false)), false, HOY);
        assertThat(manual.bloqueos()).as("la comprobacion manual con fuente es valida").isEmpty();
        assertThat(manual.advertencias()).hasSize(1);
    }
}
