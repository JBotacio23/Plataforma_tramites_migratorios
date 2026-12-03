package pa.tramites.portal.clientes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pa.tramites.portal.clientes.dominio.NormalizadorIdentidad;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.RevisionHttp;

/** Reglas puras de HU-003 (identidad normalizada), HU-002 (RUEX) y HU-031 (revision por cabecera o cuerpo). */
@Tag("HU-003")
@Tag("HU-031")
class NormalizadorIdentidadTest {

    @Test
    void pasaporteSeNormalizaComoElTriggerDeLaBd() {
        assertThat(NormalizadorIdentidad.pasaporte(" ab-123 45 ")).isEqualTo("AB12345");
        assertThat(NormalizadorIdentidad.pasaporte("a.b/c_9")).isEqualTo("ABC9");
        assertThat(NormalizadorIdentidad.pasaporte(null)).isEmpty();
        assertThat(NormalizadorIdentidad.pasaporte("---")).isEmpty();
    }

    @Test
    void ruexVacioEsNuloYNuncaSeInventa() {
        assertThat(NormalizadorIdentidad.ruex(null)).isNull();
        assertThat(NormalizadorIdentidad.ruex("   ")).isNull();
        assertThat(NormalizadorIdentidad.ruex("  e-8   100200 ")).isEqualTo("E-8 100200");
        assertThat(NormalizadorIdentidad.ruexValido("E-8-100200")).isTrue();
        assertThat(NormalizadorIdentidad.ruexValido("AB")).isFalse();
        assertThat(NormalizadorIdentidad.ruexValido("<script>alert(1)</script>")).isFalse();
        assertThat(NormalizadorIdentidad.ruexValido(null)).isFalse();
    }

    @Test
    void laBusquedaEscapaLosComodinesYLimitaLasPalabras() {
        assertThat(NormalizadorIdentidad.tokens(null)).isEmpty();
        assertThat(NormalizadorIdentidad.tokens("  ")).isEmpty();
        assertThat(NormalizadorIdentidad.tokens("maria  salas")).containsExactly("maria", "salas");
        assertThat(NormalizadorIdentidad.tokens("100%_a\\b")).containsExactly("100\\%\\_a\\\\b");
        assertThat(NormalizadorIdentidad.tokens("a b c d e f g")).hasSize(5);
    }

    @Test
    void laRevisionSeTomaDelCuerpoODeIfMatchYSeExige() {
        assertThat(RevisionHttp.resolver(null, 3)).isEqualTo(3);
        assertThat(RevisionHttp.resolver("\"7\"", null)).isEqualTo(7);
        assertThat(RevisionHttp.resolver("W/\"9\"", null)).isEqualTo(9);
        assertThat(RevisionHttp.resolver("\"7\"", 3)).as("el cuerpo manda").isEqualTo(3);
        assertThatThrownBy(() -> RevisionHttp.resolver(null, null)).isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).codigo()).isEqualTo("REVISION_REQUERIDA");
        assertThatThrownBy(() -> RevisionHttp.resolver("abc", null)).isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).codigo()).isEqualTo("REVISION_INVALIDA");
    }
}
