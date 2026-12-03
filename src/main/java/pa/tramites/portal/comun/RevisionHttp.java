package pa.tramites.portal.comun;

import java.util.List;

/**
 * HU-031: resuelve la revision (concurrencia optimista) enviada por el cliente, ya sea como cabecera
 * {@code If-Match: "<revision>"} o como campo {@code revision} del cuerpo. Sin ninguna de las dos: 422.
 */
public final class RevisionHttp {

    private RevisionHttp() { }

    public static int resolver(String ifMatch, Integer cuerpo) {
        if (cuerpo != null) {
            return cuerpo;
        }
        if (ifMatch != null && !ifMatch.isBlank()) {
            String limpio = ifMatch.trim();
            if (limpio.startsWith("W/")) {
                limpio = limpio.substring(2);
            }
            limpio = limpio.replace("\"", "");
            try {
                return Integer.parseInt(limpio);
            } catch (NumberFormatException e) {
                throw ApiException.invalido("REVISION_INVALIDA", "La cabecera If-Match debe contener la revisión numérica.",
                        List.of(new ApiException.Campo("If-Match", "Revisión no válida")));
            }
        }
        throw ApiException.invalido("REVISION_REQUERIDA",
                "Indique la revisión del registro (campo revision o cabecera If-Match).",
                List.of(new ApiException.Campo("revision", "Obligatoria")));
    }
}
