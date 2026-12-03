package pa.tramites.portal.comun;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** HU-127: los logs no deben contener datos personales ni secretos. */
@Tag("HU-127")
class MascaraDatosTest {

    @Test
    void enmascaraCorreos() {
        assertThat(MascaraDatos.enmascarar("usuario ana.perez@bufete.com.pa inicio sesion"))
                .isEqualTo("usuario [correo] inicio sesion");
    }

    @Test
    void enmascaraCredencialesYTokens() {
        assertThat(MascaraDatos.enmascarar("password=Secreta123 y token: abc.def"))
                .isEqualTo("password=*** y token: ***");
        assertThat(MascaraDatos.enmascarar("Authorization: Bearer eyJhbGciOi.payload.firma=="))
                .doesNotContain("eyJhbGciOi");
    }

    @Test
    void enmascaraPasaportesYRuex() {
        assertThat(MascaraDatos.enmascarar("pasaporte: PA1234567")).isEqualTo("pasaporte: ***");
        assertThat(MascaraDatos.enmascarar("RUEX=E-8-123456")).doesNotContain("123456");
    }

    @Test
    void dejaIntactoElTextoSinDatosSensibles() {
        assertThat(MascaraDatos.enmascarar("Aplicacion iniciada en 3 s")).isEqualTo("Aplicacion iniciada en 3 s");
        assertThat(MascaraDatos.enmascarar("")).isEmpty();
        assertThat(MascaraDatos.enmascarar(null)).isNull();
    }

    @Test
    void maskerSoloTransformaTexto() {
        MascaraDatos masker = new MascaraDatos();
        assertThat(masker.mask(null, "a@b.co")).isEqualTo("[correo]");
        assertThat(masker.mask(null, 42)).isNull();
    }
}
