package pa.tramites.portal.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.testsupport.ApiTestBase;
import pa.tramites.portal.testsupport.Escenario;

/**
 * HU-110/114: TenantTransactionAspect vuelca el contexto del hilo a cada transaccion (set_config local), no se filtra
 * entre hilos ni conexiones, y los repositorios tenant fallan fuera de una transaccion (Propagation.MANDATORY).
 */
@Tag("HU-110")
@Tag("HU-114")
@Import(ContextoBufeteTest.SondaConfig.class)
class ContextoBufeteTest extends ApiTestBase {

    /** Bean transaccional de prueba que lee el contexto que ve PostgreSQL. */
    public static class Sonda {
        private final JdbcClient jdbc;

        Sonda(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        @Transactional
        public String bufeteQueVeLaBd() {
            return jdbc.sql("select coalesce(current_setting('app.bufete_id', true), '<nulo>')").query(String.class).single();
        }

        @Transactional
        public String rolQueVeLaBd() {
            return jdbc.sql("select coalesce(current_setting('app.rol', true), '<nulo>')").query(String.class).single();
        }

        @Transactional(readOnly = true)
        public long miembrosVisibles() {
            return jdbc.sql("select count(*) from portal.miembro").query(Long.class).single();
        }

        public String sinTransaccion() {
            return jdbc.sql("select coalesce(current_setting('app.bufete_id', true), '<nulo>')").query(String.class).single();
        }
    }

    @TestConfiguration
    public static class SondaConfig {
        @Bean
        Sonda sonda(JdbcClient jdbc) {
            return new Sonda(jdbc);
        }
    }

    @Autowired
    Sonda sonda;

    @Autowired
    MiembroRepositorio miembros;

    @Test
    void elAspectoVuelcaElContextoDelHiloALaTransaccion() {
        UUID b = UUID.randomUUID();
        String visto = ContextoSesion.como(new ContextoSesion.Contexto(b, UUID.randomUUID(), "MIEMBRO"), sonda::bufeteQueVeLaBd);
        assertThat(visto).isEqualTo(b.toString());
        assertThat(ContextoSesion.como(new ContextoSesion.Contexto(null, UUID.randomUUID(), "PROVEEDOR"), sonda::rolQueVeLaBd))
                .isEqualTo("PROVEEDOR");
    }

    @Test
    void sinContextoLaTransaccionNoVeNadaYNoQuedaResiduoDeLaAnterior() {
        UUID b = escenario().crearBufete("Bufete Contexto " + UUID.randomUUID());
        escenario().crearMiembro(b, "ctx", Rol.ABOGADO);
        long conContexto = ContextoSesion.como(new ContextoSesion.Contexto(b, null, "MIEMBRO"), sonda::miembrosVisibles);
        assertThat(conContexto).isEqualTo(1);
        // Mismo hilo y mismo pool, sin contexto: 0 filas y bufete vacio (no se heredo el anterior).
        assertThat(sonda.bufeteQueVeLaBd()).isEmpty();
        assertThat(sonda.miembrosVisibles()).isZero();
    }

    @Test
    void elContextoNoSeMezclaEntreHilosConcurrentes() throws Exception {
        List<UUID> bufetes = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            bufetes.add(UUID.randomUUID());
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Boolean>> futuros = new ArrayList<>();
            for (UUID b : bufetes) {
                Callable<Boolean> tarea = () -> {
                    for (int i = 0; i < 25; i++) {
                        String visto = ContextoSesion.como(new ContextoSesion.Contexto(b, null, "MIEMBRO"), sonda::bufeteQueVeLaBd);
                        if (!visto.equals(b.toString())) {
                            return false;
                        }
                    }
                    return true;
                };
                futuros.add(pool.submit(tarea));
            }
            for (Future<Boolean> f : futuros) {
                assertThat(f.get()).isTrue();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void fueraDeTransaccionElRepositorioTenantFalla() {
        UUID b = UUID.randomUUID();
        assertThatThrownBy(() -> miembros.contar(b)).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> miembros.listar(b, 0, 10)).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void ejecutorTenantAplicaContextoExplicitoParaFlujosSinSesion(@Autowired EjecutorTenant ejecutor) {
        UUID b = escenario().crearBufete("Bufete Ejecutor " + UUID.randomUUID());
        escenario().crearMiembro(b, "ej", Rol.ABOGADO);
        assertThat(ejecutor.enBufete(b, null, () -> miembros.contar(b))).isEqualTo(1);
        assertThat(ejecutor.enBufete(UUID.randomUUID(), null, () -> miembros.contar(b))).as("otro bufete no ve este").isZero();
        assertThat(Escenario.contar("select count(*) from portal.miembro where bufete_id = ?", b)).isEqualTo(1);
    }

    @Test
    void sinTransaccionNoHayContextoYNoSePuedeLeerTablaTenant() {
        // Fuera de @Transactional el JdbcClient usa autocommit: no se aplica contexto (set_config local no persiste).
        ContextoSesion.como(new ContextoSesion.Contexto(UUID.randomUUID(), null, "MIEMBRO"), () -> {
            assertThat(sonda.sinTransaccion()).isIn("", "<nulo>");
            return null;
        });
    }
}
