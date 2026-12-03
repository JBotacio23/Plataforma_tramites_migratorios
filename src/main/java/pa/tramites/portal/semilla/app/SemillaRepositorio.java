package pa.tramites.portal.semilla.app;

import java.util.Optional;
import java.util.UUID;

/** Persistencia auxiliar de la semilla (cuenta del proveedor). Exige contexto de proveedor. */
public interface SemillaRepositorio {

    Optional<UUID> buscarProveedor(String email);

    void insertarProveedor(UUID id, String email, String nombre, String passwordHash);
}
