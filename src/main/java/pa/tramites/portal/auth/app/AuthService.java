package pa.tramites.portal.auth.app;

import java.util.Objects;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.auth.app.AuthRepositorio.Credencial;
import pa.tramites.portal.auth.dominio.PoliticaClave;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.ContextoPeticion;
import pa.tramites.portal.comun.CriptoUtil;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Inicio de sesion y cambio de clave. Reglas (HU-119, HU-122):
 * <ul>
 *   <li>Argon2id con sal; cuenta inexistente e incorrecta responden IDENTICO (mismo codigo, mensaje y tiempo aproximado).</li>
 *   <li>5 fallos recientes bloquean temporalmente el correo (existente o no) y la respuesta es la misma 429.</li>
 *   <li>El correo se guarda solo como HMAC; nunca la clave. Nada de esto se escribe en logs.</li>
 * </ul>
 * Este servicio NO es transaccional a proposito: los intentos fallidos deben persistir aunque se lance la excepcion.
 */
@Service
public class AuthService {
    private static final String OBJ_CUENTA = "CUENTA";


    private static final Logger LOG = LoggerFactory.getLogger(AuthService.class);
    static final String MENSAJE_CREDENCIALES = "Correo o clave incorrectos.";

    private final AuthRepositorio repo;
    private final PasswordEncoder encoder;
    private final AuditoriaService auditoria;
    private final AppProperties props;
    private final SesionesService sesiones;
    private final EjecutorTenant ejecutor;
    private final MiembroRepositorio miembros;
    private final byte[] claveHmac;
    private final String hashFalso;

    public AuthService(AuthRepositorio repo, PasswordEncoder encoder, AuditoriaService auditoria, AppProperties props,
                       SesionesService sesiones, EjecutorTenant ejecutor, MiembroRepositorio miembros) {
        this.repo = repo;
        this.encoder = encoder;
        this.auditoria = auditoria;
        this.props = props;
        this.sesiones = sesiones;
        this.ejecutor = ejecutor;
        this.miembros = miembros;
        this.claveHmac = CriptoUtil.sha256(props.cryptoKey().getBytes(StandardCharsets.UTF_8));
        // Hash de una clave aleatoria: iguala el costo de verificar cuando la cuenta no existe.
        this.hashFalso = encoder.encode(CriptoUtil.tokenAleatorio());
    }

    /** Normaliza el correo para busqueda/almacenamiento: recorta y pasa a minusculas. */
    public static String normalizarEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    /** Resultado de una clave correcta: falta el segundo factor (verificarlo o, si no lo tiene, activarlo). */
    public record PrimerPaso(UsuarioSesion usuario, boolean enrolar, byte[] huellaClave) {
        @Override
        public boolean equals(Object otro) {
            return otro instanceof PrimerPaso p && enrolar == p.enrolar && Objects.equals(usuario, p.usuario)
                    && Arrays.equals(huellaClave, p.huellaClave);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(usuario, enrolar) + Arrays.hashCode(huellaClave);
        }

        @Override
        public String toString() {
            return "PrimerPaso[***]";
        }
    }

    /**
     * Primer factor. NO abre sesion: toda cuenta necesita el segundo factor. Lanza 401
     * {@code CREDENCIALES_INVALIDAS} (generico) o 429 {@code INTENTOS_EXCEDIDOS} (bloqueo temporal).
     * El acceso solo se registra como exitoso al superar el segundo factor, para que conocer la clave no
     * reinicie el contador de intentos del codigo.
     */
    public PrimerPaso login(String emailEntrada, String clave) {
        String email = normalizarEmail(emailEntrada);
        exigirSinBloqueo(email);

        Optional<Credencial> encontrada = repo.buscarCredencial(email);
        boolean claveOk = encoder.matches(clave, encontrada.map(Credencial::passwordHash).orElse(hashFalso));
        boolean valido = claveOk && encontrada.isPresent() && encontrada.get().activo()
                && encontrada.get().bufeteActivo();

        if (!valido) {
            repo.registrarIntento(huella(email), ContextoPeticion.ip(), false);
            Credencial c = encontrada.orElse(null);
            if (c != null) {
                repo.registrarLogin(c.proveedor(), c.usuarioId(), false, props.login().maxIntentos(),
                        props.login().bloqueoMinutos());
            }
            auditoria.registrarIndependiente(c == null ? null : c.bufeteId(),
                    c == null ? AuditoriaService.ACTOR_SISTEMA : actor(c), c == null ? null : c.usuarioId(),
                    Acciones.LOGIN_FALLIDO, null, null, Map.of());
            LOG.info("Login fallido (correlacion={})", ContextoPeticion.correlacion());
            // El fallo que alcanza el maximo ya responde con bloqueo.
            exigirSinBloqueo(email);
            throw new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED, "CREDENCIALES_INVALIDAS",
                    MENSAJE_CREDENCIALES);
        }

        Credencial c = encontrada.orElseThrow();
        return new PrimerPaso(sesionDe(c), !c.mfaActivo(), CriptoUtil.sha256(c.passwordHash()));
    }

    /** Lanza 429 si el correo esta bloqueado por intentos fallidos (de clave o de segundo factor). */
    void exigirSinBloqueo(String email) {
        Optional<Long> bloqueo = repo.segundosDeBloqueo(huella(email), props.login().maxIntentos(),
                props.login().bloqueoMinutos());
        if (bloqueo.isPresent()) {
            auditoria.registrarIndependiente(null, AuditoriaService.ACTOR_SISTEMA, null, Acciones.LOGIN_BLOQUEADO,
                    null, null, Map.of());
            throw bloqueado(bloqueo.get());
        }
    }

    /** Fallo del segundo factor: cuenta para el mismo bloqueo; el que alcanza el maximo responde 429. */
    void registrarFallo(Credencial c, String accion) {
        repo.registrarIntento(huella(c.email()), ContextoPeticion.ip(), false);
        repo.registrarLogin(c.proveedor(), c.usuarioId(), false, props.login().maxIntentos(),
                props.login().bloqueoMinutos());
        auditoria.registrarIndependiente(c.bufeteId(), actor(c), c.usuarioId(), accion, null, null, Map.of());
        exigirSinBloqueo(c.email());
    }

    /** Acceso completo (clave y segundo factor). */
    void registrarExito(Credencial c) {
        repo.registrarIntento(huella(c.email()), ContextoPeticion.ip(), true);
        repo.registrarLogin(c.proveedor(), c.usuarioId(), true, props.login().maxIntentos(),
                props.login().bloqueoMinutos());
        auditoria.registrar(c.bufeteId(), actor(c), c.usuarioId(), Acciones.LOGIN_OK, null, null, Map.of());
        LOG.info("Login correcto (correlacion={})", ContextoPeticion.correlacion());
    }

    static UsuarioSesion sesionDe(Credencial c) {
        return new UsuarioSesion(c.usuarioId(), c.bufeteId(), c.proveedor(), c.email(), c.nombre(), c.roles());
    }

    private byte[] huella(String email) {
        return CriptoUtil.hmacSha256(claveHmac, normalizarEmail(email));
    }

    /** AUT-16: cambia la contrasena de la cuenta autenticada y cierra las DEMAS sesiones. */
    public void cambiarClave(UsuarioSesion u, String claveActual, String claveNueva, String sesionActualId) {
        Credencial c = repo.buscarCredencial(u.email()).filter(x -> x.usuarioId().equals(u.usuarioId()))
                .orElseThrow(() -> ApiException.noAutenticado("Su sesión no es válida."));
        if (!encoder.matches(claveActual, c.passwordHash())) {
            throw ApiException.invalido("CLAVE_ACTUAL_INCORRECTA", "La clave actual no es correcta.",
                    java.util.List.of(new ApiException.Campo("claveActual", "La clave actual no es correcta.")));
        }
        PoliticaClave.validar(claveNueva, u.email(), "claveNueva");
        String hash = encoder.encode(claveNueva);
        Runnable actualizar = () -> {
            if (u.proveedor()) {
                repo.actualizarClaveProveedor(u.usuarioId(), hash);
            } else {
                miembros.actualizarClave(u.usuarioId(), hash);
            }
            auditoria.registrarDe(u, Acciones.CLAVE_CAMBIADA, OBJ_CUENTA, u.usuarioId(), Map.of());
        };
        if (u.proveedor()) {
            ejecutor.comoProveedor(u.usuarioId(), () -> {
                actualizar.run();
                return null;
            });
        } else {
            ejecutor.enBufete(u.bufeteId(), u.usuarioId(), () -> {
                actualizar.run();
                return null;
            });
        }
        sesiones.invalidarDe(u.usuarioId(), sesionActualId);
    }

    /** AUT-03: registra el cierre de sesion (la invalidacion HTTP la hace la capa web). */
    public void logout(UsuarioSesion u) {
        auditoria.registrarDe(u, Acciones.LOGOUT, OBJ_CUENTA, u.usuarioId(), Map.of());
    }

    /** AUT-15: cierra una sesion PROPIA (id opaco). Devuelve true si era la sesion actual. */
    public boolean cerrarSesion(UsuarioSesion u, String idOpaco, String idActual) {
        boolean eraActual = sesiones.cerrar(u.usuarioId(), idOpaco, idActual);
        auditoria.registrarDe(u, Acciones.SESION_CERRADA, OBJ_CUENTA, u.usuarioId(), Map.of("actual", eraActual));
        return eraActual;
    }

    static String actor(Credencial c) {
        return c.proveedor() ? AuditoriaService.ACTOR_PROVEEDOR : AuditoriaService.ACTOR_MIEMBRO;
    }

    private static ApiException bloqueado(long segundos) {
        long minutos = Math.max(1, (segundos + 59) / 60);
        return ApiException.demasiadasSolicitudes("INTENTOS_EXCEDIDOS",
                "Demasiados intentos fallidos. Intente de nuevo en " + minutos + " min.", segundos);
    }

}
