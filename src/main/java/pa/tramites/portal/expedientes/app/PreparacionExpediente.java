package pa.tramites.portal.expedientes.app;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.expedientes.dominio.ExpedienteVistas.Base;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.NivelAcceso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Guardia comun de lectura y preparacion de un expediente (formularios y documentos). Orden: sesion y bufete, relacion
 * con el caso (404 uniforme si no hay), capacidad del rol (403) y reglas del caso (cerrado, independencia del revisor).
 * Preparar requiere ser titular, responsable o delegado vigente; el revisor asignado solo lee y decide (matriz 5.3).
 */
@Component
public class PreparacionExpediente {

    private static final Set<NivelAcceso> PREPARAN = EnumSet.of(NivelAcceso.TITULAR, NivelAcceso.RESPONSABLE,
            NivelAcceso.DELEGADO, NivelAcceso.DELEGADO_EXPEDIENTE);

    /** Expediente ya autorizado para la sesion, con el nivel de relacion que lo autoriza. */
    public record Contexto(UUID bufeteId, Base expediente, NivelAcceso nivel) { }

    private final AutorizacionRecurso autorizacion;
    private final ExpedienteRepositorio expedientes;

    public PreparacionExpediente(AutorizacionRecurso autorizacion, ExpedienteRepositorio expedientes) {
        this.autorizacion = autorizacion;
        this.expedientes = expedientes;
    }

    /** Lectura: cualquier relacion con el caso; sin relacion, 404 uniforme (nunca 403). */
    public Contexto lectura(UUID expedienteId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelExpediente(expedienteId);
        Base base = expedientes.base(bufete, expedienteId).orElseThrow(ApiException::noEncontrado);
        return new Contexto(bufete, base, nivel);
    }

    /** Preparacion: ademas exige la capacidad {@code permiso}, relacion de trabajo, caso abierto y no ser su revisor. */
    public Contexto preparacion(UsuarioSesion u, UUID expedienteId, Permiso permiso) {
        Contexto c = lectura(expedienteId);
        autorizacion.exigir(permiso);
        if (!PREPARAN.contains(c.nivel())) {
            throw ApiException.prohibido("Su relación con el caso no permite prepararlo.");
        }
        if (u.usuarioId().equals(c.expediente().revisorId())) {
            throw ApiException.prohibido("El revisor asignado no puede preparar el caso (independencia).");
        }
        if (c.expediente().cerrado()) {
            throw ApiException.conflicto("EXPEDIENTE_CERRADO", "El expediente está cerrado.");
        }
        return c;
    }

    /** True si la sesion puede preparar el caso (para el indicador {@code editable} de las vistas). */
    public boolean puedePreparar(UsuarioSesion u, Contexto c, Permiso permiso) {
        return autorizacion.puede(permiso) && PREPARAN.contains(c.nivel())
                && !u.usuarioId().equals(c.expediente().revisorId()) && !c.expediente().cerrado();
    }
}
