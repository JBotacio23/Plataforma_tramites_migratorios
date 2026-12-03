package pa.tramites.portal.verificaciones.app;

import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Persona;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio.ConsultaFila;
import pa.tramites.portal.verificaciones.dominio.EstadoConsulta;
import pa.tramites.portal.verificaciones.dominio.OrigenConsulta;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.ConsultaVista;

/** Conversion de la fila de BD a la vista de API (sello SIMULADO / MANUAL, etiqueta y si admite reintento). */
final class ConsultaVistas {

    private ConsultaVistas() { }

    static ConsultaVista aVista(ConsultaFila f, int maxIntentos) {
        String sello = f.origen() == OrigenConsulta.SIMULADO ? "SIMULADO" : f.origen() == OrigenConsulta.MANUAL ? "MANUAL" : null;
        boolean reintentable = f.vigente() && (f.estado() == EstadoConsulta.DESCONOCIDO || f.estado() == EstadoConsulta.SIN_CONEXION)
                && f.intentos() < maxIntentos;
        return new ConsultaVista(f.id(), f.requisitoId(), f.requisitoCodigo(), f.requisitoNombre(), f.entidad(),
                f.verificacionTipo(), f.estado(), f.estado().etiqueta(), f.coincide(), f.origen(), sello, f.referencia(),
                f.fuenteManual(), f.consultadaEn(), f.validaHasta(), f.datosRevision(), f.vigente(), f.invalidadaMotivo(),
                f.estadoPrevio(), f.intentos(), maxIntentos, reintentable, new Persona(f.registradaPor(), f.registradaNombre()));
    }
}
