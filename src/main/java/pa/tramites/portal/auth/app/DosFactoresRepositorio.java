package pa.tramites.portal.auth.app;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistencia del segundo factor. Exige transaccion con contexto (bufete del miembro o proveedor). */
public interface DosFactoresRepositorio {

    /** Estado del factor de una cuenta; {@code secretoCifrado} es nulo si no esta activo. */
    record Estado(boolean activo, byte[] secretoCifrado) {
        @Override
        public boolean equals(Object otro) {
            return otro instanceof Estado e && activo == e.activo && Arrays.equals(secretoCifrado, e.secretoCifrado);
        }

        @Override
        public int hashCode() {
            return 31 * Boolean.hashCode(activo) + Arrays.hashCode(secretoCifrado);
        }

        @Override
        public String toString() {
            return "Estado[activo=" + activo + "]";
        }
    }

    Optional<Estado> estado(boolean proveedor, UUID id);

    /** Activa (o sustituye) el factor y fija el ultimo paso aceptado. */
    void activar(boolean proveedor, UUID id, byte[] secretoCifrado, long paso);

    /** Acepta un paso TOTP solo si es posterior al ultimo usado. Atomico: false = codigo repetido. */
    boolean consumirPaso(boolean proveedor, UUID id, long paso);

    /** Invalida los codigos de recuperacion vigentes y guarda los nuevos (solo sus huellas). */
    void reemplazarCodigos(boolean proveedor, UUID id, List<byte[]> huellas);

    /** Marca usado un codigo vigente. Atomico: false = no existe o ya se uso. */
    boolean consumirCodigo(boolean proveedor, UUID id, byte[] huella);

    int codigosDisponibles(boolean proveedor, UUID id);

    /** Quita el factor e invalida sus codigos: la cuenta debera enrolar de nuevo. */
    void restablecer(boolean proveedor, UUID id);
}
