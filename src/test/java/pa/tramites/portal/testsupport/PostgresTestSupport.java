package pa.tramites.portal.testsupport;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * PostgreSQL 16 real (Testcontainers) compartido por toda la suite, con los MISMOS scripts de roles que el
 * Compose (docker/postgres). Aplica las migraciones Flyway como tm_owner y expone un DataSource como tm_app.
 * Contrasenias aleatorias por ejecucion: nada de esto es un secreto del proyecto.
 */
public final class PostgresTestSupport {

    public static final String BD = "tramites";
    public static final String OWNER = "tm_owner";
    public static final String APP = "tm_app";

    private static final String PASSWORD_SUPER = UUID.randomUUID().toString();
    private static final String PASSWORD_OWNER = UUID.randomUUID().toString();
    private static final String PASSWORD_APP = UUID.randomUUID().toString();

    private static final PostgreSQLContainer<?> POSTGRES = crearContenedor();
    private static DataSource dsApp;
    private static DataSource dsOwner;

    static {
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), OWNER, PASSWORD_OWNER)
                .locations("classpath:db/migration")
                .placeholders(java.util.Map.of("app_role", APP))
                .validateOnMigrate(true)
                .baselineOnMigrate(false)
                .outOfOrder(false)
                .load()
                .migrate();
    }

    private PostgresTestSupport() { }

    @SuppressWarnings("resource") // el contenedor vive durante toda la JVM de pruebas; Ryuk lo limpia
    private static PostgreSQLContainer<?> crearContenedor() {
        Path roles = Path.of("docker", "postgres", "00-roles.sh").toAbsolutePath();
        Path comprobar = Path.of("docker", "postgres", "01-comprobar-rls.sql").toAbsolutePath();
        return new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
                .withDatabaseName(BD)
                .withUsername("postgres")
                .withPassword(PASSWORD_SUPER)
                .withEnv("POSTGRES_OWNER_USER", OWNER)
                .withEnv("POSTGRES_OWNER_PASSWORD", PASSWORD_OWNER)
                .withEnv("POSTGRES_APP_USER", APP)
                .withEnv("POSTGRES_APP_PASSWORD", PASSWORD_APP)
                .withCopyFileToContainer(MountableFile.forHostPath(roles, 0755),
                        "/docker-entrypoint-initdb.d/00-roles.sh")
                .withCopyFileToContainer(MountableFile.forHostPath(comprobar, 0644),
                        "/docker-entrypoint-initdb.d/01-comprobar-rls.sql");
    }

    public static String jdbcUrl() {
        return POSTGRES.getJdbcUrl();
    }

    /** DataSource como tm_app (el rol de la aplicacion; RLS le aplica). */
    public static synchronized DataSource dataSourceApp() {
        if (dsApp == null) {
            dsApp = pool(APP, PASSWORD_APP, "test-app");
        }
        return dsApp;
    }

    /** DataSource como tm_owner (solo para preparar/limpiar fixtures de prueba). */
    public static synchronized DataSource dataSourceOwner() {
        if (dsOwner == null) {
            dsOwner = pool(OWNER, PASSWORD_OWNER, "test-owner");
        }
        return dsOwner;
    }

    private static DataSource pool(String usuario, String password, String nombre) {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(POSTGRES.getJdbcUrl());
        cfg.setUsername(usuario);
        cfg.setPassword(password);
        cfg.setMaximumPoolSize(4);
        cfg.setPoolName(nombre);
        return new HikariDataSource(cfg);
    }

    /** Propiedades para @SpringBootTest: datasource = tm_app, Flyway = tm_owner. */
    public static void registrar(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP);
        registry.add("spring.datasource.password", () -> PASSWORD_APP);
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", () -> OWNER);
        registry.add("spring.flyway.password", () -> PASSWORD_OWNER);
        // Clave AES-256 aleatoria por ejecucion (no es un secreto del proyecto).
        registry.add("app.crypto-key", () -> java.util.Base64.getEncoder().encodeToString(
                aleatorio32()));
    }

    private static byte[] aleatorio32() {
        byte[] b = new byte[32];
        new java.security.SecureRandom().nextBytes(b);
        return b;
    }
}
