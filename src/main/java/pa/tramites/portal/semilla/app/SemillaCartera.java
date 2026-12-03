package pa.tramites.portal.semilla.app;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.semilla.app.SemillaCarteraRepositorio.Cliente;
import pa.tramites.portal.semilla.app.SemillaCarteraRepositorio.EscenarioVersion;
import pa.tramites.portal.semilla.app.SemillaCarteraRepositorio.Expediente;
import pa.tramites.portal.seguridad.EjecutorTenant;

/**
 * Cartera y expedientes de demostracion (perfiles demo/qa), coherentes con PLANIFICACION 4.8.2: clientes ficticios
 * (pasaportes con prefijo DEMO-) repartidos entre abogado1 y abogado2, uno sin RUEX, uno archivado, uno con delegacion
 * vigente y uno con delegacion revocada; expedientes en cada fase y seguimiento, con un plazo proximo y uno vencido.
 * Idempotente por clave natural (nacionalidad + pasaporte, y cliente + modalidad). No contiene contrasenas.
 */
@Component
public class SemillaCartera {

    private static final String P1 = "DEMO-0001";
    private static final String P3 = "DEMO-0003";
    private static final String P4 = "DEMO-0004";
    private static final String P5 = "DEMO-0005";
    private static final String P9 = "DEMO-0009";
    private static final String P10 = "DEMO-0010";

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String ABOGADO1 = "abogado1";
    private static final String ABOGADO2 = "abogado2";
    private static final String BORRADOR = "BORRADOR";
    private static final String NO_PRESENTADO = "NO_PRESENTADO";
    private static final String LISTO = "LISTO_PARA_PRESENTAR";
    private static final String EN_REVISION = "EN_REVISION_INTERNA";
    private static final String MATRIMONIO = "MATRIMONIO";
    private static final String PENSIONADO = "PENSIONADO";
    private static final String EDUCACION = "EDUCACION";
    private static final String SOLVENCIA = "SOLVENCIA";
    private static final String VISA = "VISA_TURISTA";

    /** Cliente de demostracion con su titular (local del correo). */
    private record ClienteDef(String nombres, String apellidos, short nacionalidad, String pasaporte, String ruex,
                              int anioNacimiento, String titular) {
        Cliente aCliente() {
            return new Cliente(nombres, apellidos, nacionalidad, pasaporte, ruex, LocalDate.of(anioNacimiento, 3, 15));
        }
    }

    /** Expediente de demostracion: cliente por pasaporte; {@code diasVence} nulo = sin fecha limite. */
    private record ExpedienteDef(String pasaporte, String modalidad, String fase, String seguimiento,
                                 EscenarioVersion version, Integer diasVence, String motivo, boolean conRevisor,
                                 boolean cerrado) { }

    private static final List<ClienteDef> CLIENTES = List.of(
            new ClienteDef("Camila", "Restrepo Ortiz", (short) 2, P1, "DEMO-RUEX-001", 1988, ABOGADO1),
            new ClienteDef("Mateo", "Fernández Quiroga", (short) 17, "DEMO-0002", null, 1991, ABOGADO1),
            new ClienteDef("Valentina", "Rojas Méndez", (short) 3, P3, "DEMO-RUEX-003", 1985, ABOGADO1),
            new ClienteDef("Hans", "Becker Vogel", (short) 25, P4, "DEMO-RUEX-004", 1979, ABOGADO1),
            new ClienteDef("Wei", "Zhang Lin", (short) 29, P5, null, 1993, ABOGADO1),
            new ClienteDef("Sofía", "Alarcón Paredes", (short) 14, "DEMO-0006", "DEMO-RUEX-006", 1990, ABOGADO1),
            new ClienteDef("Diego", "Salazar Lugo", (short) 9, "DEMO-0007", null, 1987, ABOGADO2),
            new ClienteDef("Isabella", "Conti Ferri", (short) 26, "DEMO-0008", "DEMO-RUEX-008", 1983, ABOGADO2),
            new ClienteDef("Lucas", "Almeida Prado", (short) 20, P9, null, 1994, ABOGADO2),
            new ClienteDef("Elena", "Navarro Ibáñez", (short) 23, P10, "DEMO-RUEX-010", 1981, ABOGADO2),
            new ClienteDef("Jonathan", "Miller Reyes", (short) 21, "DEMO-0011", null, 1989, ABOGADO2),
            new ClienteDef("Andrea", "Vélez Cortés", (short) 13, "DEMO-0012", null, 1996, ABOGADO2));

    private static final String INDEPENDIENTE = "independiente1";

    private static final List<ClienteDef> CLIENTES_INDIVIDUAL = List.of(
            new ClienteDef("Lucía", "Morales Díaz", (short) 2, "DEMO-I-0001", null, 1992, INDEPENDIENTE),
            new ClienteDef("Andrés", "Pineda Ruiz", (short) 14, "DEMO-I-0002", null, 1986, INDEPENDIENTE));

    private static final List<ExpedienteDef> EXPEDIENTES = List.of(
            // abogado1
            new ExpedienteDef(P1, MATRIMONIO, BORRADOR, NO_PRESENTADO, EscenarioVersion.BORRADOR, 4,
                    "Cita de recepción de documentos (demostración)", false, false),
            new ExpedienteDef("DEMO-0002", PENSIONADO, BORRADOR, NO_PRESENTADO, EscenarioVersion.BORRADOR, null, null,
                    false, false),
            new ExpedienteDef(P3, EDUCACION, EN_REVISION, NO_PRESENTADO, EscenarioVersion.REMITIDA, 20,
                    "Entrega de carta de matrícula (demostración)", true, false),
            new ExpedienteDef(P4, SOLVENCIA, "REQUIERE_SUBSANACION", NO_PRESENTADO, EscenarioVersion.SUBSANACION,
                    12, "Subsanar certificado de depósito (demostración)", true, false),
            new ExpedienteDef("DEMO-0006", MATRIMONIO, LISTO, NO_PRESENTADO, EscenarioVersion.APROBADA, null, null, true,
                    false),
            new ExpedienteDef(P1, VISA, LISTO, "PRESENTADO", EscenarioVersion.APROBADA, null, null, true, false),
            new ExpedienteDef(P3, PENSIONADO, LISTO, "RESUELTO_DESFAVORABLE", EscenarioVersion.APROBADA, null,
                    null, true, false),
            // abogado2
            new ExpedienteDef("DEMO-0008", PENSIONADO, LISTO, "EN_TRAMITE", EscenarioVersion.APROBADA, null, null, true,
                    false),
            new ExpedienteDef(P9, EDUCACION, LISTO, "RESUELTO_FAVORABLE", EscenarioVersion.APROBADA, null, null,
                    true, false),
            new ExpedienteDef("DEMO-0007", MATRIMONIO, LISTO, "CERRADO", EscenarioVersion.APROBADA, null, null, true, true),
            new ExpedienteDef(P9, SOLVENCIA, BORRADOR, NO_PRESENTADO, EscenarioVersion.BORRADOR, -3,
                    "Plazo vencido de demostración", false, false),
            new ExpedienteDef("DEMO-0011", VISA, BORRADOR, NO_PRESENTADO, EscenarioVersion.BORRADOR, 2,
                    "Fecha prevista de viaje (demostración)", false, false),
            new ExpedienteDef("DEMO-0012", MATRIMONIO, EN_REVISION, NO_PRESENTADO, EscenarioVersion.REMITIDA, 30,
                    "Cita ante la entidad (demostración)", true, false),
            new ExpedienteDef(P10, MATRIMONIO, BORRADOR, NO_PRESENTADO, EscenarioVersion.BORRADOR, null, null,
                    false, false));

    private final EjecutorTenant ejecutor;
    private final SemillaCarteraRepositorio repo;
    private final AuditoriaService auditoria;

    public SemillaCartera(EjecutorTenant ejecutor, SemillaCarteraRepositorio repo, AuditoriaService auditoria) {
        this.ejecutor = ejecutor;
        this.repo = repo;
        this.auditoria = auditoria;
    }

    /**
     * Siembra el bufete principal completo ({@code completa}) o una cartera minima para pruebas de acceso cruzado.
     * Devuelve la cantidad de registros creados (clientes + expedientes).
     */
    public int sembrar(UUID bufeteId, String dominio, boolean completa) {
        UUID abogado1 = miembro(bufeteId, ABOGADO1, dominio);
        UUID abogado2 = miembro(bufeteId, ABOGADO2, dominio);
        UUID revisor = miembro(bufeteId, "abogado3", dominio);
        UUID asistente = miembro(bufeteId, "asistente1", dominio);
        Map<String, UUID> titulares = Map.of(ABOGADO1, abogado1, ABOGADO2, abogado2);
        Map<String, UUID> clientes = new HashMap<>();
        Map<String, Boolean> nuevos = new HashMap<>();
        int creados = 0;
        List<ClienteDef> defs = completa ? CLIENTES : CLIENTES.subList(0, 1);
        for (ClienteDef c : defs) {
            UUID titular = titulares.get(c.titular());
            boolean[] nuevo = new boolean[1];
            UUID id = ejecutor.enBufete(bufeteId, titular, () -> repo.cliente(bufeteId, c.nacionalidad(), c.pasaporte())
                    .orElseGet(() -> {
                        nuevo[0] = true;
                        return repo.insertarCliente(bufeteId, c.aCliente(), titular);
                    }));
            clientes.put(c.pasaporte(), id);
            nuevos.put(c.pasaporte(), nuevo[0]);
            creados += nuevo[0] ? 1 : 0;
        }
        if (completa) {
            creados += expedientes(bufeteId, titulares, clientes, revisor);
            creados += delegaciones(bufeteId, asistente, abogado1, abogado2, clientes, nuevos);
        } else {
            creados += expedienteMinimo(bufeteId, abogado1, clientes.get(P1), revisor);
        }
        if (creados > 0) {
            int total = creados;
            ejecutor.enBufete(bufeteId, null, () -> {
                auditoria.registrar(bufeteId, AuditoriaService.ACTOR_SISTEMA, null, Acciones.SEMILLA_EJECUTADA, "BUFETE",
                        bufeteId, Map.of("origen", "semilla de cartera", "registros", total));
                return null;
            });
        }
        return creados;
    }

    /** Cartera de la practica individual (Sprint 6): dos clientes del abogado independiente, sin expedientes. */
    public int sembrarPracticaIndividual(UUID bufeteId, String dominio) {
        UUID titular = miembro(bufeteId, INDEPENDIENTE, dominio);
        int creados = 0;
        for (ClienteDef c : CLIENTES_INDIVIDUAL) {
            boolean[] nuevo = new boolean[1];
            ejecutor.enBufete(bufeteId, titular, () -> repo.cliente(bufeteId, c.nacionalidad(), c.pasaporte())
                    .orElseGet(() -> {
                        nuevo[0] = true;
                        return repo.insertarCliente(bufeteId, c.aCliente(), titular);
                    }));
            creados += nuevo[0] ? 1 : 0;
        }
        return creados;
    }

    private UUID miembro(UUID bufeteId, String local, String dominio) {
        return ejecutor.enBufete(bufeteId, null, () -> repo.miembro(bufeteId, local + "@" + dominio)
                .orElseThrow(() -> new IllegalStateException("Falta el usuario sembrado " + local)));
    }

    private int expedientes(UUID bufeteId, Map<String, UUID> titulares, Map<String, UUID> clientes, UUID revisor) {
        int creados = 0;
        Map<String, String> titularDe = new HashMap<>();
        CLIENTES.forEach(c -> titularDe.put(c.pasaporte(), c.titular()));
        for (ExpedienteDef e : EXPEDIENTES) {
            UUID cliente = clientes.get(e.pasaporte());
            UUID responsable = titulares.get(titularDe.get(e.pasaporte()));
            Boolean creado = ejecutor.enBufete(bufeteId, responsable, () -> crearSiFalta(bufeteId, cliente, responsable,
                    e.conRevisor() ? revisor : null, e));
            creados += creado ? 1 : 0;
        }
        return creados;
    }

    private boolean crearSiFalta(UUID bufeteId, UUID cliente, UUID responsable, UUID revisor, ExpedienteDef e) {
        if (repo.expediente(bufeteId, cliente, e.modalidad()).isPresent()) {
            return false;
        }
        LocalDate vence = e.diasVence() == null ? null : LocalDate.now(PANAMA).plusDays(e.diasVence());
        repo.insertarExpediente(bufeteId, cliente, responsable, revisor, new Expediente(
                e.modalidad(), e.fase(), e.seguimiento(), e.version(), vence, e.motivo(), e.cerrado()));
        return true;
    }

    private int expedienteMinimo(UUID bufeteId, UUID responsable, UUID cliente, UUID revisor) {
        ExpedienteDef def = new ExpedienteDef(P1, MATRIMONIO, EN_REVISION, NO_PRESENTADO, EscenarioVersion.REMITIDA,
                10, "Caso de otro bufete (demostración)", true, false);
        return ejecutor.enBufete(bufeteId, responsable, () -> crearSiFalta(bufeteId, cliente, responsable, revisor, def))
                ? 1 : 0;
    }

    private int delegaciones(UUID bufeteId, UUID asistente, UUID abogado1, UUID abogado2, Map<String, UUID> clientes,
                             Map<String, Boolean> nuevos) {
        int creadas = 0;
        if (Boolean.TRUE.equals(nuevos.get(P5))) {
            ejecutor.enBufete(bufeteId, abogado1, () -> {
                repo.archivarCliente(bufeteId, clientes.get(P5));
                return null;
            });
            creadas++;
        }
        if (Boolean.TRUE.equals(nuevos.get(P3))) {
            ejecutor.enBufete(bufeteId, abogado1, () -> {
                repo.delegar(bufeteId, asistente, clientes.get(P3), null, abogado1, false, false);
                return null;
            });
            creadas++;
        }
        if (Boolean.TRUE.equals(nuevos.get(P4))) {
            ejecutor.enBufete(bufeteId, abogado1, () -> {
                repo.delegar(bufeteId, asistente, clientes.get(P4), null, abogado1, false, true);
                return null;
            });
            creadas++;
        }
        if (Boolean.TRUE.equals(nuevos.get(P10))) {
            ejecutor.enBufete(bufeteId, abogado2, () -> {
                UUID expediente = repo.expediente(bufeteId, clientes.get(P10), MATRIMONIO).orElseThrow();
                repo.delegar(bufeteId, asistente, clientes.get(P10), expediente, abogado2, false, false);
                return null;
            });
            creadas++;
        }
        return creadas;
    }
}
