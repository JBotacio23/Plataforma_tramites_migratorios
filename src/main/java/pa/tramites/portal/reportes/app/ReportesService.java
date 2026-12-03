package pa.tramites.portal.reportes.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.reportes.app.ReportesRepositorio.HitosExpediente;
import pa.tramites.portal.reportes.dominio.FormatoInforme;
import pa.tramites.portal.reportes.dominio.ReglasMetricas;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Comparacion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Disponibilidad;
import pa.tramites.portal.reportes.dominio.ReportesVistas.DisponibilidadEntidad;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Exclusion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.IntentoTecnico;
import pa.tramites.portal.reportes.dominio.ReportesVistas.LineaBase;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Periodo;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Preparacion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Reutilizacion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Reutilizado;
import pa.tramites.portal.reportes.dominio.ReportesVistas.SubsanacionRequisito;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Subsanaciones;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Tablero;
import pa.tramites.portal.reportes.dominio.TipoInforme;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * HU-N01 (HU-137..143) y HU-130. Las metricas salen de los hitos, decisiones, adjuntos y consultas reales del bufete;
 * nunca de numeros de ejemplo (R-08). Cuando la muestra no alcanza el minimo configurado, el indicador queda en "Sin
 * datos suficientes". Ninguna comparacion atribuye al portal una reduccion del tiempo de decision del SNM.
 */
@Service
@Transactional
public class ReportesService {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final int DIAS_POR_DEFECTO = 90;
    private static final int DIAS_MAXIMOS = 366;
    private static final String OBJ_LINEA_BASE = "LINEA_BASE";
    private static final String OBJ_INFORME = "INFORME";
    static final String AVISO_COMPARACION = "La comparación mide solo la preparación interna del bufete (apertura a "
            + "remisión a revisión). No atribuye al portal ninguna reducción del tiempo de decisión del SNM.";

    /** MET-03: alta de linea base (medicion previa al portal). */
    public record AltaLineaBase(LocalDate desde, LocalDate hasta, int muestra, String metodo,
                                BigDecimal tiempoMedianoMin, String observaciones) { }

    /** MET-09: contenido exportado. */
    public record Informe(String nombreArchivo, String tipoContenido, String contenido) { }

    private final ReportesRepositorio repo;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final int muestraMinima;

    public ReportesService(ReportesRepositorio repo, AuditoriaService auditoria, ObjectMapper json,
                           @Value("${app.metricas.muestra-minima:5}") int muestraMinima) {
        this.repo = repo;
        this.auditoria = auditoria;
        this.json = json;
        this.muestraMinima = Math.max(muestraMinima, 1);
    }

    private static LocalDate hoy() {
        return LocalDate.now(PANAMA);
    }

    /** Periodo por defecto: ultimos 90 dias. Nunca mas de un año ni con fechas futuras. */
    public static Periodo periodo(LocalDate desde, LocalDate hasta) {
        LocalDate h = hasta == null ? hoy() : hasta;
        LocalDate d = desde == null ? h.minusDays(DIAS_POR_DEFECTO - 1L) : desde;
        if (d.isAfter(h)) {
            throw ApiException.invalido("PERIODO_INVALIDO", "La fecha inicial no puede ser posterior a la final");
        }
        if (ChronoUnit.DAYS.between(d, h) >= DIAS_MAXIMOS) {
            throw ApiException.invalido("PERIODO_EXCESIVO", "El periodo no puede superar un año");
        }
        return new Periodo(d, h);
    }

    // ===== MET-01 HU-130 =====

    @Transactional(readOnly = true)
    public Tablero tablero(UsuarioSesion u) {
        return repo.tablero(u.bufeteId(), u.usuarioId(), hoy());
    }

    // ===== MET-02/03 HU-137 =====

    @Transactional(readOnly = true)
    public List<LineaBase> lineasBase(UsuarioSesion u) {
        return repo.lineasBase(u.bufeteId());
    }

    public LineaBase registrarLineaBase(UsuarioSesion u, AltaLineaBase a) {
        if (a.desde() == null || a.hasta() == null || a.desde().isAfter(a.hasta())) {
            throw ApiException.invalido("PERIODO_INVALIDO", "Indica un periodo válido para la línea base");
        }
        if (a.hasta().isAfter(hoy())) {
            throw ApiException.invalido("FECHA_FUTURA", "La línea base describe un periodo ya transcurrido");
        }
        if (a.tiempoMedianoMin() != null && a.muestra() == 0) {
            throw ApiException.invalido("MUESTRA_REQUERIDA", "Un tiempo mediano exige una muestra mayor que cero");
        }
        UUID id = repo.insertarLineaBase(u.bufeteId(), u.usuarioId(), a.desde(), a.hasta(), a.muestra(),
                a.metodo().trim(), a.tiempoMedianoMin(), a.observaciones());
        Map<String, Object> det = new LinkedHashMap<>();
        det.put("muestra", a.muestra());
        det.put("desde", a.desde().toString());
        det.put("hasta", a.hasta().toString());
        auditoria.registrarDe(u, Acciones.LINEA_BASE_REGISTRADA, OBJ_LINEA_BASE, id, det);
        return repo.lineasBase(u.bufeteId()).stream().filter(l -> l.id().equals(id)).findFirst()
                .orElseThrow(ApiException::noEncontrado);
    }

    // ===== MET-04 HU-138 =====

    @Transactional(readOnly = true)
    public Preparacion preparacion(UsuarioSesion u, Periodo p) {
        List<Long> minutos = new ArrayList<>();
        List<Exclusion> excluidos = new ArrayList<>();
        int demo = 0;
        for (HitosExpediente h : repo.hitosPreparacion(u.bufeteId(), p.desde(), p.hasta())) {
            String motivo = motivoExclusion(h);
            if (motivo != null) {
                excluidos.add(new Exclusion(h.codigo(), motivo));
                continue;
            }
            minutos.add(Duration.between(h.apertura(), h.remision()).toMinutes());
            if (h.demostracion()) {
                demo++;
            }
        }
        int muestra = minutos.size();
        boolean suficiente = ReglasMetricas.suficiente(muestra, muestraMinima);
        String explicacion = "Tiempo de preparación: minutos desde la apertura del expediente hasta su primera remisión "
                + "a revisión interna. Se excluyen los expedientes sin remitir y los hitos marcados como excluidos."
                + (suficiente ? "" : " Sin datos suficientes: la muestra (" + muestra + ") no alcanza el mínimo de "
                        + muestraMinima + ".")
                + (demo > 0 ? " Incluye " + demo + " expediente(s) de demostración." : "");
        return new Preparacion(p, muestra, muestraMinima, suficiente,
                suficiente ? ReglasMetricas.mediana(minutos) : null,
                suficiente ? BigDecimal.valueOf(minutos.stream().mapToLong(Long::longValue).min().orElse(0)) : null,
                suficiente ? BigDecimal.valueOf(minutos.stream().mapToLong(Long::longValue).max().orElse(0)) : null,
                demo, excluidos, explicacion);
    }

    private static String motivoExclusion(HitosExpediente h) {
        if (h.apertura() == null) {
            return h.motivosExclusion() != null ? "Apertura excluida: " + h.motivosExclusion()
                    : "Sin hito de apertura válido";
        }
        if (h.remision() == null) {
            return h.motivosExclusion() != null ? "Remisión excluida: " + h.motivosExclusion()
                    : "Aún no remitido a revisión";
        }
        if (h.remision().isBefore(h.apertura())) {
            return "Hitos inconsistentes (remisión anterior a la apertura)";
        }
        return null;
    }

    // ===== MET-05 HU-139 =====

    @Transactional(readOnly = true)
    public Subsanaciones subsanaciones(UsuarioSesion u, Periodo p) {
        List<SubsanacionRequisito> filas = repo.subsanaciones(u.bufeteId(), p.desde(), p.hasta());
        long revisados = repo.expedientesRevisados(u.bufeteId(), p.desde(), p.hasta());
        long casos = repo.expedientesObservados(u.bufeteId(), p.desde(), p.hasta());
        long obs = filas.stream().mapToLong(SubsanacionRequisito::observaciones).sum();
        String explicacion = "Casos observados = expedientes distintos con al menos una observación del revisor; "
                + "observaciones = total de observaciones (un caso puede tener varias). Por requisito, un mismo "
                + "expediente puede figurar en varios renglones, por eso los renglones no se suman como casos.";
        return new Subsanaciones(p, revisados, casos, obs, filas, explicacion);
    }

    // ===== MET-06 HU-140 =====

    @Transactional(readOnly = true)
    public Reutilizacion reutilizacion(UsuarioSesion u, Periodo p) {
        List<Reutilizado> ev = repo.reutilizados(u.bufeteId(), p.desde(), p.hasta());
        long nuevas = repo.cargasNuevas(u.bufeteId(), p.desde(), p.hasta());
        String explicacion = "Cargas evitadas = adjuntos vinculados reutilizando un documento ya guardado del cliente, "
                + "en lugar de subir de nuevo el archivo. Cada una enlaza a su evidencia.";
        return new Reutilizacion(p, ev.size(), nuevas, ev, explicacion);
    }

    // ===== MET-07 HU-141 =====

    @Transactional(readOnly = true)
    public Disponibilidad disponibilidad(UsuarioSesion u, Periodo p) {
        List<DisponibilidadEntidad> ent = repo.disponibilidad(u.bufeteId(), p.desde(), p.hasta());
        List<IntentoTecnico> intentos = repo.intentos(u.bufeteId(), p.desde(), p.hasta());
        String explicacion = "Se separan las respuestas de la entidad (Coincide / No coincide), la falta de conexión y "
                + "los resultados desconocidos. Las consultas SIMULADAS y las registradas a MANO se cuentan aparte: no "
                + "prueban que la entidad estuvo disponible.";
        return new Disponibilidad(p, ent, intentos, explicacion);
    }

    // ===== MET-08 HU-142 =====

    @Transactional(readOnly = true)
    public Comparacion comparacion(UsuarioSesion u, Periodo p) {
        LineaBase base = repo.lineasBase(u.bufeteId()).stream().findFirst().orElse(null);
        Preparacion actual = preparacion(u, p);
        Subsanaciones sub = subsanaciones(u, p);
        boolean comparable = base != null && base.tiempoMedianoMin() != null
                && ReglasMetricas.suficiente(base.muestra(), muestraMinima) && actual.suficiente();
        BigDecimal dif = comparable ? actual.medianaMin().subtract(base.tiempoMedianoMin()) : null;
        BigDecimal var = comparable ? ReglasMetricas.variacion(base.tiempoMedianoMin(), actual.medianaMin()) : null;
        String aviso = AVISO_COMPARACION + (base == null ? " No hay línea base registrada."
                : comparable ? "" : " Sin datos suficientes para comparar.");
        return new Comparacion(base, actual, comparable, dif, var, sub, aviso);
    }

    // ===== MET-09 HU-143 =====

    public Informe exportar(UsuarioSesion u, TipoInforme tipo, FormatoInforme formato, Periodo p) {
        Object datos = switch (tipo) {
            case PREPARACION -> preparacion(u, p);
            case SUBSANACIONES -> subsanaciones(u, p);
            case REUTILIZACION -> reutilizacion(u, p);
            case DISPONIBILIDAD -> disponibilidad(u, p);
            case COMPARACION -> comparacion(u, p);
        };
        String contenido = formato == FormatoInforme.JSON ? aJson(datos) : InformeCsv.de(datos);
        Map<String, Object> filtros = new LinkedHashMap<>();
        filtros.put("desde", p.desde().toString());
        filtros.put("hasta", p.hasta().toString());
        repo.registrarExportacion(u.bufeteId(), u.usuarioId(), tipo.name(), formato.name(), aJson(filtros));
        Map<String, Object> det = new LinkedHashMap<>(filtros);
        det.put("tipo", tipo.name());
        det.put("formato", formato.name());
        auditoria.registrarDe(u, Acciones.INFORME_EXPORTADO, OBJ_INFORME, null, det);
        String nombre = "informe-" + tipo.name().toLowerCase() + "-" + p.desde() + "_" + p.hasta() + "."
                + formato.name().toLowerCase();
        String mime = formato == FormatoInforme.JSON ? "application/json" : "text/csv";
        return new Informe(nombre, mime, contenido);
    }

    private String aJson(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar el informe", e);
        }
    }
}
