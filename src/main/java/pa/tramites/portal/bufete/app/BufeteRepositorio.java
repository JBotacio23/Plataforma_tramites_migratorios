package pa.tramites.portal.bufete.app;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.bufete.dominio.Bufete;
import pa.tramites.portal.bufete.dominio.ModoBufete;
import pa.tramites.portal.bufete.dominio.TipoOrganizacion;

/** Puerto de persistencia del bufete. */
public interface BufeteRepositorio {

    /** Fila minima de la consola del proveedor (vista v_bufete_proveedor). */
    record Resumen(UUID id, String razonSocial, String modo, boolean activo, String tipoOrganizacion) { }

    Optional<Bufete> buscar(UUID bufeteId);

    /** Actualiza si la revision coincide; devuelve filas afectadas (0 = conflicto o inexistente). */
    int actualizar(UUID bufeteId, String razonSocial, String contactoNombre, String contactoEmail,
                   String contactoTelefono, int umbralAlertaDias, int plazoDerechosDiasHabiles, int revision);

    /** Actualiza solo el umbral de alerta de plazo (HU-030) si la revision coincide; 0 = conflicto. */
    int actualizarUmbral(UUID bufeteId, int umbralAlertaDias, int revision);

    List<Resumen> listarParaProveedor();

    Optional<UUID> buscarPorRazonSocial(String razonSocial);

    /** Alta mediante portal.fn_crear_bufete (exige contexto de proveedor). */
    UUID crear(String razonSocial, String contactoNombre, String contactoEmail, String contactoTelefono,
               ModoBufete modo, TipoOrganizacion tipo);
}
