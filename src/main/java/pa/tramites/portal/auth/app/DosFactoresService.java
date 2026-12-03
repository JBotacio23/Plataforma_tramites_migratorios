package pa.tramites.portal.auth.app;

import java.util.Objects;
import java.util.Arrays;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.auth.app.AuthRepositorio.Credencial;
import pa.tramites.portal.auth.dominio.PendienteDosFactores;
import pa.tramites.portal.auth.dominio.Totp;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Cifrado;
import pa.tramites.portal.comun.CriptoUtil;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * HU-165 / HU-166: segundo factor TOTP OBLIGATORIO. Los fallos de codigo cuentan para el mismo bloqueo temporal que
 * la clave, y el acceso solo se registra como exitoso cuando se supera el segundo factor.
 * No es transaccional a proposito: los intentos fallidos deben persistir aunque se lance la excepcion.
 */
@Service
public class DosFactoresService {

    public static final String EMISOR = "Trámites Migratorios";
    private static final int CODIGOS_RECUPERACION = 10;
    private static final int LARGO_CODIGO = 10;
    private static final String OBJ_CUENTA = "CUENTA";
    private static final String OBJ_MIEMBRO = "MIEMBRO";
    private static final String D_MOTIVO = "motivo";
    private static final String D_EVIDENCIA = "evidencia";
    /** Sin caracteres ambiguos (0/O, 1/I/L). */
    private static final String ALFABETO = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    /** Datos para registrar la cuenta en la app autenticadora. */
    public record Enrolamiento(String secreto, String uri, byte[] secretoCifrado) {
        @Override
        public boolean equals(Object otro) {
            return otro instanceof Enrolamiento e && Objects.equals(secreto, e.secreto) && Objects.equals(uri, e.uri)
                    && Arrays.equals(secretoCifrado, e.secretoCifrado);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(secreto, uri) + Arrays.hashCode(secretoCifrado);
        }

        @Override
        public String toString() {
            return "Enrolamiento[***]";
        }
    }

    /** Sesion lista para abrirse y, al activar, los codigos de recuperacion (se entregan una sola vez). */
    public record Acceso(UsuarioSesion usuario, List<String> codigos, int codigosRestantes) {
        @Override
        public String toString() {
            return "Acceso[***]";
        }
    }

    private final DosFactoresRepositorio repo;
    private final AuthRepositorio cuentas;
    private final AuthService auth;
    private final Cifrado cifrado;
    private final EjecutorTenant ejecutor;
    private final AuditoriaService auditoria;
    private final PasswordEncoder encoder;
    private final SesionesService sesiones;
    private final MiembroRepositorio miembros;
    private final Clock reloj;
    private final SecureRandom rng = new SecureRandom();

    public DosFactoresService(DosFactoresRepositorio repo, AuthRepositorio cuentas, AuthService auth, Cifrado cifrado,
                              EjecutorTenant ejecutor, AuditoriaService auditoria, PasswordEncoder encoder,
                              SesionesService sesiones, MiembroRepositorio miembros, Clock reloj) {
        this.repo = repo;
        this.cuentas = cuentas;
        this.auth = auth;
        this.cifrado = cifrado;
        this.ejecutor = ejecutor;
        this.auditoria = auditoria;
        this.encoder = encoder;
        this.sesiones = sesiones;
        this.miembros = miembros;
        this.reloj = reloj;
    }

    // ===== Antes de la sesion =====

    /** AUT-09: propone un secreto. No activa nada. */
    public Enrolamiento enrolar(PendienteDosFactores p) {
        Credencial c = revalidar(p, true);
        return enrolamientoNuevo(c.email());
    }

    /** AUT-10: verifica el primer codigo, activa el factor y entrega los codigos de recuperacion. */
    public Acceso activar(PendienteDosFactores p, String codigo) {
        Credencial c = revalidar(p, true);
        exigirEnrolamiento(p.secretoCifrado());
        auth.exigirSinBloqueo(c.email());
        long paso = pasoDe(p.secretoCifrado(), codigo).orElseThrow(() -> fallo(c));
        List<String> codigos = codigosNuevos();
        enContexto(c, () -> {
            repo.activar(c.proveedor(), c.usuarioId(), p.secretoCifrado(), paso);
            repo.reemplazarCodigos(c.proveedor(), c.usuarioId(), huellas(codigos));
            auditoria.registrar(c.bufeteId(), AuthService.actor(c), c.usuarioId(), Acciones.MFA_ACTIVADO, OBJ_CUENTA,
                    c.usuarioId(), Map.of());
            return null;
        });
        auth.registrarExito(c);
        return new Acceso(AuthService.sesionDe(c), codigos, codigos.size());
    }

    /** Segundo paso del login con el codigo de la app. */
    public Acceso verificar(PendienteDosFactores p, String codigo) {
        Credencial c = revalidar(p, false);
        auth.exigirSinBloqueo(c.email());
        if (!consumirTotp(c, codigo)) {
            throw fallo(c);
        }
        auth.registrarExito(c);
        return new Acceso(AuthService.sesionDe(c), List.of(), -1);
    }

    /** AUT-11: entra con un codigo de recuperacion, que queda invalidado. */
    public Acceso recuperar(PendienteDosFactores p, String codigo) {
        Credencial c = revalidar(p, false);
        auth.exigirSinBloqueo(c.email());
        byte[] huella = huella(codigo);
        int restantes = enContexto(c, () -> {
            if (!repo.consumirCodigo(c.proveedor(), c.usuarioId(), huella)) {
                return -1;
            }
            int quedan = repo.codigosDisponibles(c.proveedor(), c.usuarioId());
            auditoria.registrar(c.bufeteId(), AuthService.actor(c), c.usuarioId(),
                    Acciones.MFA_CODIGO_RECUPERACION_USADO, OBJ_CUENTA, c.usuarioId(), Map.of("restantes", quedan));
            return quedan;
        });
        if (restantes < 0) {
            throw fallo(c);
        }
        auth.registrarExito(c);
        return new Acceso(AuthService.sesionDe(c), List.of(), restantes);
    }

    // ===== Con sesion =====

    /** AUT-12: codigos nuevos; los anteriores dejan de servir. Exige clave y codigo actual. */
    public List<String> regenerarCodigos(UsuarioSesion u, String clave, String codigo) {
        Credencial c = reautenticar(u, clave, codigo);
        List<String> codigos = codigosNuevos();
        enContexto(c, () -> {
            repo.reemplazarCodigos(c.proveedor(), c.usuarioId(), huellas(codigos));
            auditoria.registrarDe(u, Acciones.MFA_CODIGOS_REGENERADOS, OBJ_CUENTA, u.usuarioId(), Map.of());
            return null;
        });
        return codigos;
    }

    /** AUT-17 (paso 1): propone el secreto del dispositivo nuevo; el actual sigue vigente. */
    public Enrolamiento prepararCambioDispositivo(UsuarioSesion u, String clave, String codigo) {
        Credencial c = reautenticar(u, clave, codigo);
        return enrolamientoNuevo(c.email());
    }

    /** AUT-17 (paso 2): verifica el codigo del dispositivo nuevo, sustituye el factor y cierra las demas sesiones. */
    public List<String> confirmarCambioDispositivo(UsuarioSesion u, byte[] secretoCifrado, String codigo,
                                                   String sesionActual) {
        Credencial c = credencialDe(u);
        exigirEnrolamiento(secretoCifrado);
        auth.exigirSinBloqueo(c.email());
        long paso = pasoDe(secretoCifrado, codigo).orElseThrow(() -> fallo(c));
        List<String> codigos = codigosNuevos();
        enContexto(c, () -> {
            repo.activar(c.proveedor(), c.usuarioId(), secretoCifrado, paso);
            repo.reemplazarCodigos(c.proveedor(), c.usuarioId(), huellas(codigos));
            auditoria.registrarDe(u, Acciones.MFA_DISPOSITIVO_CAMBIADO, OBJ_CUENTA, u.usuarioId(), Map.of());
            return null;
        });
        sesiones.invalidarDe(u.usuarioId(), sesionActual);
        return codigos;
    }

    // ===== Restablecimiento controlado (AUT-13) =====

    /** El administrador restablece a OTRO integrante de su bufete tras validar su identidad. */
    public void restablecerMiembro(UsuarioSesion admin, UUID miembroId, String motivo, String evidencia) {
        if (miembroId.equals(admin.usuarioId())) {
            throw ApiException.conflicto("AUTORRESTABLECIMIENTO_PROHIBIDO",
                    "No puede restablecer su propio segundo factor: use un código de recuperación.");
        }
        ejecutor.enBufete(admin.bufeteId(), admin.usuarioId(), () -> {
            if (miembros.buscar(admin.bufeteId(), miembroId).isEmpty()) {
                throw ApiException.noEncontrado();
            }
            repo.restablecer(false, miembroId);
            auditoria.registrarDe(admin, Acciones.MFA_RESTABLECIDO, OBJ_MIEMBRO, miembroId,
                    Map.of(D_MOTIVO, motivo, D_EVIDENCIA, evidencia));
            return null;
        });
        sesiones.invalidarDe(miembroId, null);
    }

    /** El proveedor restablece al ADMINISTRADOR de un bufete (p. ej. si es el unico y perdio el acceso). */
    public void restablecerPorProveedor(UsuarioSesion proveedor, String email, String motivo, String evidencia) {
        Credencial c = cuentas.buscarCredencial(AuthService.normalizarEmail(email))
                .filter(x -> !x.proveedor() && x.roles().contains(Rol.ADMINISTRADOR))
                .orElseThrow(ApiException::noEncontrado);
        ejecutor.comoProveedorEnBufete(proveedor.usuarioId(), c.bufeteId(), () -> {
            repo.restablecer(false, c.usuarioId());
            auditoria.registrar(c.bufeteId(), AuditoriaService.ACTOR_PROVEEDOR, proveedor.usuarioId(),
                    Acciones.MFA_RESTABLECIDO, OBJ_MIEMBRO, c.usuarioId(),
                    Map.of(D_MOTIVO, motivo, D_EVIDENCIA, evidencia));
            return null;
        });
        sesiones.invalidarDe(c.usuarioId(), null);
    }

    // ===== Internos =====

    /** El estado pendiente solo vale si la cuenta sigue igual: activa, misma clave y mismo estado del factor. */
    private Credencial revalidar(PendienteDosFactores p, boolean paraEnrolar) {
        if (p == null || reloj.instant().getEpochSecond() > p.expiraEnEpochSegundos()) {
            throw pendienteInvalido();
        }
        Credencial c = cuentas.buscarCredencial(p.usuario().email())
                .filter(x -> x.usuarioId().equals(p.usuario().usuarioId()) && x.activo() && x.bufeteActivo())
                .filter(x -> MessageDigest.isEqual(CriptoUtil.sha256(x.passwordHash()), p.huellaClave()))
                .orElseThrow(DosFactoresService::pendienteInvalido);
        if (p.enrolar() != paraEnrolar || c.mfaActivo() == paraEnrolar) {
            throw pendienteInvalido();
        }
        return c;
    }

    private Credencial credencialDe(UsuarioSesion u) {
        return cuentas.buscarCredencial(u.email()).filter(x -> x.usuarioId().equals(u.usuarioId()))
                .orElseThrow(() -> ApiException.noAutenticado("Su sesión no es válida."));
    }

    private Credencial reautenticar(UsuarioSesion u, String clave, String codigo) {
        Credencial c = credencialDe(u);
        auth.exigirSinBloqueo(c.email());
        if (!encoder.matches(clave, c.passwordHash()) || !consumirTotp(c, codigo)) {
            throw fallo(c);
        }
        return c;
    }

    private boolean consumirTotp(Credencial c, String codigo) {
        return enContexto(c, () -> {
            var estado = repo.estado(c.proveedor(), c.usuarioId())
                    .filter(e -> e.activo() && e.secretoCifrado() != null);
            if (estado.isEmpty()) {
                return false;
            }
            OptionalLong paso = pasoDe(estado.get().secretoCifrado(), codigo);
            return paso.isPresent() && repo.consumirPaso(c.proveedor(), c.usuarioId(), paso.getAsLong());
        });
    }

    private OptionalLong pasoDe(byte[] secretoCifrado, String codigo) {
        return Totp.pasoValido(cifrado.descifrar(secretoCifrado), codigo, reloj.instant());
    }

    private static void exigirEnrolamiento(byte[] secretoCifrado) {
        if (secretoCifrado == null) {
            throw ApiException.conflicto("SIN_ENROLAMIENTO", "Primero genere el código QR.");
        }
    }

    private Enrolamiento enrolamientoNuevo(String email) {
        String secreto = Totp.secretoNuevo();
        return new Enrolamiento(secreto, Totp.uri(EMISOR, email, secreto), cifrado.cifrar(secreto));
    }

    /** Registra el fallo (puede lanzar 429 si alcanza el maximo) y devuelve el error a lanzar. */
    private ApiException fallo(Credencial c) {
        auth.registrarFallo(c, Acciones.MFA_FALLIDO);
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CODIGO_INCORRECTO",
                "El código no es correcto o ya se usó.");
    }

    private static ApiException pendienteInvalido() {
        return ApiException.noAutenticado("La verificación caducó. Inicie sesión de nuevo.");
    }

    private <T> T enContexto(Credencial c, Supplier<T> trabajo) {
        return c.proveedor() ? ejecutor.comoProveedor(c.usuarioId(), trabajo)
                : ejecutor.enBufete(c.bufeteId(), c.usuarioId(), trabajo);
    }

    private List<String> codigosNuevos() {
        List<String> codigos = new ArrayList<>(CODIGOS_RECUPERACION);
        for (int n = 0; n < CODIGOS_RECUPERACION; n++) {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < LARGO_CODIGO; i++) {
                if (i == LARGO_CODIGO / 2) {
                    s.append('-');
                }
                s.append(ALFABETO.charAt(rng.nextInt(ALFABETO.length())));
            }
            codigos.add(s.toString());
        }
        return codigos;
    }

    private static List<byte[]> huellas(List<String> codigos) {
        return codigos.stream().map(DosFactoresService::huella).toList();
    }

    /** Huella insensible a mayusculas, espacios y guiones (codigos aleatorios de alta entropia). */
    private static byte[] huella(String codigo) {
        String normal = codigo == null ? "" : codigo.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        return CriptoUtil.sha256(normal);
    }
}
