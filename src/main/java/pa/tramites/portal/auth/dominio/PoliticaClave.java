package pa.tramites.portal.auth.dominio;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import pa.tramites.portal.comun.ApiException;

/** Politica de contrasenas (HU-119): longitud, variedad y rechazo de claves triviales. */
public final class PoliticaClave {

    public static final int MINIMO = 12;
    public static final int MAXIMO = 128;

    private static final Set<String> COMUNES = Set.of("password1234", "contrasena123", "123456789012",
            "qwertyuiop12", "administrador1", "bienvenido123", "panama123456", "abcdefghijkl1");

    private PoliticaClave() { }

    /**
     * Valida la clave; lanza 422 {@code CLAVE_DEBIL} con el detalle en {@code campos} bajo el nombre indicado.
     *
     * @param campo nombre del campo del DTO (para mostrar el error junto al input)
     * @param email correo de la cuenta, si se conoce (la clave no puede contener su parte local)
     */
    public static void validar(String clave, String email, String campo) {
        List<String> problemas = new java.util.ArrayList<>();
        if (clave == null || clave.length() < MINIMO) {
            problemas.add("Use al menos " + MINIMO + " caracteres.");
        } else if (clave.length() > MAXIMO) {
            problemas.add("Use como máximo " + MAXIMO + " caracteres.");
        } else {
            problemas.addAll(revisarContenido(clave, email));
        }
        if (!problemas.isEmpty()) {
            throw ApiException.invalido("CLAVE_DEBIL", "La clave no cumple la política de seguridad.",
                    problemas.stream().map(m -> new ApiException.Campo(campo, m)).toList());
        }
    }

    private static List<String> revisarContenido(String clave, String email) {
        List<String> problemas = new java.util.ArrayList<>();
        if (clave.chars().noneMatch(Character::isLetter) || clave.chars().noneMatch(Character::isDigit)) {
            problemas.add("Combine letras y números.");
        }
        if (clave.chars().distinct().count() < 5) {
            problemas.add("Evite repeticiones; use más caracteres distintos.");
        }
        String minuscula = clave.toLowerCase(Locale.ROOT);
        if (COMUNES.contains(minuscula)) {
            problemas.add("Esa clave es demasiado común.");
        }
        if (email != null) {
            String local = email.toLowerCase(Locale.ROOT).split("@")[0];
            if (local.length() >= 4 && minuscula.contains(local)) {
                problemas.add("La clave no debe contener su correo.");
            }
        }
        return problemas;
    }
}
