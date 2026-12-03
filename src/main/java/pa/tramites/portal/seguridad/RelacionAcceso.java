package pa.tramites.portal.seguridad;

import java.util.Optional;
import java.util.UUID;

/** Puerto de la relacion de acceso (SQL {@code fn_nivel_*}). Exige transaccion con contexto de bufete. */
public interface RelacionAcceso {

    /** Nivel del usuario de la sesion con el cliente; vacio si no hay relacion o el cliente no es visible. */
    Optional<NivelAcceso> nivelCliente(UUID clienteId);

    /** Nivel del usuario de la sesion con el expediente; vacio si no hay relacion o no es visible. */
    Optional<NivelAcceso> nivelExpediente(UUID expedienteId);
}
