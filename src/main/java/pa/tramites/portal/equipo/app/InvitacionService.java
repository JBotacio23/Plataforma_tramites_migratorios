package pa.tramites.portal.equipo.app;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.auth.app.AuthService;
import pa.tramites.portal.auth.dominio.PoliticaClave;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.CriptoUtil;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.equipo.dominio.InvitacionBufete;
import pa.tramites.portal.equipo.dominio.ReglasRoles;
import pa.tramites.portal.notificaciones.app.Mensajero;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * HU-158: invitaciones de un solo uso que caducan. El token solo existe en el enlace mostrado UNA vez al
 * administrador (se guarda su SHA-256 y una copia cifrada del enlace que se purga al expirar).
 */
@Service
public class InvitacionService {
    private static final String OBJ_INVITACION = "INVITACION";
    private static final String K_ROLES = "roles";
    private static final String COD_INVALIDA = "INVITACION_INVALIDA";


    /** Resultado de crear una invitacion; {@code enlace} no se podra recuperar despues. */
    public record Creacion(UUID id, String email, List<Rol> roles, OffsetDateTime expiraEn, String enlace) { }

    /** Datos que ve quien abre el enlace (sin identificadores internos de otros usuarios). */
    public record Publica(String bufete, String email, List<Rol> roles, OffsetDateTime expiraEn) { }

    private static final String MENSAJE_INVALIDA = "La invitación no es válida o ya caducó. Pida una nueva al administrador.";

    private final InvitacionRepositorio invitaciones;
    private final MiembroRepositorio miembros;
    private final Mensajero mensajero;
    private final AuditoriaService auditoria;
    private final EjecutorTenant ejecutor;
    private final PasswordEncoder encoder;
    private final AppProperties props;

    public InvitacionService(InvitacionRepositorio invitaciones, MiembroRepositorio miembros, Mensajero mensajero,
                             AuditoriaService auditoria, EjecutorTenant ejecutor, PasswordEncoder encoder,
                             AppProperties props) {
        this.invitaciones = invitaciones;
        this.miembros = miembros;
        this.mensajero = mensajero;
        this.auditoria = auditoria;
        this.ejecutor = ejecutor;
        this.encoder = encoder;
        this.props = props;
    }

    /** EQP-04: invitacion del administrador a su propio bufete. */
    @Transactional
    public Creacion crear(UsuarioSesion admin, String emailEntrada, Set<Rol> roles) {
        Creacion c = emitir(admin.bufeteId(), emailEntrada, roles, admin.usuarioId(), null);
        auditoria.registrarDe(admin, Acciones.INVITACION_CREADA, OBJ_INVITACION, c.id(),
                Map.of("email", c.email(), K_ROLES, c.roles().stream().map(Enum::name).toList()));
        return c;
    }

    /**
     * LIC-10: invitacion del administrador inicial de un bufete recien registrado por el proveedor ({@code roles}:
     * ADMINISTRADOR, o ADMINISTRADOR+ABOGADO en una practica individual).
     */
    @Transactional
    public Creacion crearDeProveedor(UsuarioSesion proveedor, UUID bufeteId, String emailEntrada, Set<Rol> roles) {
        Creacion c = emitir(bufeteId, emailEntrada, roles, null, proveedor.usuarioId());
        auditoria.registrar(bufeteId, AuditoriaService.ACTOR_PROVEEDOR, proveedor.usuarioId(),
                Acciones.INVITACION_CREADA, OBJ_INVITACION, c.id(),
                Map.of("email", c.email(), K_ROLES, c.roles().stream().map(Enum::name).toList()));
        return c;
    }

    private Creacion emitir(UUID bufeteId, String emailEntrada, Set<Rol> roles, UUID creadaPor, UUID creadaPorProveedor) {
        String email = AuthService.normalizarEmail(emailEntrada);
        ReglasRoles.validar(roles);
        if (roles.contains(Rol.ABOGADO) && !roles.contains(Rol.REVISOR) && miembros.practicaIndividualConAbogado(bufeteId)) {
            // Aviso temprano; la BD lo garantiza igualmente al aceptar (V18).
            throw ApiException.invalido("PRACTICA_INDIVIDUAL_UN_ABOGADO",
                    "Una práctica individual admite un solo abogado principal. Para la revisión, invite a un colega "
                            + "con los roles ABOGADO y REVISOR.");
        }
        if (miembros.existeEmail(bufeteId, email)) {
            throw ApiException.conflicto("EMAIL_NO_DISPONIBLE", "Ese correo ya pertenece a un integrante del bufete.");
        }
        invitaciones.caducarVencidas(bufeteId, email);
        if (invitaciones.existePendiente(bufeteId, email)) {
            throw ApiException.conflicto("INVITACION_PENDIENTE",
                    "Ya hay una invitación pendiente para ese correo. Revóquela para emitir otra.");
        }
        String token = CriptoUtil.tokenAleatorio();
        UUID id = UUID.randomUUID();
        OffsetDateTime expira = invitaciones.insertar(id, bufeteId, email, roles, CriptoUtil.sha256(token),
                creadaPor, creadaPorProveedor, props.invitacion().diasValidez());
        String enlace = props.baseUrl() + "/invitacion?token=" + token;
        mensajero.entregar(bufeteId, Mensajero.Tipo.INVITACION, email, enlace, expira);
        return new Creacion(id, email, roles.stream().sorted().toList(), expira, enlace);
    }

    @Transactional(readOnly = true)
    public List<InvitacionBufete> listar(UsuarioSesion admin, String estado) {
        return invitaciones.listar(admin.bufeteId()).stream()
                .filter(i -> estado == null || i.estado().name().equals(estado))
                .toList();
    }

    /** EQP-06: revoca una invitacion pendiente de SU bufete (404 uniforme si no existe o ya no esta pendiente). */
    @Transactional
    public void revocar(UsuarioSesion admin, UUID id) {
        InvitacionBufete i = invitaciones.buscar(admin.bufeteId(), id).orElseThrow(ApiException::noEncontrado);
        if (invitaciones.revocar(admin.bufeteId(), id) == 0) {
            throw ApiException.conflicto("INVITACION_NO_PENDIENTE", "La invitación ya no está pendiente (" + i.estado().name() + ").");
        }
        auditoria.registrarDe(admin, Acciones.INVITACION_REVOCADA, OBJ_INVITACION, id, Map.of());
    }

    /** EQP-07: organizacion y rol a aceptar. Respuesta uniforme 404 si el token no existe, vencio o se uso. */
    public Publica consultar(String token) {
        var inv = invitaciones.buscarPorToken(CriptoUtil.sha256(token))
                .filter(i -> i.vigente()).orElseThrow(() -> new ApiException(
                        org.springframework.http.HttpStatus.NOT_FOUND, COD_INVALIDA, MENSAJE_INVALIDA));
        return new Publica(inv.razonSocial(), inv.email(), inv.roles().stream().sorted().toList(), inv.expiraEn());
    }

    /** EQP-08: crea la cuenta del invitado. Operacion atomica y de un solo uso. */
    public void aceptar(String token, String nombreCompleto, String clave) {
        var inv = invitaciones.buscarPorToken(CriptoUtil.sha256(token))
                .filter(i -> i.vigente()).orElseThrow(() -> new ApiException(
                        org.springframework.http.HttpStatus.NOT_FOUND, COD_INVALIDA, MENSAJE_INVALIDA));
        PoliticaClave.validar(clave, inv.email(), "clave");
        if (invitaciones.emailEnUso(inv.email())) {
            throw ApiException.conflicto("EMAIL_NO_DISPONIBLE",
                    "No es posible completar esta invitación. Contacte al administrador del bufete.");
        }
        UUID nuevo = UUID.randomUUID();
        String hash = encoder.encode(clave);
        ejecutor.enBufete(inv.bufeteId(), nuevo, () -> {
            if (invitaciones.reservarAceptacion(inv.bufeteId(), inv.invitacionId()) != 1) {
                throw new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, COD_INVALIDA,
                        MENSAJE_INVALIDA);
            }
            miembros.insertar(nuevo, inv.bufeteId(), inv.email(), nombreCompleto.trim(), hash);
            miembros.insertarRoles(inv.bufeteId(), nuevo, inv.roles());
            invitaciones.vincularUsuario(inv.bufeteId(), inv.invitacionId(), nuevo);
            miembros.exigirRestriccionesInmediatas();
            List<String> roles = inv.roles().stream().map(Enum::name).sorted().toList();
            auditoria.registrar(inv.bufeteId(), AuditoriaService.ACTOR_MIEMBRO, nuevo, Acciones.INVITACION_ACEPTADA,
                    OBJ_INVITACION, inv.invitacionId(), Map.of(K_ROLES, roles));
            auditoria.registrar(inv.bufeteId(), AuditoriaService.ACTOR_MIEMBRO, nuevo, Acciones.MIEMBRO_CREADO,
                    "MIEMBRO", nuevo, Map.of(K_ROLES, roles));
            return null;
        });
    }
}
