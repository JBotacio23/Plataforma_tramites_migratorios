package pa.tramites.portal.integraciones.app;

import java.util.List;
import java.util.Optional;

/** Registros ficticios de TE / CSS / RP contra los que comparan los adaptadores simulados (demo del Sprint 6). */
public interface RegistroFicticioRepositorio {

    /** Valores guardados (sin la clave) en el orden del contrato, o vacio si la clave no esta registrada. */
    Optional<List<String>> valores(String entidad, String verificacionTipo, String claveNormalizada);
}
