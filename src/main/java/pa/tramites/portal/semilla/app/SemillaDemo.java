package pa.tramites.portal.semilla.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.bufete.app.BufeteRepositorio;
import pa.tramites.portal.bufete.dominio.ModoBufete;
import pa.tramites.portal.bufete.dominio.TipoOrganizacion;
import pa.tramites.portal.comun.CriptoUtil;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.notificaciones.app.AlertaPlazoService;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.seguridad.Rol;

/**
 * Semilla de demostracion (perfiles {@code demo}/{@code qa}), idempotente por clave natural (correo / razon social).
 * Las contrasenas se GENERAN (CSPRNG, 20 caracteres) o se toman de {@code SEED_PASSWORD_<ROL>}; se escriben SOLO en
 * {@code secrets/credenciales-semilla.local.txt} (git-ignored). Los logs imprimen la ruta, nunca los valores.
 */
@Component
@ConditionalOnProperty(prefix = "app.semilla", name = "habilitada", havingValue = "true")
public class SemillaDemo implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(SemillaDemo.class);
    private static final String DOMINIO = "demo.invalid";
    private static final String BUFETE_PRINCIPAL = "Bufete Demo Istmo";
    private static final String BUFETE_AJENO = "Bufete Demo Cruz";

    /** Definicion de un usuario sembrado. {@code clave} es el sufijo de SEED_PASSWORD_*. */
    record UsuarioDef(String clave, String local, String nombre, Set<Rol> roles) { }

    private static final List<UsuarioDef> USUARIOS = List.of(
            new UsuarioDef("ADMIN", "admin", "Administración Demo", Set.of(Rol.ADMINISTRADOR)),
            new UsuarioDef("ABOGADO1", "abogado1", "Abogado Uno Demo", Set.of(Rol.ABOGADO)),
            new UsuarioDef("ABOGADO2", "abogado2", "Abogado Dos Demo", Set.of(Rol.ABOGADO)),
            new UsuarioDef("REVISOR", "abogado3", "Abogado Tres (Revisor) Demo", Set.of(Rol.ABOGADO, Rol.REVISOR)),
            new UsuarioDef("ASISTENTE", "asistente1", "Asistente Uno Demo", Set.of(Rol.ASISTENTE)),
            new UsuarioDef("AUDITOR", "auditor1", "Auditor Uno Demo", Set.of(Rol.AUDITOR)));

    /** Practica individual (Sprint 6): el abogado independiente y el colega que invita para revisar (D05). */
    private static final String PRACTICA_INDIVIDUAL = "Práctica Individual Demo";
    private static final String DOMINIO_INDIVIDUAL = "individual." + DOMINIO;
    private static final List<UsuarioDef> USUARIOS_INDIVIDUAL = List.of(
            new UsuarioDef("INDEPENDIENTE", "independiente1", "Abogada Independiente Demo",
                    Set.of(Rol.ADMINISTRADOR, Rol.ABOGADO)),
            new UsuarioDef("REVISOR_INVITADO", "revisor.invitado", "Revisor Invitado Demo",
                    Set.of(Rol.ABOGADO, Rol.REVISOR)));

    private final EjecutorTenant ejecutor;
    private final BufeteRepositorio bufetes;
    private final MiembroRepositorio miembros;
    private final SemillaRepositorio semilla;
    private final PasswordEncoder encoder;
    private final AuditoriaService auditoria;
    private final AppProperties props;
    private final Environment entorno;
    private final SemillaCartera cartera;
    private final AlertaPlazoService alertas;
    private final SemillaDocumentos documentos;
    private final SemillaRevision piloto;

    public SemillaDemo(EjecutorTenant ejecutor, BufeteRepositorio bufetes, MiembroRepositorio miembros,
                       SemillaRepositorio semilla, PasswordEncoder encoder, AuditoriaService auditoria,
                       AppProperties props, Environment entorno, SemillaCartera cartera, AlertaPlazoService alertas,
                       SemillaDocumentos documentos, SemillaRevision piloto) {
        this.cartera = cartera;
        this.documentos = documentos;
        this.piloto = piloto;
        this.alertas = alertas;
        this.ejecutor = ejecutor;
        this.bufetes = bufetes;
        this.miembros = miembros;
        this.semilla = semilla;
        this.encoder = encoder;
        this.auditoria = auditoria;
        this.props = props;
        this.entorno = entorno;
    }

    @Override
    public void run(ApplicationArguments args) {
        ejecutar();
    }

    /** Siembra datos faltantes; devuelve las lineas de credenciales NUEVAS escritas en el archivo. */
    public List<String> ejecutar() {
        List<String> nuevas = new ArrayList<>();
        UUID proveedorId = ejecutor.comoProveedor(UUID.randomUUID(), () -> sembrarProveedor(nuevas));
        UUID principal = sembrarBufete(proveedorId, BUFETE_PRINCIPAL, DOMINIO, TipoOrganizacion.FIRMA, USUARIOS,
                true, nuevas);
        cartera.sembrar(principal, DOMINIO, true);
        documentos.sembrar(principal, DOMINIO);
        piloto.sembrar(principal, DOMINIO);
        if (props.semilla().bufetes() >= 2) {
            UUID ajeno = sembrarBufete(proveedorId, BUFETE_AJENO, "cruz." + DOMINIO, TipoOrganizacion.FIRMA, USUARIOS,
                    false, nuevas);
            cartera.sembrar(ajeno, "cruz." + DOMINIO, false);
        }
        UUID individual = sembrarBufete(proveedorId, PRACTICA_INDIVIDUAL, DOMINIO_INDIVIDUAL,
                TipoOrganizacion.INDIVIDUAL, USUARIOS_INDIVIDUAL, true, nuevas);
        cartera.sembrarPracticaIndividual(individual, DOMINIO_INDIVIDUAL);
        escribirCredenciales(nuevas);
        alertas.generarTodos();
        return nuevas;
    }

    private UUID sembrarProveedor(List<String> nuevas) {
        String email = "proveedor1@" + DOMINIO;
        return semilla.buscarProveedor(email).orElseGet(() -> {
            UUID id = UUID.randomUUID();
            String clave = claveDe("PROVEEDOR", true);
            semilla.insertarProveedor(id, email, "Proveedor Demo", encoder.encode(clave));
            nuevas.add(linea("(proveedor)", "PROVEEDOR", email, clave));
            return id;
        });
    }

    private UUID sembrarBufete(UUID proveedorId, String razonSocial, String dominio, TipoOrganizacion tipo,
                               List<UsuarioDef> usuarios, boolean usarEntorno, List<String> nuevas) {
        UUID bufeteId = ejecutor.comoProveedor(proveedorId, () -> bufetes.buscarPorRazonSocial(razonSocial)
                .orElseGet(() -> bufetes.crear(razonSocial, "Contacto " + razonSocial, "contacto@" + dominio,
                        "+507 000-0000", ModoBufete.DEMOSTRACION, tipo)));
        for (UsuarioDef def : usuarios) {
            String email = def.local() + "@" + dominio;
            ejecutor.enBufete(bufeteId, null, () -> {
                if (miembros.existeEmail(bufeteId, email)) {
                    return null;
                }
                UUID id = UUID.randomUUID();
                String clave = claveDe(def.clave(), usarEntorno);
                miembros.insertar(id, bufeteId, email, def.nombre(), encoder.encode(clave));
                miembros.insertarRoles(bufeteId, id, def.roles());
                if (def.roles().contains(Rol.ABOGADO)) {
                    // Idoneidad de demostracion con fuente ficticia; la real se acredita por su fuente.
                    miembros.actualizarIdoneidad(bufeteId, id, "DEMO-IDONEIDAD-" + def.local(),
                            LocalDate.now().plusYears(1));
                }
                miembros.exigirRestriccionesInmediatas();
                auditoria.registrar(bufeteId, AuditoriaService.ACTOR_SISTEMA, null, Acciones.MIEMBRO_CREADO, "MIEMBRO",
                        id, Map.of("origen", "semilla", "roles", def.roles().stream().map(Enum::name).sorted().toList()));
                nuevas.add(linea(razonSocial, String.join("+", def.roles().stream().map(Enum::name).sorted().toList()),
                        email, clave));
                return null;
            });
        }
        return bufeteId;
    }

    private String claveDe(String clave, boolean usarEntorno) {
        String configurada = usarEntorno ? entorno.getProperty("SEED_PASSWORD_" + clave) : null;
        return configurada == null || configurada.isBlank() ? CriptoUtil.claveAleatoria(20) : configurada;
    }

    private static String linea(String bufete, String rol, String correo, String clave) {
        return bufete + " | " + rol + " | " + correo + " | " + clave;
    }

    private void escribirCredenciales(List<String> nuevas) {
        if (nuevas.isEmpty()) {
            LOG.info("Semilla de demostración: sin cambios (ya estaba sembrada).");
            return;
        }
        Path ruta = Path.of(props.semilla().rutaCredenciales());
        try {
            if (ruta.getParent() != null) {
                Files.createDirectories(ruta.getParent());
            }
            boolean nuevo = Files.notExists(ruta);
            StringBuilder texto = new StringBuilder();
            if (nuevo) {
                texto.append("# Credenciales de la semilla de demostracion (archivo local, git-ignored).\n")
                        .append("# bufete | rol | correo | clave\n");
            }
            texto.append("# Generado ").append(OffsetDateTime.now()).append('\n');
            nuevas.forEach(l -> texto.append(l).append('\n'));
            Files.writeString(ruta, texto, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            try {
                Files.setPosixFilePermissions(ruta, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException | IOException e) {
                LOG.debug("Permisos POSIX no aplicables en este sistema de archivos");
            }
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo escribir el archivo de credenciales de la semilla", e);
        }
        LOG.info("Semilla de demostración: {} cuentas nuevas. Credenciales guardadas en {}", nuevas.size(),
                ruta.toAbsolutePath());
    }
}
