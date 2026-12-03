package pa.tramites.portal.reportes.dominio;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Vistas de los reportes (MET-01..09). Regla R-08: ningun indicador muestra cifras inventadas; cuando la muestra no
 * alcanza el minimo, {@code suficiente=false} y el valor queda nulo ("Sin datos suficientes").
 */
public final class ReportesVistas {

    private ReportesVistas() { }

    /** Periodo consultado (fechas de Panama, ambos extremos incluidos). */
    public record Periodo(LocalDate desde, LocalDate hasta) { }

    // ===== MET-01 HU-130 =====

    /** Contadores de la cartera autorizada del usuario (nunca numeros de ejemplo). */
    public record Tablero(long clientesActivos, long borradores, long enRevision, long requierenSubsanacion,
                          long listosParaPresentar, long vencidos, long plazoCercano, int umbralDias,
                          long revisionesAsignadas) { }

    // ===== MET-02/03 HU-137 =====

    public record LineaBase(UUID id, Periodo periodo, int muestra, String metodo, BigDecimal tiempoMedianoMin,
                            String observaciones, String registradaPor, OffsetDateTime registradaEn) { }

    // ===== MET-04 HU-138 =====

    /** Expediente excluido del calculo y por que. */
    public record Exclusion(String codigo, String motivo) { }

    public record Preparacion(Periodo periodo, int muestra, int muestraMinima, boolean suficiente,
                              BigDecimal medianaMin, BigDecimal minimoMin, BigDecimal maximoMin, int expedientesDemo,
                              List<Exclusion> excluidos, String explicacion) { }

    // ===== MET-05 HU-139 =====

    public record SubsanacionRequisito(String requisito, long casosObservados, long observaciones) { }

    public record Subsanaciones(Periodo periodo, long expedientesRevisados, long casosObservados,
                                long observacionesTotales, List<SubsanacionRequisito> porRequisito, String explicacion) { }

    // ===== MET-06 HU-140 =====

    public record Reutilizado(UUID adjuntoId, UUID documentoId, String expediente, String requisito,
                              OffsetDateTime fecha) { }

    public record Reutilizacion(Periodo periodo, long cargasEvitadas, long cargasNuevas, List<Reutilizado> evidencias,
                                String explicacion) { }

    // ===== MET-07 HU-141 =====

    public record DisponibilidadEntidad(String entidad, String nombre, long consultas, long coincide, long noCoincide,
                                        long sinConexion, long desconocido, long simuladas, long manuales,
                                        long reales) { }

    public record IntentoTecnico(String entidad, String resultado, boolean simulado, long intentos) { }

    public record Disponibilidad(Periodo periodo, List<DisponibilidadEntidad> entidades, List<IntentoTecnico> intentos,
                                 String explicacion) { }

    // ===== MET-08 HU-142 =====

    public record Comparacion(LineaBase lineaBase, Preparacion actual, boolean comparable, BigDecimal diferenciaMin,
                              BigDecimal variacionPorcentaje, Subsanaciones subsanaciones, String aviso) { }
}
