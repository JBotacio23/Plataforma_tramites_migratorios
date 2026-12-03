package pa.tramites.portal.reportes.app;

import java.util.ArrayList;
import java.util.List;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Comparacion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Disponibilidad;
import pa.tramites.portal.reportes.dominio.ReportesVistas.DisponibilidadEntidad;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Exclusion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Preparacion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Reutilizacion;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Reutilizado;
import pa.tramites.portal.reportes.dominio.ReportesVistas.SubsanacionRequisito;
import pa.tramites.portal.reportes.dominio.ReportesVistas.Subsanaciones;

/**
 * CSV de los informes (RFC 4180, separador coma, UTF-8). Neutraliza la inyeccion de formulas: una celda que empieza
 * con {@code = + - @} o tabulador se antepone con un apostrofo.
 */
public final class InformeCsv {

    private InformeCsv() { }

    public static String de(Object datos) {
        List<List<Object>> filas = switch (datos) {
            case Preparacion p -> preparacion(p);
            case Subsanaciones s -> subsanaciones(s);
            case Reutilizacion r -> reutilizacion(r);
            case Disponibilidad d -> disponibilidad(d);
            case Comparacion c -> comparacion(c);
            default -> throw new IllegalArgumentException("Informe no soportado");
        };
        StringBuilder sb = new StringBuilder();
        for (List<Object> f : filas) {
            for (int i = 0; i < f.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(celda(f.get(i)));
            }
            sb.append("\r\n");
        }
        return sb.toString();
    }

    public static String celda(Object v) {
        if (v == null) {
            return "";
        }
        String s = v.toString();
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 && !(v instanceof Number)) {
            s = "'" + s;
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static List<List<Object>> preparacion(Preparacion p) {
        List<List<Object>> f = new ArrayList<>();
        f.add(List.of("desde", "hasta", "muestra", "muestra_minima", "suficiente", "mediana_min", "minimo_min",
                "maximo_min", "expedientes_demo"));
        f.add(lista(p.periodo().desde(), p.periodo().hasta(), p.muestra(), p.muestraMinima(), p.suficiente(),
                p.medianaMin(), p.minimoMin(), p.maximoMin(), p.expedientesDemo()));
        f.add(List.of());
        f.add(List.of("expediente_excluido", "motivo"));
        for (Exclusion e : p.excluidos()) {
            f.add(lista(e.codigo(), e.motivo()));
        }
        return f;
    }

    private static List<List<Object>> subsanaciones(Subsanaciones s) {
        List<List<Object>> f = new ArrayList<>();
        f.add(List.of("requisito", "casos_observados", "observaciones"));
        for (SubsanacionRequisito r : s.porRequisito()) {
            f.add(lista(r.requisito(), r.casosObservados(), r.observaciones()));
        }
        f.add(lista("TOTAL (" + s.expedientesRevisados() + " expedientes revisados)", s.casosObservados(),
                s.observacionesTotales()));
        return f;
    }

    private static List<List<Object>> reutilizacion(Reutilizacion r) {
        List<List<Object>> f = new ArrayList<>();
        f.add(List.of("adjunto_id", "documento_id", "expediente", "requisito", "fecha"));
        for (Reutilizado e : r.evidencias()) {
            f.add(lista(e.adjuntoId(), e.documentoId(), e.expediente(), e.requisito(), e.fecha()));
        }
        f.add(lista("cargas_evitadas", r.cargasEvitadas(), "cargas_nuevas", r.cargasNuevas(), null));
        return f;
    }

    private static List<List<Object>> disponibilidad(Disponibilidad d) {
        List<List<Object>> f = new ArrayList<>();
        f.add(List.of("entidad", "nombre", "consultas", "coincide", "no_coincide", "sin_conexion", "desconocido",
                "simuladas", "manuales", "reales"));
        for (DisponibilidadEntidad e : d.entidades()) {
            f.add(lista(e.entidad(), e.nombre(), e.consultas(), e.coincide(), e.noCoincide(), e.sinConexion(),
                    e.desconocido(), e.simuladas(), e.manuales(), e.reales()));
        }
        return f;
    }

    private static List<List<Object>> comparacion(Comparacion c) {
        List<List<Object>> f = new ArrayList<>();
        f.add(List.of("linea_base_mediana_min", "linea_base_muestra", "actual_mediana_min", "actual_muestra",
                "comparable", "diferencia_min", "variacion_pct", "aviso"));
        f.add(lista(c.lineaBase() == null ? null : c.lineaBase().tiempoMedianoMin(),
                c.lineaBase() == null ? null : c.lineaBase().muestra(), c.actual().medianaMin(), c.actual().muestra(),
                c.comparable(), c.diferenciaMin(), c.variacionPorcentaje(), c.aviso()));
        return f;
    }

    private static List<Object> lista(Object... v) {
        List<Object> l = new ArrayList<>(v.length);
        for (Object o : v) {
            l.add(o);
        }
        return l;
    }
}
