package pa.tramites.portal.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import pa.tramites.portal.testsupport.ApiClient.Resp;

/** Datos validos de formularios de las cinco modalidades de nucleo y utilidades para guardarlos por la API. */
public final class FormularioPrueba {

    private FormularioPrueba() { }

    /** Seccion COMUN completa (HU-045). */
    public static Map<String, Object> comun() {
        LocalDate hoy = BufetePrueba.hoy();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nombres", "Persona");
        m.put("apellidos", "De Prueba");
        m.put("fecha_nacimiento", "1985-06-20");
        m.put("nacionalidad", "COL");
        m.put("pasaporte_numero", "PRB123456");
        m.put("pasaporte_vence", hoy.plusYears(3).toString());
        m.put("email", "persona@prueba.invalid");
        m.put("telefono", "+507 6000-0000");
        m.put("direccion_panama", "Calle 50, Panamá");
        return m;
    }

    public static Map<String, Object> matrimonio() {
        Map<String, Object> m = comun();
        m.put("conyuge_nombre", "Cónyuge De Prueba");
        m.put("conyuge_documento_id", "8-100-200");
        m.put("conyuge_nacionalidad", "PAN");
        m.put("fecha_matrimonio", BufetePrueba.hoy().minusDays(300).toString());
        m.put("lugar_matrimonio", "Ciudad de Panamá");
        m.put("pais_matrimonio", "PAN");
        return m;
    }

    public static Map<String, Object> pensionado() {
        Map<String, Object> m = comun();
        m.put("entidad_pensionadora", "Fondo de Prueba");
        m.put("pais_pension", "ESP");
        m.put("tipo_pension", "VEJEZ");
        m.put("pension_moneda", "USD");
        m.put("pension_importe_mensual", "1500.50");
        m.put("fecha_inicio_pension", BufetePrueba.hoy().minusDays(900).toString());
        return m;
    }

    public static Map<String, Object> educacion() {
        Map<String, Object> m = comun();
        m.put("institucion", "Universidad de Prueba");
        m.put("programa", "Maestría de Prueba");
        m.put("nivel", "POSGRADO");
        m.put("fecha_inicio_estudios", BufetePrueba.hoy().minusDays(20).toString());
        m.put("fecha_fin_estudios", BufetePrueba.hoy().plusDays(400).toString());
        m.put("modalidad_estudio", "PRESENCIAL");
        return m;
    }

    /** Solvencia con deposito a plazo fijo (campos y certificado condicionales). */
    public static Map<String, Object> solvenciaDeposito() {
        Map<String, Object> m = comun();
        m.put("opcion_economica", "DEPOSITO_PLAZO_FIJO");
        m.put("entidad_bancaria", "Banco de Prueba");
        m.put("deposito_monto", 5000);
        m.put("deposito_moneda", "USD");
        m.put("deposito_plazo_meses", 12);
        m.put("fecha_apertura", BufetePrueba.hoy().minusDays(15).toString());
        return m;
    }

    public static Map<String, Object> solvenciaOtra() {
        Map<String, Object> m = comun();
        m.put("opcion_economica", "OTRA_CONFIGURADA");
        return m;
    }

    public static Map<String, Object> visa() {
        Map<String, Object> m = comun();
        m.put("motivo_visita", "Turismo");
        m.put("fecha_prevista_entrada", BufetePrueba.hoy().plusDays(30).toString());
        m.put("duracion_estancia_dias", 15);
        m.put("alojamiento_previsto", "Hotel de prueba");
        return m;
    }

    /** PUT del formulario con la revision indicada. */
    public static Resp guardar(ApiClient api, UUID expediente, Map<String, Object> datos, int revision) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("datos", datos);
        cuerpo.put("revision", revision);
        return api.put("/api/v1/expedientes/" + expediente + "/formulario", cuerpo);
    }

    /** Revision actual de la version en edicion. */
    public static int revision(ApiClient api, UUID expediente) {
        return ver(api, expediente).at("/version/revision").asInt();
    }

    public static JsonNode ver(ApiClient api, UUID expediente) {
        Resp r = api.get("/api/v1/expedientes/" + expediente + "/formulario");
        if (r.status() != 200) {
            throw new IllegalStateException("Lectura del formulario fallida: " + r.status() + " " + r.body());
        }
        return r.json();
    }

    /** Guarda sin condiciones de carrera: lee la revision y envia; falla si no es 200. */
    public static JsonNode guardarOk(ApiClient api, UUID expediente, Map<String, Object> datos) {
        Resp r = guardar(api, expediente, datos, revision(api, expediente));
        if (r.status() != 200) {
            throw new IllegalStateException("Guardado fallido: " + r.status() + " " + r.body());
        }
        return r.json();
    }
}
