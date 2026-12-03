package pa.tramites.portal.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.auth.dominio.Totp;

/** HU-165: TOTP contra los vectores del RFC 6238 (SHA-1, truncados a 6 digitos). */
@Tag("HU-165")
class TotpTest {

    /** Base32 de la semilla ASCII "12345678901234567890" del apendice B. */
    private static final String SEMILLA = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

    @Test
    void coincideConLosVectoresDelRfc() {
        assertThat(Totp.codigo(SEMILLA, Instant.ofEpochSecond(59))).isEqualTo("287082");
        assertThat(Totp.codigo(SEMILLA, Instant.ofEpochSecond(1_111_111_109))).isEqualTo("081804");
        assertThat(Totp.codigo(SEMILLA, Instant.ofEpochSecond(1_234_567_890))).isEqualTo("005924");
        assertThat(Totp.codigo(SEMILLA, Instant.ofEpochSecond(2_000_000_000L))).isEqualTo("279037");
    }

    @Test
    void toleraUnPasoYNoMas() {
        Instant ahora = Instant.ofEpochSecond(1_234_567_890);
        long paso = ahora.getEpochSecond() / 30;
        assertThat(Totp.pasoValido(SEMILLA, Totp.codigo(SEMILLA, ahora.minusSeconds(30)), ahora)).hasValue(paso - 1);
        assertThat(Totp.pasoValido(SEMILLA, Totp.codigo(SEMILLA, ahora.plusSeconds(30)), ahora)).hasValue(paso + 1);
        assertThat(Totp.pasoValido(SEMILLA, Totp.codigo(SEMILLA, ahora.minusSeconds(90)), ahora)).isEmpty();
        assertThat(Totp.pasoValido(SEMILLA, "12345", ahora)).isEmpty();
        assertThat(Totp.pasoValido(SEMILLA, null, ahora)).isEmpty();
    }

    @Test
    void elSecretoNuevoEsBase32De160BitsYLaUriLoIncluye() {
        String secreto = Totp.secretoNuevo();
        assertThat(secreto).matches("[A-Z2-7]{32}").isNotEqualTo(Totp.secretoNuevo());
        assertThat(Totp.uri("Trámites Migratorios", "ana@bufete.invalid", secreto))
                .startsWith("otpauth://totp/Tr%C3%A1mites%20Migratorios:ana%40bufete.invalid?secret=" + secreto);
    }
}
