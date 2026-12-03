package pa.tramites.portal.semilla.app;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import pa.tramites.portal.clientes.dominio.FichaCliente;

/**
 * Respuestas SINTETICAS de formularios para la semilla (perfiles demo/qa): derivadas del cliente ficticio y de la fecha
 * de hoy, validas segun las reglas del catalogo. {@code completo=false} deja el borrador a medias a proposito (HU-054).
 */
final class DatosDemo {

    private static final String PAIS_DEMO = "PAN";
    private static final String USD = "USD";

    private DatosDemo() { }

    /** Datos del formulario de la modalidad para el cliente; {@code iso3} es la nacionalidad del catalogo. */
    static Map<String, Object> para(String modalidad, FichaCliente c, String iso3, LocalDate hoy, boolean completo) {
        Map<String, Object> datos = new LinkedHashMap<>(comun(c, iso3, hoy, completo));
        if (!completo && !"SOLVENCIA".equals(modalidad)) {
            return datos;
        }
        datos.putAll(switch (modalidad) {
            case "MATRIMONIO" -> matrimonio(c, hoy);
            case "PENSIONADO" -> pensionado(hoy);
            case "EDUCACION" -> educacion(hoy);
            case "SOLVENCIA" -> solvencia(hoy, completo);
            case "VISA_TURISTA" -> visa(hoy);
            default -> Map.of();
        });
        return datos;
    }

    private static Map<String, Object> comun(FichaCliente c, String iso3, LocalDate hoy, boolean completo) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nombres", c.nombres());
        m.put("apellidos", c.apellidos());
        m.put("fecha_nacimiento", c.fechaNacimiento().toString());
        m.put("nacionalidad", iso3);
        m.put("pasaporte_numero", c.pasaporte());
        if (completo) {
            m.put("pasaporte_vence", hoy.plusYears(3).toString());
            m.put("email", c.pasaporte().toLowerCase(Locale.ROOT) + "@demo.invalid");
            m.put("telefono", "+507 6000-0000");
            m.put("direccion_panama", "Calle 50, Ciudad de Panamá (dirección ficticia de demostración)");
        }
        return m;
    }

    private static Map<String, Object> matrimonio(FichaCliente c, LocalDate hoy) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("conyuge_nombre", "Persona Ficticia de Demostración");
        m.put("conyuge_documento_id", "DEMO-C-" + c.pasaporte().replaceAll("\\D", ""));
        m.put("conyuge_nacionalidad", PAIS_DEMO);
        m.put("fecha_matrimonio", hoy.minusDays(400).toString());
        m.put("lugar_matrimonio", "Ciudad de Panamá");
        m.put("pais_matrimonio", PAIS_DEMO);
        return m;
    }

    private static Map<String, Object> pensionado(LocalDate hoy) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("entidad_pensionadora", "Fondo de Pensiones de Demostración");
        m.put("pais_pension", "ESP");
        m.put("tipo_pension", "VEJEZ");
        m.put("pension_moneda", USD);
        m.put("pension_importe_mensual", 1500);
        m.put("fecha_inicio_pension", hoy.minusDays(1000).toString());
        return m;
    }

    private static Map<String, Object> educacion(LocalDate hoy) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("institucion", "Universidad de Demostración");
        m.put("programa", "Maestría en Estudios de Demostración");
        m.put("nivel", "POSGRADO");
        m.put("fecha_inicio_estudios", hoy.minusDays(30).toString());
        m.put("fecha_fin_estudios", hoy.plusDays(700).toString());
        m.put("modalidad_estudio", "PRESENCIAL");
        return m;
    }

    private static Map<String, Object> solvencia(LocalDate hoy, boolean deposito) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (deposito) {
            m.put("opcion_economica", "DEPOSITO_PLAZO_FIJO");
            m.put("entidad_bancaria", "Banco de Demostración");
            m.put("deposito_monto", 5000);
            m.put("deposito_moneda", USD);
            m.put("deposito_plazo_meses", 12);
            m.put("fecha_apertura", hoy.minusDays(20).toString());
        } else {
            m.put("opcion_economica", "OTRA_CONFIGURADA");
        }
        return m;
    }

    private static Map<String, Object> visa(LocalDate hoy) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("motivo_visita", "Turismo de demostración");
        m.put("fecha_prevista_entrada", hoy.plusDays(30).toString());
        m.put("duracion_estancia_dias", 20);
        m.put("alojamiento_previsto", "Hotel ficticio, Ciudad de Panamá");
        return m;
    }
}
