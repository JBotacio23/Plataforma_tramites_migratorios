package pa.tramites.portal.formularios.app;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.formularios.dominio.FormularioVistas.FormularioFijado;
import pa.tramites.portal.formularios.dominio.FormularioVistas.VersionResumen;

/** Puerto de persistencia de formularios. Exige transaccion con contexto de bufete (RLS). */
public interface FormularioRepositorio {

    /** Version en edicion del expediente con los datos guardados (texto JSON) y la modalidad. */
    record VersionTrabajo(UUID versionId, int numero, EstadoVersion estado, int revision, int datosRevision,
                          String datosJson, UUID formularioVersionId, short modalidadId, String modalidadCodigo,
                          String modalidadNombre, boolean esResidencia, String codigoExpediente) { }

    /** Requisito del expediente (la definicion del catalogo se une por {@code requisitoDefId}). */
    record RequisitoFila(UUID requisitoId, UUID requisitoDefId, boolean aplica, EstadoRequisito estado,
                         String observacion) { }

    Optional<VersionTrabajo> versionActual(UUID bufeteId, UUID expedienteId);

    List<RequisitoFila> requisitos(UUID bufeteId, UUID versionId);

    /**
     * Reemplaza los datos si la revision coincide y la version sigue en BORRADOR; {@code subirDatosRevision} incrementa
     * {@code datos_revision} (D07). Devuelve filas afectadas (0 = conflicto).
     */
    int guardarDatos(UUID bufeteId, UUID versionId, String datosJson, boolean subirDatosRevision, int revisionEsperada);

    /** Registra al usuario como preparador de la version (insumo de la independencia del revisor, G-21). */
    void registrarPreparador(UUID bufeteId, UUID versionId, UUID usuarioId);

    /** Cambia la aplicabilidad de un requisito y recalcula su estado a partir de su adjunto activo. */
    void fijarAplica(UUID bufeteId, UUID requisitoId, boolean aplica);

    Optional<FormularioFijado> formularioFijado(UUID formularioVersionId);

    List<VersionResumen> versiones(UUID bufeteId, UUID expedienteId);
}
