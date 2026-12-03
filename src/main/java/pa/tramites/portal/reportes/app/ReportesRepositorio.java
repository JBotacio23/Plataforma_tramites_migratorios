package pa.tramites.portal.reportes.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import pa.tramites.portal.reportes.dominio.ReportesVistas.DisponibilidadEntidad;
import pa.tramites.portal.reportes.dominio.ReportesVistas.IntentoTecnico;
import pa.tramites.portal.reportes.dominio.ReportesVistas.LineaBase;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Reutilizado;
import pa.tramites.portal.reportes.dominio.ReportesVistas.SubsanacionRequisito;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Tablero;

/** Consultas de los reportes: siempre filtradas por bufete y sometidas a RLS (nunca datos de otra organizacion). */
public interface ReportesRepositorio {

    /** HU-130: contadores de la cartera autorizada (fn_acceso_*) del usuario de la sesion. */
    Tablero tablero(UUID bufeteId, UUID usuarioId, LocalDate hoy);

    // HU-137
    UUID insertarLineaBase(UUID bufeteId, UUID usuarioId, LocalDate desde, LocalDate hasta, int muestra, String metodo,
                           BigDecimal tiempoMedianoMin, String observaciones);

    List<LineaBase> lineasBase(UUID bufeteId);

    /** HU-138: un renglon por expediente abierto en el periodo, con sus hitos reales y las exclusiones marcadas. */
    record HitosExpediente(String codigo, boolean demostracion, OffsetDateTime apertura, OffsetDateTime remision,
                           String motivosExclusion) { }

    List<HitosExpediente> hitosPreparacion(UUID bufeteId, LocalDate desde, LocalDate hasta);

    // HU-139
    long expedientesRevisados(UUID bufeteId, LocalDate desde, LocalDate hasta);

    long expedientesObservados(UUID bufeteId, LocalDate desde, LocalDate hasta);

    List<SubsanacionRequisito> subsanaciones(UUID bufeteId, LocalDate desde, LocalDate hasta);

    // HU-140
    List<Reutilizado> reutilizados(UUID bufeteId, LocalDate desde, LocalDate hasta);

    long cargasNuevas(UUID bufeteId, LocalDate desde, LocalDate hasta);

    // HU-141
    List<DisponibilidadEntidad> disponibilidad(UUID bufeteId, LocalDate desde, LocalDate hasta);

    List<IntentoTecnico> intentos(UUID bufeteId, LocalDate desde, LocalDate hasta);

    // HU-143
    void registrarExportacion(UUID bufeteId, UUID usuarioId, String tipo, String formato, String filtrosJson);
}
