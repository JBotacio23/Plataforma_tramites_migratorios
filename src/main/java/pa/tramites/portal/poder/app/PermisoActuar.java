package pa.tramites.portal.poder.app;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.poder.app.PoderRepositorio.BaseActuar;
import pa.tramites.portal.poder.app.PoderRepositorio.Fila;
import pa.tramites.portal.poder.dominio.EstadoRepresentacion;
import pa.tramites.portal.poder.dominio.Facultad;
import pa.tramites.portal.poder.dominio.PoderVistas.Motivo;
import pa.tramites.portal.poder.dominio.PoderVistas.PuedeActuar;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/**
 * Condicion de actuar (D04, HU-035, 039): asignacion operativa (responsable del caso) + idoneidad vigente + poder
 * APROBADO, no revocado, vigente y que cubre la facultad. Preparar el borrador NO la exige. El veredicto coincide con
 * la funcion SQL {@code portal.fn_puede_actuar}, que la F8 usa en el trigger de actuaciones; aqui ademas se explican
 * los motivos para la interfaz.
 */
@Component
@Transactional
public class PermisoActuar {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");

    private final PoderRepositorio repo;
    private final AutorizacionRecurso autorizacion;

    public PermisoActuar(PoderRepositorio repo, AutorizacionRecurso autorizacion) {
        this.repo = repo;
        this.autorizacion = autorizacion;
    }

    /** Comprueba para el expediente visible de la sesion; sin relacion con el caso, 404 uniforme. */
    @Transactional(readOnly = true)
    public PuedeActuar comprobar(UUID expedienteId, LocalDate fecha, String facultad) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelExpediente(expedienteId);
        String fac = validarFacultad(facultad);
        LocalDate dia = fecha == null ? LocalDate.now(PANAMA) : fecha;
        BaseActuar base = repo.baseActuar(bufete, expedienteId).orElseThrow(ApiException::noEncontrado);
        LocalDate hoy = LocalDate.now(PANAMA);
        List<Motivo> motivos = new ArrayList<>();
        if (!base.responsableActivo() || !base.responsableAbogado()) {
            motivos.add(new Motivo("RESPONSABLE_NO_HABILITADO", "El responsable del caso no es un abogado activo del bufete."));
        }
        if (base.idoneidadVigenteHasta() == null || base.idoneidadVigenteHasta().isBefore(hoy)) {
            motivos.add(new Motivo("IDONEIDAD_NO_VIGENTE", "La idoneidad del abogado responsable no está vigente."));
        }
        List<Fila> poderes = repo.deAbogadoYCliente(bufete, base.clienteId(), base.responsableId());
        Fila vigente = poderes.stream().filter(p -> cubre(p, dia, hoy, fac)).findFirst().orElse(null);
        if (vigente == null) {
            motivos.add(motivoDePoder(poderes, dia, hoy, fac));
        }
        boolean puede = motivos.isEmpty();
        return new PuedeActuar(puede, dia, fac, vigente == null ? null : vigente.id(), motivos);
    }

    /** Veredicto de la funcion SQL (misma regla que aplicaran los triggers de la F8). */
    @Transactional(readOnly = true)
    public boolean veredictoSql(UUID expedienteId, LocalDate fecha, String facultad) {
        return repo.puedeActuarSql(expedienteId, fecha, facultad);
    }

    private static boolean cubre(Fila p, LocalDate dia, LocalDate hoy, String facultad) {
        return p.estado() == EstadoRepresentacion.APROBADA && p.revocadaEn() == null
                && enVentana(p, dia) && enVentana(p, hoy) && (facultad == null || p.facultades().contains(facultad));
    }

    private static boolean enVentana(Fila p, LocalDate dia) {
        return !p.desde().isAfter(dia) && (p.hasta() == null || !p.hasta().isBefore(dia));
    }

    /** El motivo MAS relevante entre los poderes existentes (o SIN_PODER si no hay ninguno). */
    private static Motivo motivoDePoder(List<Fila> poderes, LocalDate dia, LocalDate hoy, String facultad) {
        if (poderes.isEmpty()) {
            return new Motivo("SIN_PODER", "El abogado responsable no tiene un poder registrado para este cliente.");
        }
        boolean vigenteSinFacultad = poderes.stream().anyMatch(p -> p.estado() == EstadoRepresentacion.APROBADA
                && enVentana(p, dia) && enVentana(p, hoy) && facultad != null && !p.facultades().contains(facultad));
        if (vigenteSinFacultad) {
            return new Motivo("FACULTAD_NO_CUBIERTA", "El poder vigente no cubre la facultad requerida.");
        }
        if (poderes.stream().anyMatch(p -> p.estado() == EstadoRepresentacion.APROBADA && p.desde().isAfter(dia))) {
            return new Motivo("PODER_NO_INICIADO", "El poder aprobado aún no inicia su vigencia.");
        }
        if (poderes.stream().anyMatch(p -> p.estado() == EstadoRepresentacion.EN_REVISION)) {
            return new Motivo("PODER_EN_REVISION", "El poder sigue en revisión: puede preparar el borrador, pero no actuar.");
        }
        if (poderes.stream().anyMatch(p -> p.estado() == EstadoRepresentacion.APROBADA)) {
            return new Motivo("PODER_VENCIDO", "El poder aprobado está vencido.");
        }
        if (poderes.stream().anyMatch(p -> p.estado() == EstadoRepresentacion.REVOCADA)) {
            return new Motivo("PODER_REVOCADO", "El poder fue revocado.");
        }
        return new Motivo("PODER_RECHAZADO", "El poder fue rechazado.");
    }

    private static String validarFacultad(String facultad) {
        if (facultad == null || facultad.isBlank()) {
            return null;
        }
        try {
            return Facultad.valueOf(facultad.trim()).name();
        } catch (IllegalArgumentException e) {
            throw ApiException.invalido("VALIDACION", "La facultad indicada no existe en el catálogo.",
                    List.of(new ApiException.Campo("facultad", "Facultad no válida")));
        }
    }
}
