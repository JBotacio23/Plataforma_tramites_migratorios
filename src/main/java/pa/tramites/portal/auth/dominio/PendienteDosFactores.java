package pa.tramites.portal.auth.dominio;

import java.util.Objects;
import java.util.Arrays;
import java.io.Serializable;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Clave correcta pero segundo factor sin verificar. Se guarda en la sesion SIN autenticar: para el resto de la
 * aplicacion la peticion sigue siendo anonima. Caduca pronto y se revalida contra la cuenta antes de abrir sesion.
 *
 * @param enrolar        true si la cuenta aun no tiene segundo factor y debe activarlo
 * @param huellaClave    SHA-256 del hash de la clave: si la clave cambia, el estado deja de servir
 * @param secretoCifrado secreto propuesto durante el enrolamiento (cifrado); nulo hasta enrolar
 */
public record PendienteDosFactores(UsuarioSesion usuario, boolean enrolar, byte[] huellaClave, byte[] secretoCifrado,
                                   long expiraEnEpochSegundos) implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Atributo de sesion donde vive este estado. */
    public static final String ATRIBUTO = "pa.tramites.segundoFactorPendiente";

    @Override
    public boolean equals(Object otro) {
        return otro instanceof PendienteDosFactores p && enrolar == p.enrolar
                && expiraEnEpochSegundos == p.expiraEnEpochSegundos && Objects.equals(usuario, p.usuario)
                && Arrays.equals(huellaClave, p.huellaClave) && Arrays.equals(secretoCifrado, p.secretoCifrado);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * Objects.hash(usuario, enrolar, expiraEnEpochSegundos) + Arrays.hashCode(huellaClave))
                + Arrays.hashCode(secretoCifrado);
    }

    public PendienteDosFactores conSecreto(byte[] cifrado) {
        return new PendienteDosFactores(usuario, enrolar, huellaClave, cifrado, expiraEnEpochSegundos);
    }

    @Override
    public String toString() {
        return "PendienteDosFactores[***]";
    }
}
