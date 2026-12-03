package pa.tramites.portal.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import pa.tramites.portal.auth.dominio.PoliticaClave;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Cifrado;
import pa.tramites.portal.comun.CriptoUtil;
import pa.tramites.portal.config.AplicacionConfig;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.equipo.dominio.ReglasRoles;
import pa.tramites.portal.seguridad.Rol;

/** HU-119 (Argon2id y politica de claves), HU-160 (reglas de roles), cifrado AES-GCM de enlaces y utilidades cripto. */
@Tag("HU-119")
@Tag("HU-160")
@Tag("HU-123")
class ReglasUnitariasTest {

    private final PasswordEncoder encoder = new AplicacionConfig().passwordEncoder();

    @Test
    void argon2idConSalYParametrosDocumentados() {
        String clave = "Una-Clave-De-Prueba-77";
        String h1 = encoder.encode(clave);
        String h2 = encoder.encode(clave);
        assertThat(h1).startsWith("$argon2id$v=19$m=" + AplicacionConfig.ARGON2_MEMORIA_KIB + ",t=" + AplicacionConfig.ARGON2_ITERACIONES
                + ",p=" + AplicacionConfig.ARGON2_PARALELISMO + "$");
        assertThat(h1).as("sal distinta por hash").isNotEqualTo(h2).doesNotContain(clave);
        assertThat(encoder.matches(clave, h1)).isTrue();
        assertThat(encoder.matches(clave + "x", h1)).isFalse();
        assertThat(new Argon2PasswordEncoder(16, 32, 1, 1024, 1).matches(clave, h1)).as("el hash es autodescriptivo").isTrue();
    }

    @Test
    void politicaDeClaves() {
        PoliticaClave.validar("Contrasena-Larga-Y-Segura-9", "ana@bufete.pa", "clave");
        for (String mala : new String[] {null, "", "corta1", "sololetrasqueslargas", "123456789012345", "aaaaaaaaaaaa1",
            "password1234", "xxxxxxxxxxxx" + "x".repeat(130)}) {
            assertThatThrownBy(() -> PoliticaClave.validar(mala, null, "clave")).as(String.valueOf(mala))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.codigo()).isEqualTo("CLAVE_DEBIL");
                        assertThat(e.campos()).isNotEmpty();
                        assertThat(e.campos().get(0).campo()).isEqualTo("clave");
                    });
        }
        assertThatThrownBy(() -> PoliticaClave.validar("maria.lopez-2026-ok", "maria.lopez@bufete.pa", "clave"))
                .isInstanceOf(ApiException.class).hasMessageContaining("política");
    }

    @Test
    void reglasDeRoles() {
        ReglasRoles.validar(Set.of(Rol.ADMINISTRADOR));
        ReglasRoles.validar(Set.of(Rol.ABOGADO, Rol.REVISOR));
        ReglasRoles.validar(Set.of(Rol.ADMINISTRADOR, Rol.ABOGADO, Rol.REVISOR));
        ReglasRoles.validar(Set.of(Rol.ASISTENTE));
        ReglasRoles.validar(Set.of(Rol.AUDITOR));
        for (Set<Rol> invalido : List.<Set<Rol>>of(Set.of(), Set.of(Rol.PROVEEDOR), Set.of(Rol.ASISTENTE, Rol.ABOGADO),
            Set.of(Rol.AUDITOR, Rol.ADMINISTRADOR), Set.of(Rol.REVISOR), Set.of(Rol.REVISOR, Rol.ADMINISTRADOR))) {
            assertThatThrownBy(() -> ReglasRoles.validar(invalido)).as(invalido.toString()).isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).codigo()).isEqualTo("ROLES_INVALIDOS");
        }
        assertThatThrownBy(() -> ReglasRoles.validar(null)).isInstanceOf(ApiException.class);
    }

    @Test
    void cifradoAesGcmRecuperaElTextoYDetectaManipulacion() {
        String clave = Base64.getEncoder().encodeToString(new byte[32]);
        Cifrado cifrado = new Cifrado(propiedades(clave));
        String enlace = "http://localhost/invitacion?token=" + CriptoUtil.tokenAleatorio();
        byte[] c1 = cifrado.cifrar(enlace);
        byte[] c2 = cifrado.cifrar(enlace);
        assertThat(c1).isNotEqualTo(c2); // IV aleatorio
        assertThat(new String(c1, java.nio.charset.StandardCharsets.UTF_8)).doesNotContain("token=");
        assertThat(cifrado.descifrar(c1)).isEqualTo(enlace);
        byte[] roto = c1.clone();
        roto[roto.length - 1] ^= 1;
        assertThatThrownBy(() -> cifrado.descifrar(roto)).isInstanceOf(IllegalStateException.class);
        // Acepta base64url sin relleno (formato de .env).
        String urlSegura = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
        assertThat(new Cifrado(propiedades(urlSegura)).descifrar(cifrado.cifrar("x"))).isEqualTo("x");
        assertThatThrownBy(() -> new Cifrado(propiedades(Base64.getEncoder().encodeToString(new byte[16]))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new Cifrado(propiedades(" "))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void utilidadesCriptograficas() {
        assertThat(CriptoUtil.tokenAleatorio()).hasSize(43).isNotEqualTo(CriptoUtil.tokenAleatorio());
        assertThat(CriptoUtil.hex(CriptoUtil.sha256("abc")))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(CriptoUtil.hmacSha256("k".getBytes(), "x")).hasSize(32).isNotEqualTo(CriptoUtil.hmacSha256("j".getBytes(), "x"));
        for (int i = 0; i < 50; i++) {
            String clave = CriptoUtil.claveAleatoria(20);
            assertThat(clave).hasSize(20).matches(".*[A-Z].*").matches(".*[a-z].*").matches(".*[0-9].*").matches(".*[^A-Za-z0-9].*");
        }
        assertThatThrownBy(() -> CriptoUtil.claveAleatoria(4)).isInstanceOf(IllegalArgumentException.class);
    }

    private static AppProperties propiedades(String claveCripto) {
        return new AppProperties("http://localhost", claveCripto, false, new AppProperties.Sesion(15, 8),
                new AppProperties.Login(5, 15), new AppProperties.Limites(30), new AppProperties.Invitacion(5),
                new AppProperties.Recuperacion(30), new AppProperties.Semilla(false, 1, "x"),
                new AppProperties.Documentos(10485760L, java.util.List.of("application/pdf"), "heuristico", "localhost", 3310,
                        125829120L, "-", 50, java.util.Map.of()));
    }
}
