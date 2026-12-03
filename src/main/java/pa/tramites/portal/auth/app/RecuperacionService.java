package pa.tramites.portal.auth.app;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.auth.app.AuthRepositorio.Consumo;
import pa.tramites.portal.auth.dominio.PoliticaClave;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.CriptoUtil;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.notificaciones.app.Mensajero;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * HU-123: recuperacion de acceso. Tokens de UN solo uso con caducidad (30 min), guardados solo como SHA-256 y NUNCA
 * escritos en logs. La solicitud responde igual exista o no la cuenta (HU-122). El administrador puede generar un
 * enlace que se muestra UNA vez (G-05).
 */
@Service
public class RecuperacionService {

    /** Enlace de un solo uso; {@code url} se muestra una vez y no se puede recuperar despues. */
    public record Enlace(String url, OffsetDateTime expiraEn) { }

    private final AuthRepositorio repo;
    private final MiembroRepositorio miembros;
    private final Mensajero mensajero;
    private final EjecutorTenant ejecutor;
    private final AuditoriaService auditoria;
    private final SesionesService sesiones;
    private final PasswordEncoder encoder;
    private final AppProperties props;

    public RecuperacionService(AuthRepositorio repo, MiembroRepositorio miembros, Mensajero mensajero,
                               EjecutorTenant ejecutor, AuditoriaService auditoria, SesionesService sesiones,
                               PasswordEncoder encoder, AppProperties props) {
        this.repo = repo;
        this.miembros = miembros;
        this.mensajero = mensajero;
        this.ejecutor = ejecutor;
        this.auditoria = auditoria;
        this.sesiones = sesiones;
        this.encoder = encoder;
        this.props = props;
    }

    /** AUT-05: registra la solicitud si la cuenta existe y esta activa; no devuelve nada que la distinga. */
    public void solicitar(String emailEntrada) {
        String email = AuthService.normalizarEmail(emailEntrada);
        Optional<AuthRepositorio.Credencial> cuenta = repo.buscarCredencial(email)
                .filter(c -> !c.proveedor() && c.activo() && c.bufeteActivo());
        cuenta.ifPresent(c -> ejecutor.enBufete(c.bufeteId(), c.usuarioId(), () -> {
            emitir(c.bufeteId(), c.usuarioId(), c.email(), null);
            auditoria.registrar(c.bufeteId(), AuditoriaService.ACTOR_MIEMBRO, c.usuarioId(),
                    Acciones.RECUPERACION_SOLICITADA, "CUENTA", c.usuarioId(), Map.of());
            return null;
        }));
    }

    /** AUT-07: el administrador genera el enlace de un integrante de SU bufete (se muestra una vez). */
    @Transactional
    public Enlace generarParaMiembro(UsuarioSesion admin, UUID miembroId) {
        var miembro = miembros.buscar(admin.bufeteId(), miembroId).orElseThrow(ApiException::noEncontrado);
        Enlace enlace = emitir(admin.bufeteId(), miembro.id(), miembro.email(), admin.usuarioId());
        auditoria.registrarDe(admin, Acciones.RECUPERACION_ENLACE_GENERADO, "MIEMBRO", miembro.id(), Map.of());
        return enlace;
    }

    /** AUT-06: aplica el token (un solo uso) y fija la nueva clave; cierra todas las sesiones de la cuenta. */
    public void restablecer(String token, String claveNueva) {
        PoliticaClave.validar(claveNueva, null, "claveNueva");
        Optional<Consumo> consumo = repo.consumirRecuperacion(CriptoUtil.sha256(token), encoder.encode(claveNueva));
        Consumo c = consumo.orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "ENLACE_INVALIDO",
                "El enlace no es válido o ya caducó. Solicite uno nuevo."));
        sesiones.invalidarDe(c.sujetoId(), null);
        auditoria.registrar(c.bufeteId(), c.proveedor() ? AuditoriaService.ACTOR_PROVEEDOR : AuditoriaService.ACTOR_MIEMBRO,
                c.sujetoId(), Acciones.CLAVE_RESTABLECIDA, "CUENTA", c.sujetoId(), Map.of());
    }

    private Enlace emitir(UUID bufeteId, UUID miembroId, String email, UUID generadoPor) {
        String token = CriptoUtil.tokenAleatorio();
        OffsetDateTime expira = repo.insertarRecuperacion(false, miembroId, CriptoUtil.sha256(token),
                props.recuperacion().minutosValidez(), generadoPor);
        String url = props.baseUrl() + "/recuperar?token=" + token;
        mensajero.entregar(bufeteId, Mensajero.Tipo.RECUPERACION, email, url, expira);
        return new Enlace(url, expira);
    }
}
