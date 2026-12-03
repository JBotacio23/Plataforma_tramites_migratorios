package pa.tramites.portal.bufete.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.bufete.dominio.Bufete;
import pa.tramites.portal.bufete.dominio.ModoBufete;
import pa.tramites.portal.bufete.dominio.TipoOrganizacion;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.equipo.app.InvitacionService;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/** Perfil del bufete (HU-157): consulta/edicion por el administrador y alta por el proveedor (LIC-10). */
@Service
public class BufeteService {

    private static final String OBJ_BUFETE = "BUFETE";

    /** Datos editables del perfil. */
    public record Perfil(String razonSocial, String contactoNombre, String contactoEmail, String contactoTelefono,
                         int umbralAlertaDias, int plazoDerechosDiasHabiles) { }

    /** Resultado del alta de un bufete: su id y la invitacion del administrador inicial. */
    public record Alta(UUID bufeteId, InvitacionService.Creacion invitacion) { }

    private final BufeteRepositorio repo;
    private final AuditoriaService auditoria;
    private final InvitacionService invitaciones;
    private final EjecutorTenant ejecutor;

    public BufeteService(BufeteRepositorio repo, AuditoriaService auditoria, InvitacionService invitaciones,
                         EjecutorTenant ejecutor) {
        this.repo = repo;
        this.auditoria = auditoria;
        this.invitaciones = invitaciones;
        this.ejecutor = ejecutor;
    }

    @Transactional(readOnly = true)
    public Bufete obtener(UsuarioSesion u) {
        if (u.bufeteId() == null) {
            throw ApiException.noEncontrado();
        }
        return repo.buscar(u.bufeteId()).orElseThrow(ApiException::noEncontrado);
    }

    @Transactional
    public Bufete actualizar(UsuarioSesion admin, Perfil datos, int revision) {
        Bufete actual = obtener(admin);
        if (actual.revision() != revision) {
            throw ApiException.conflictoRevision(actual.revision());
        }
        if (repo.actualizar(admin.bufeteId(), datos.razonSocial().trim(), datos.contactoNombre(),
                datos.contactoEmail(), datos.contactoTelefono(), datos.umbralAlertaDias(),
                datos.plazoDerechosDiasHabiles(), revision) == 0) {
            throw ApiException.conflictoRevision(obtener(admin).revision());
        }
        List<String> cambiados = new ArrayList<>();
        if (!actual.razonSocial().equals(datos.razonSocial().trim())) {
            cambiados.add("razonSocial");
        }
        if (!java.util.Objects.equals(actual.contactoNombre(), datos.contactoNombre())) {
            cambiados.add("contactoNombre");
        }
        if (!java.util.Objects.equals(actual.contactoEmail(), datos.contactoEmail())) {
            cambiados.add("contactoEmail");
        }
        if (!java.util.Objects.equals(actual.contactoTelefono(), datos.contactoTelefono())) {
            cambiados.add("contactoTelefono");
        }
        if (actual.umbralAlertaDias() != datos.umbralAlertaDias()) {
            cambiados.add("umbralAlertaDias");
        }
        if (actual.plazoDerechosDiasHabiles() != datos.plazoDerechosDiasHabiles()) {
            cambiados.add("plazoDerechosDiasHabiles");
        }
        // Solo nombres de campos: el audit no guarda valores.
        auditoria.registrarDe(admin, Acciones.BUFETE_ACTUALIZADO, OBJ_BUFETE, admin.bufeteId(), Map.of("campos", cambiados));
        return obtener(admin);
    }

    /** Umbral de alerta de plazo del bufete indicado (uso interno del job; exige contexto del bufete). */
    @Transactional(readOnly = true)
    public int obtenerUmbral(UUID bufeteId) {
        return repo.buscar(bufeteId).orElseThrow(ApiException::noEncontrado).umbralAlertaDias();
    }

    /** EXP-10 (HU-030): el administrador fija el umbral de "plazo cercano" con control de revision. */
    @Transactional
    public Bufete actualizarUmbral(UsuarioSesion admin, int dias, int revision) {
        Bufete actual = obtener(admin);
        if (actual.revision() != revision) {
            throw ApiException.conflictoRevision(actual.revision());
        }
        if (repo.actualizarUmbral(admin.bufeteId(), dias, revision) == 0) {
            throw ApiException.conflictoRevision(obtener(admin).revision());
        }
        auditoria.registrarDe(admin, Acciones.AJUSTE_ALERTAS_ACTUALIZADO, OBJ_BUFETE, admin.bufeteId(),
                Map.of("anterior", actual.umbralAlertaDias(), "nuevo", dias));
        return obtener(admin);
    }

    /** LIC-09: lista minima de bufetes (solo proveedor; la vista exige contexto de proveedor). */
    @Transactional(readOnly = true)
    public List<BufeteRepositorio.Resumen> listarParaProveedor() {
        return repo.listarParaProveedor();
    }

    /**
     * LIC-10: registra el bufete contratante y emite la invitacion de su administrador inicial. En una practica
     * INDIVIDUAL el administrador inicial es el propio abogado (ADMINISTRADOR+ABOGADO).
     */
    public Alta crear(UsuarioSesion proveedor, Perfil datos, ModoBufete modo, TipoOrganizacion tipo, String adminEmail) {
        Set<Rol> rolesAdmin = tipo == TipoOrganizacion.INDIVIDUAL
                ? Set.of(Rol.ADMINISTRADOR, Rol.ABOGADO) : Set.of(Rol.ADMINISTRADOR);
        return ejecutor.comoProveedor(proveedor.usuarioId(), () -> {
            UUID id = repo.crear(datos.razonSocial().trim(), datos.contactoNombre(), datos.contactoEmail(),
                    datos.contactoTelefono(), modo, tipo);
            InvitacionService.Creacion invitacion = ejecutor.comoProveedorEnBufete(proveedor.usuarioId(), id,
                    () -> invitaciones.crearDeProveedor(proveedor, id, adminEmail, rolesAdmin));
            auditoria.registrar(id, AuditoriaService.ACTOR_PROVEEDOR, proveedor.usuarioId(), Acciones.BUFETE_CREADO,
                    OBJ_BUFETE, id, Map.of("modo", modo.name(), "tipoOrganizacion", tipo.name()));
            return new Alta(id, invitacion);
        });
    }
}
