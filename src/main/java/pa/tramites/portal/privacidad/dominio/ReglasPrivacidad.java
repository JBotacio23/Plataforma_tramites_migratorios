package pa.tramites.portal.privacidad.dominio;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reglas puras de privacidad (sin BD).
 * <ul>
 *   <li>HU-128: un incidente no debe ampliar la exposicion, asi que su texto no admite datos personales reconocibles
 *       (correo, cedula panamena, pasaporte con prefijo, telefono, RUEX).</li>
 *   <li>HU-126: el plazo de respuesta se cuenta en dias habiles (lunes a viernes). Los feriados nacionales y el numero
 *       de dias (APP_DERECHOS_PLAZO_DIAS_HABILES) estan "a validar" con asesoria legal.</li>
 * </ul>
 */
public final class ReglasPrivacidad {

    private static final Pattern CORREO = Pattern.compile(
            "(?<![\\w.+-])[\\w.+-]{1,64}+@[\\w-]{1,63}+(?:\\.[\\w-]{1,63}+){1,8}+");
    private static final Pattern CEDULA = Pattern.compile("\\b(\\d{1,2}|PE|E|N|[1-9](AV|PI))-\\d{1,4}-\\d{1,6}\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern PASAPORTE = Pattern.compile(
            "\\bpasaporte\\s{0,5}+(?:n[.ºo°]{0,3}+\\s{0,5}+)?+[:#]?+\\s{0,5}+[A-Z0-9]{6,20}+",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern TELEFONO = Pattern.compile("(\\+?507[\\s-]?)?\\b\\d{3,4}-\\d{4}\\b");
    private static final Pattern RUEX = Pattern.compile("\\bRUEX\\s{0,5}+[:#]?+\\s{0,5}+[A-Z0-9-]{4,30}+",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private ReglasPrivacidad() { }

    /** Tipos de dato personal que aparecen en el texto (vacio si no hay ninguno). */
    public static List<String> datosPersonalesEn(String texto) {
        List<String> hallados = new ArrayList<>();
        if (texto == null || texto.isBlank()) {
            return hallados;
        }
        if (CORREO.matcher(texto).find()) {
            hallados.add("correo electrónico");
        }
        if (CEDULA.matcher(texto).find()) {
            hallados.add("cédula");
        }
        if (PASAPORTE.matcher(texto).find()) {
            hallados.add("pasaporte");
        }
        if (TELEFONO.matcher(texto).find()) {
            hallados.add("teléfono");
        }
        if (RUEX.matcher(texto).find()) {
            hallados.add("RUEX");
        }
        return hallados;
    }

    /** Fecha de vencimiento: {@code dias} dias habiles despues de {@code recibida} (sin contar el dia de recepcion). */
    public static LocalDate venceEnDiasHabiles(LocalDate recibida, int dias) {
        if (dias < 1) {
            throw new IllegalArgumentException("El plazo debe ser de al menos un día hábil");
        }
        LocalDate fecha = recibida;
        int contados = 0;
        while (contados < dias) {
            fecha = fecha.plusDays(1);
            if (fecha.getDayOfWeek() != DayOfWeek.SATURDAY && fecha.getDayOfWeek() != DayOfWeek.SUNDAY) {
                contados++;
            }
        }
        return fecha;
    }
}
