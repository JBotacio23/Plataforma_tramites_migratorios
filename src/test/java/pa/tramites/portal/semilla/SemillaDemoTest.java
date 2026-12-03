package pa.tramites.portal.semilla;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pa.tramites.portal.semilla.app.SemillaDemo;
import pa.tramites.portal.testsupport.ApiClient;
import pa.tramites.portal.testsupport.ApiClient.Resp;
import pa.tramites.portal.testsupport.Escenario;
import pa.tramites.portal.testsupport.PostgresTestSupport;

/**
 * Semilla de demostracion (perfil demo/qa): 2 bufetes, usuarios por rol y proveedor; contrasenas generadas y escritas
 * SOLO en el archivo de credenciales (git-ignored); idempotente; las cuentas sembradas funcionan.
 */
@Tag("HU-110")
@Tag("HU-116")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.semilla.habilitada=true", "app.semilla.bufetes=2"})
@ActiveProfiles("test")
class SemillaDemoTest {

    private static final Path RUTA = rutaTemporal();

    private static Path rutaTemporal() {
        try {
            return Files.createTempDirectory("semilla-test").resolve("credenciales-semilla.local.txt");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registry) {
        PostgresTestSupport.registrar(registry);
        registry.add("app.semilla.ruta-credenciales", RUTA::toString);
    }

    @org.junit.jupiter.api.AfterAll
    static void restaurarConectores() {
        pa.tramites.portal.testsupport.Recorrido.restaurarConectores();
    }

    @org.springframework.boot.test.web.server.LocalServerPort
    int puerto;

    @Autowired
    SemillaDemo semilla;

    @Test
    void siembraBufetesYUsuariosPorRolConClavesSoloEnElArchivoLocal() throws IOException {
        List<String> lineas = Files.readAllLines(RUTA, StandardCharsets.UTF_8);
        List<String> datos = lineas.stream().filter(l -> !l.startsWith("#") && !l.isBlank()).toList();
        // proveedor1 + 6 usuarios x 2 bufetes + 2 de la practica individual (Sprint 6)
        assertThat(datos).hasSize(15);
        assertThat(datos).anyMatch(l -> l.contains("independiente1@individual.demo.invalid") && l.contains("ABOGADO+ADMINISTRADOR"));
        assertThat(datos).anyMatch(l -> l.contains("revisor.invitado@individual.demo.invalid") && l.contains("ABOGADO+REVISOR"));
        assertThat(datos).anyMatch(l -> l.contains("admin@demo.invalid") && l.contains("ADMINISTRADOR"));
        assertThat(datos).anyMatch(l -> l.contains("abogado3@demo.invalid") && l.contains("ABOGADO+REVISOR"));
        assertThat(datos).anyMatch(l -> l.contains("asistente1@demo.invalid") && l.contains("ASISTENTE"));
        assertThat(datos).anyMatch(l -> l.contains("auditor1@demo.invalid") && l.contains("AUDITOR"));
        assertThat(datos).anyMatch(l -> l.contains("proveedor1@demo.invalid") && l.contains("PROVEEDOR"));
        assertThat(datos).anyMatch(l -> l.contains("Bufete Demo Cruz") && l.contains("admin@cruz.demo.invalid"));

        // Claves generadas: 20 caracteres, nunca guardadas en BD en claro.
        for (String l : datos) {
            String[] partes = l.split(" \\| ");
            assertThat(partes[3]).hasSize(20);
            assertThat(Escenario.contar("select count(*) from portal.miembro where password_hash = ?", partes[3])).isZero();
        }
        assertThat(Escenario.contar("select count(*) from portal.miembro where email like '%@demo.invalid' "
                + "and password_hash like '$argon2id$%'")).isEqualTo(6);
        assertThat(Escenario.contar("select count(*) from portal.bufete where razon_social like 'Bufete Demo%' and modo = 'DEMOSTRACION'"))
                .isEqualTo(2);
    }

    @Test
    void lasCuentasSembradasIniciaSesionYVenSoloSuBufete() throws IOException {
        List<String> datos = Files.readAllLines(RUTA, StandardCharsets.UTF_8).stream()
                .filter(l -> !l.startsWith("#") && !l.isBlank()).toList();
        String admin = datos.stream().filter(l -> l.contains("| admin@demo.invalid |")).findFirst().orElseThrow();
        String adminCruz = datos.stream().filter(l -> l.contains("| admin@cruz.demo.invalid |")).findFirst().orElseThrow();
        String proveedor = datos.stream().filter(l -> l.contains("| proveedor1@demo.invalid |")).findFirst().orElseThrow();

        ApiClient api = new ApiClient(puerto);
        Resp login = api.login(campo(admin, 2), campo(admin, 3));
        assertThat(login.status()).as(login.body()).isEqualTo(200);
        assertThat(login.json().at("/sesion/bufete/razonSocial").asText()).isEqualTo("Bufete Demo Istmo");
        assertThat(api.get("/api/v1/equipo/miembros").json().path("total").asInt()).isEqualTo(6);

        ApiClient cruz = new ApiClient(puerto);
        assertThat(cruz.login(campo(adminCruz, 2), campo(adminCruz, 3)).json().at("/sesion/bufete/razonSocial").asText())
                .isEqualTo("Bufete Demo Cruz");
        assertThat(cruz.get("/api/v1/equipo/miembros").body()).doesNotContain("@demo.invalid");

        ApiClient prov = new ApiClient(puerto);
        assertThat(prov.login(campo(proveedor, 2), campo(proveedor, 3)).status()).isEqualTo(200);
        assertThat(prov.get("/api/v1/proveedor/bufetes").body()).contains("Bufete Demo Istmo").contains("Bufete Demo Cruz");
    }

    @Test
    void esIdempotenteYNoRegeneraNiSobrescribeClaves() throws IOException {
        String antes = Files.readString(RUTA, StandardCharsets.UTF_8);
        long miembros = Escenario.contar("select count(*) from portal.miembro where email like '%demo.invalid'");
        List<String> nuevas = semilla.ejecutar();
        assertThat(nuevas).isEmpty();
        assertThat(Files.readString(RUTA, StandardCharsets.UTF_8)).isEqualTo(antes);
        assertThat(Escenario.contar("select count(*) from portal.miembro where email like '%demo.invalid'")).isEqualTo(miembros);
        assertThat(Escenario.contar("select count(*) from portal.bufete where razon_social = 'Bufete Demo Istmo'")).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.proveedor_usuario where email = 'proveedor1@demo.invalid'")).isEqualTo(1);
    }

    @Test
    void elCodigoFuenteNoVersionaCredenciales() throws IOException {
        // R-02: ningun archivo versionado contiene claves de la semilla; el archivo de credenciales esta ignorado.
        String gitignore = Files.readString(Path.of(".gitignore"), StandardCharsets.UTF_8);
        assertThat(gitignore).contains("secrets/*");
        assertThat(Files.readString(Path.of("src", "main", "java", "pa", "tramites", "portal", "semilla", "app", "SemillaDemo.java"),
                StandardCharsets.UTF_8)).doesNotContain("password =").doesNotContain("clave = \"");
    }

    private static String campo(String linea, int i) {
        return linea.split(" \\| ")[i].trim();
    }

    private static final String ISTMO = "(select bufete_id from portal.bufete where razon_social = 'Bufete Demo Istmo')";
    private static final String CRUZ = "(select bufete_id from portal.bufete where razon_social = 'Bufete Demo Cruz')";
    private static final String HOY = "(now() at time zone 'America/Panama')::date";

    @Test
    void siembraCarteraYExpedientesCoherentesParaQueElPortalSeVeaVivo() {
        // 12 clientes de cartera + 9 del recorrido piloto Matrimonio (pasaporte DEMO-); 1 archivado; varios sin RUEX.
        assertThat(Escenario.contar("select count(*) from portal.cliente where bufete_id = " + ISTMO)).isEqualTo(21);
        assertThat(Escenario.contar("select count(*) from portal.cliente where bufete_id = " + ISTMO
                + " and pasaporte not like 'DEMO-%'")).isZero();
        assertThat(Escenario.contar("select count(*) from portal.cliente where bufete_id = " + ISTMO + " and ruex is null"))
                .isGreaterThanOrEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.cliente where bufete_id = " + ISTMO + " and estado = 'ARCHIVADO'"))
                .isEqualTo(1);
        assertThat(Escenario.contar("select count(distinct abogado_titular_id) from portal.cliente where bufete_id = " + ISTMO))
                .isEqualTo(2);
        // Delegaciones: una vigente de todo el cliente, una revocada y una por caso.
        assertThat(Escenario.contar("select count(*) from portal.delegacion where bufete_id = " + ISTMO
                + " and revocada_en is null and expediente_id is null")).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.delegacion where bufete_id = " + ISTMO
                + " and revocada_en is not null")).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.delegacion where bufete_id = " + ISTMO
                + " and revocada_en is null and expediente_id is not null")).isEqualTo(1);
        // Expedientes: cada fase y cada seguimiento, uno con plazo proximo y uno vencido; todos de demostracion.
        assertThat(Escenario.contar("select count(*) from portal.expediente where bufete_id = " + ISTMO)).isEqualTo(23);
        assertThat(Escenario.contar("select count(distinct fase) from portal.expediente where bufete_id = " + ISTMO)).isEqualTo(4);
        assertThat(Escenario.contar("select count(distinct seguimiento) from portal.expediente where bufete_id = " + ISTMO))
                .isEqualTo(6);
        assertThat(Escenario.contar("select count(*) from portal.expediente where bufete_id = " + ISTMO
                + " and vence_en < " + HOY + " and cerrado_en is null")).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.expediente where bufete_id = " + ISTMO
                + " and vence_en between " + HOY + " and " + HOY + " + 7")).isEqualTo(2);
        assertThat(Escenario.contar("select count(*) from portal.expediente where bufete_id = " + ISTMO
                + " and not es_demostracion")).isZero();
        assertThat(Escenario.contar("select count(*) from portal.expediente e join catalogo.modalidad m using (modalidad_id) "
                + "where e.bufete_id = " + ISTMO + " and m.alcance = 'AMPLIACION'")).as("ampliaciones no creables").isZero();
        assertThat(Escenario.contar("select count(*) from portal.expediente_version where bufete_id = " + ISTMO
                + " and estado = 'SUPERADA'")).as("subsanacion conserva su origen").isEqualTo(2);
        assertThat(Escenario.contar("select count(*) from portal.expediente_version where bufete_id = " + ISTMO
                + " and origen_version_id is not null")).as("M04 (observada) y M08 (SNM pide subsanar) + la de cartera").isEqualTo(3);
        // El bufete ajeno (solo qa) tiene una cartera minima para pruebas de acceso cruzado.
        assertThat(Escenario.contar("select count(*) from portal.cliente where bufete_id = " + CRUZ)).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.expediente where bufete_id = " + CRUZ)).isEqualTo(1);
        // La alerta de plazo ya corrio al sembrar (plazo proximo -> aviso al responsable).
        assertThat(Escenario.contar("select count(*) from portal.notificacion where bufete_id = " + ISTMO
                + " and tipo = 'PLAZO_CERCANO'")).isGreaterThanOrEqualTo(2);
    }

    @Test
    void cadaRolDeLaSemillaVeLaCarteraQueLeCorresponde() throws IOException {
        List<String> datos = Files.readAllLines(RUTA, StandardCharsets.UTF_8).stream()
                .filter(l -> !l.startsWith("#") && !l.isBlank()).toList();
        java.util.function.Function<String, ApiClient> entrar = correo -> {
            String linea = datos.stream().filter(l -> l.contains("| " + correo + " |")).findFirst().orElseThrow();
            ApiClient api = new ApiClient(puerto);
            assertThat(api.login(campo(linea, 2), campo(linea, 3)).status()).isEqualTo(200);
            return api;
        };
        ApiClient abogado1 = entrar.apply("abogado1@demo.invalid");
        assertThat(abogado1.get("/api/v1/clientes?size=50").json().path("total").asInt()).as("15 menos el archivado").isEqualTo(14);
        assertThat(abogado1.get("/api/v1/clientes?estado=TODOS").json().path("total").asInt()).isEqualTo(15);
        assertThat(abogado1.get("/api/v1/expedientes?size=50").json().path("total").asInt()).isEqualTo(16);
        assertThat(abogado1.get("/api/v1/expedientes/vencidos").json().path("total").asInt()).isZero();
        ApiClient abogado2 = entrar.apply("abogado2@demo.invalid");
        assertThat(abogado2.get("/api/v1/clientes").json().path("total").asInt()).isEqualTo(6);
        assertThat(abogado2.get("/api/v1/expedientes?size=50").json().path("total").asInt()).isEqualTo(7);
        assertThat(abogado2.get("/api/v1/expedientes/vencidos").json().path("total").asInt()).isEqualTo(1);
        // Asistente: solo lo delegado (cliente completo + un caso suelto).
        ApiClient asistente = entrar.apply("asistente1@demo.invalid");
        assertThat(asistente.get("/api/v1/clientes").json().path("total").asInt()).isEqualTo(2);
        assertThat(asistente.get("/api/v1/expedientes").json().path("total").asInt()).isEqualTo(3);
        // Revisor (abogado3): solo los casos remitidos que tiene asignados.
        ApiClient revisor = entrar.apply("abogado3@demo.invalid");
        // abogado3 revisa: los 9 de cartera + M03, M05..M09 (M04 volvio a BORRADOR al subsanar y el revisor ya no lo ve).
        assertThat(revisor.get("/api/v1/expedientes?size=50").json().path("total").asInt()).isEqualTo(15);
        // Administrador: cartera minimizada completa y ningun expediente por rol.
        ApiClient admin = entrar.apply("admin@demo.invalid");
        assertThat(admin.get("/api/v1/admin/cartera").json().path("total").asInt()).isEqualTo(21);
        assertThat(admin.get("/api/v1/expedientes").status()).isEqualTo(403);
        // Avisos y contadores del responsable con plazo proximo.
        assertThat(abogado1.get("/api/v1/notificaciones/contadores").json().path("noLeidas").asInt()).isGreaterThanOrEqualTo(1);
        // El bufete ajeno no ve nada del principal.
        String cruz = datos.stream().filter(l -> l.contains("| abogado1@cruz.demo.invalid |")).findFirst().orElseThrow();
        ApiClient apiCruz = new ApiClient(puerto);
        assertThat(apiCruz.login(campo(cruz, 2), campo(cruz, 3)).status()).isEqualTo(200);
        assertThat(apiCruz.get("/api/v1/clientes").json().path("total").asInt()).isEqualTo(1);
    }

    @Test
    void siembraFormulariosPoderesAutorizacionesYDocumentos() {
        assertThat(Escenario.contar("select count(*) from portal.expediente_version v join portal.expediente e on e.version_actual_id = v.version_id "
                + "where e.bufete_id = " + ISTMO + " and v.estado = 'BORRADOR' and v.datos <> '{}'::jsonb")).isGreaterThanOrEqualTo(5);
        assertThat(Escenario.contar("select count(distinct estado) from portal.representacion where bufete_id = " + ISTMO)).isEqualTo(4);
        assertThat(Escenario.contar("select count(*) from portal.representacion where bufete_id = " + ISTMO
                + " and estado = 'APROBADA' and hasta < " + HOY)).as("poder vencido").isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.autorizacion_consulta where bufete_id = " + ISTMO)).isEqualTo(13);
        assertThat(Escenario.contar("select count(*) from portal.autorizacion_consulta where bufete_id = " + ISTMO
                + " and revocada_en is not null")).isEqualTo(1);
        assertThat(Escenario.contar("select count(distinct estado_seguridad) from portal.documento where bufete_id = " + ISTMO)).isEqualTo(3);
        assertThat(Escenario.contar("select count(*) from portal.adjunto where bufete_id = " + ISTMO + " and origen = 'REUTILIZADO'")).isEqualTo(6);
        assertThat(Escenario.contar("select count(*) from portal.adjunto where bufete_id = " + ISTMO + " and estado = 'VENCIDO'")).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.documento d where d.bufete_id = " + ISTMO
                + " and d.estado_seguridad = 'RECHAZADO' and exists (select 1 from portal.documento_blob b where b.documento_id = d.documento_id)")).isZero();
    }

    @Test
    void siembraElRecorridoPilotoMatrimonioEnDistintosPuntos() throws IOException {
        String casos = "(select expediente_id from portal.expediente e join portal.cliente c using (cliente_id) "
                + "where c.pasaporte like 'DEMO-M%' and e.bufete_id = " + ISTMO + ")";
        assertThat(Escenario.contar("select count(*) from " + casos + " x")).isEqualTo(9);
        // Comprobaciones en todos los resultados, con sello SIMULADO / MANUAL y una caducada.
        for (String estado : List.of("COINCIDE", "NO_COINCIDE", "DESCONOCIDO", "SIN_CONEXION", "CADUCADA")) {
            assertThat(Escenario.contar("select count(*) from portal.consulta_externa where bufete_id = " + ISTMO
                    + " and vigente and estado = '" + estado + "'")).as(estado).isGreaterThanOrEqualTo(1);
        }
        assertThat(Escenario.contar("select count(*) from portal.consulta_externa where origen = 'MANUAL' and bufete_id = " + ISTMO))
                .isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.consulta_externa where origen = 'SIMULADO' and bufete_id = " + ISTMO))
                .isGreaterThanOrEqualTo(10);
        // D06: ninguna comprobacion sin respuesta valida tiene coincide.
        assertThat(Escenario.contar("select count(*) from portal.consulta_externa where coincide is not null "
                + "and estado not in ('COINCIDE', 'NO_COINCIDE')")).isZero();
        // Revision: aceptaciones, observaciones, aprobaciones, siempre por un revisor independiente.
        for (String tipo : List.of("ACEPTAR_DOCUMENTO", "OBSERVAR_DOCUMENTO", "APROBAR_EXPEDIENTE", "OBSERVAR_EXPEDIENTE")) {
            assertThat(Escenario.contar("select count(*) from portal.decision_revision where tipo = '" + tipo
                    + "' and bufete_id = " + ISTMO)).as(tipo).isGreaterThanOrEqualTo(1);
        }
        assertThat(Escenario.contar("select count(*) from portal.decision_revision d join portal.expediente e using (expediente_id) "
                + "where d.revisor_id = e.responsable_id")).isZero();
        assertThat(Escenario.contar("select count(*) from portal.expediente_version where bufete_id = " + ISTMO
                + " and estado = 'REMITIDA'")).as("pendientes de revision: M03 y M05 (+ el de cartera)").isGreaterThanOrEqualTo(2);
        assertThat(Escenario.contar("select count(*) from portal.expediente_version where bufete_id = " + ISTMO
                + " and aprobacion_demostracion and estado = 'APROBADA'")).isGreaterThanOrEqualTo(4);
        // Seguimiento SNM: presentaciones, citas, notificaciones, resolucion y cierre registrados con poder vigente.
        assertThat(Escenario.contar("select count(*) from portal.actuacion_snm where tipo = 'PRESENTACION' and bufete_id = " + ISTMO))
                .isEqualTo(3);
        assertThat(Escenario.contar("select count(*) from portal.actuacion_snm where tipo = 'CITA' and bufete_id = " + ISTMO))
                .isEqualTo(2);
        assertThat(Escenario.contar("select count(*) from portal.actuacion_snm where requiere_subsanacion and bufete_id = " + ISTMO))
                .isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.expediente e join portal.cliente c using (cliente_id) "
                + "where c.pasaporte = 'DEMO-M09' and e.seguimiento = 'CERRADO' and e.cerrado_en is not null")).isEqualTo(1);
        assertThat(Escenario.contar("select count(*) from portal.actuacion_snm where representacion_id is null and tipo = 'PRESENTACION'"))
                .isZero();
        // Con la API: el revisor ve su bandeja y el abogado la agenda de citas.
        List<String> datos = Files.readAllLines(RUTA, StandardCharsets.UTF_8).stream()
                .filter(l -> !l.startsWith("#") && !l.isBlank()).toList();
        java.util.function.Function<String, ApiClient> entrar = correo -> {
            String linea = datos.stream().filter(l -> l.contains("| " + correo + " |")).findFirst().orElseThrow();
            ApiClient api = new ApiClient(puerto);
            assertThat(api.login(campo(linea, 2), campo(linea, 3)).status()).isEqualTo(200);
            return api;
        };
        ApiClient revisor = entrar.apply("abogado3@demo.invalid");
        assertThat(revisor.get("/api/v1/revision/bandeja").json().path("total").asInt()).as("M03, M05 + 2 de cartera").isEqualTo(4);
        ApiClient abogado1 = entrar.apply("abogado1@demo.invalid");
        assertThat(abogado1.get("/api/v1/agenda/citas").json().path("total").asInt()).as("solo M07: M09 esta cerrado").isEqualTo(1);
        assertThat(abogado1.get("/api/v1/expedientes?remitidos=true&size=50").json().path("total").asInt()).isGreaterThanOrEqualTo(8);
    }

    @Test
    void laSemillaDeCarteraEsIdempotente() {
        long clientes = Escenario.contar("select count(*) from portal.cliente where pasaporte like 'DEMO-%'");
        long expedientes = Escenario.contar("select count(*) from portal.expediente where es_demostracion");
        long delegaciones = Escenario.contar("select count(*) from portal.delegacion");
        long poderes = Escenario.contar("select count(*) from portal.representacion");
        long documentos = Escenario.contar("select count(*) from portal.documento");
        semilla.ejecutar();
        semilla.ejecutar();
        assertThat(Escenario.contar("select count(*) from portal.representacion")).isEqualTo(poderes);
        assertThat(Escenario.contar("select count(*) from portal.documento")).isEqualTo(documentos);
        assertThat(Escenario.contar("select count(*) from portal.cliente where pasaporte like 'DEMO-%'")).isEqualTo(clientes);
        assertThat(Escenario.contar("select count(*) from portal.expediente where es_demostracion")).isEqualTo(expedientes);
        assertThat(Escenario.contar("select count(*) from portal.delegacion")).isEqualTo(delegaciones);
    }
}
