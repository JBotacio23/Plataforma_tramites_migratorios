package pa.tramites.portal.semilla.app;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.catalogo.app.CatalogoRepositorio;
import pa.tramites.portal.catalogo.dominio.CatalogoVistas.Nacionalidad;
import pa.tramites.portal.clientes.app.ClienteRepositorio;
import pa.tramites.portal.clientes.dominio.FichaCliente;
import pa.tramites.portal.documentos.app.AdjuntoRepositorio;
import pa.tramites.portal.documentos.app.AdjuntoRepositorio.RequisitoCtx;
import pa.tramites.portal.documentos.app.DocumentoService;
import pa.tramites.portal.documentos.dominio.ArchivoEntrante;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.AdjuntoVista;
import pa.tramites.portal.expedientes.app.ExpedienteService;
import pa.tramites.portal.formularios.app.FormularioRepositorio;
import pa.tramites.portal.formularios.app.FormularioService;
import pa.tramites.portal.integraciones.app.IntegracionRepositorio;
import pa.tramites.portal.poder.app.AutorizacionConsultaRepositorio;
import pa.tramites.portal.poder.app.PoderService;
import pa.tramites.portal.poder.dominio.PoderVistas.Poder;
import pa.tramites.portal.revision.app.RevisionService;
import pa.tramites.portal.revision.app.SubsanacionService;
import pa.tramites.portal.seguimiento.app.SeguimientoService;
import pa.tramites.portal.seguimiento.app.SeguimientoService.Solicitud;
import pa.tramites.portal.seguimiento.dominio.TipoActuacion;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;
import pa.tramites.portal.verificaciones.app.AplicarVerificacionService;
import pa.tramites.portal.verificaciones.app.CaducarComprobacionesService;
import pa.tramites.portal.verificaciones.app.VerificacionService;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.RequisitoVerificacion;

/**
 * Recorrido piloto MATRIMONIO de demostracion (perfiles demo/qa): nueve casos del abogado1 en DISTINTOS puntos del
 * flujo, creados por los servicios REALES (validaciones, triggers, idempotencia, auditoria) con adaptadores SIMULADOS:
 * borrador con comprobaciones No coincide / Desconocido, mixto Manual + Sin conexion, remitido, remitido con una
 * comprobacion Caducada, observado con subsanacion abierta, aprobado, presentado con cita, presentado con subsanacion
 * pedida por el SNM y resuelto favorable y cerrado. Todo ficticio, idempotente por pasaporte (DEMO-Mxx), sin
 * credenciales. Resultados simulados (ver ReglasSimulacion): el ultimo digito de los valores decide el veredicto.
 */
@Component
public class SemillaRevision {

    private static final Logger LOG = LoggerFactory.getLogger(SemillaRevision.class);
    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final short MATRIMONIO = 1;
    private static final String ABOGADO1 = "abogado1";
    private static final String REVISOR = "abogado3";
    private static final String COD_IDENTIDAD = "VER_TE_IDENTIDAD";
    private static final String COD_VINCULO = "VER_TE_VINCULO";
    private static final String DOC_PASAPORTE = "DOC_PASAPORTE";
    private static final String DOC_CERTIFICADO = "DOC_CERT_MATRIMONIO";
    private static final String DOC_ANTECEDENTES = "DOC_ANTECEDENTES";
    private static final String IP_DOCUMENTACION = "192.0.2.10";

    /** Etapa a la que se lleva cada caso. */
    private enum Etapa {
        BORRADOR_NO_COINCIDE, BORRADOR_MIXTO, REMITIDO, REMITIDO_CADUCADA, OBSERVADO_SUBSANACION, APROBADO, PRESENTADO,
        PRESENTADO_SUBSANACION, CERRADO
    }

    /**
     * Caso: {@code docConyuge} y {@code fechaMatrimonio} deciden el veredicto simulado (identidad por el ultimo digito del
     * documento; vinculo por el ultimo digito del dia de la fecha). {@code poderPendiente}: el poder queda en revision.
     */
    private record CasoDef(String pasaporte, String nombres, String apellidos, short nacionalidad, String conyuge,
                           String docConyuge, String fechaMatrimonio, Etapa etapa, boolean poderPendiente) { }

    private static final List<CasoDef> CASOS = List.of(
            new CasoDef("DEMO-M01", "Natalia", "Cárdenas Pinto", (short) 2, "Rafael Domínguez Ortega", "DEMO-C-M01-1",
                    "2025-02-10", Etapa.BORRADOR_NO_COINCIDE, true),
            new CasoDef("DEMO-M02", "Joaquín", "Herrera Lozano", (short) 3, "Marta Quintero Díaz", "DEMO-C-M02-ERROR",
                    "2025-03-12", Etapa.BORRADOR_MIXTO, false),
            new CasoDef("DEMO-M03", "Camille", "Rousseau Petit", (short) 14, "Luis Mendieta Arias", "DEMO-C-M03-2",
                    "2025-03-12", Etapa.REMITIDO, false),
            new CasoDef("DEMO-M04", "Tomás", "Bianchi Greco", (short) 17, "Elisa Barrios Vega", "DEMO-C-M04-2",
                    "2025-04-22", Etapa.OBSERVADO_SUBSANACION, false),
            new CasoDef("DEMO-M05", "Ingrid", "Larsen Moe", (short) 20, "Gabriel Santos Rueda", "DEMO-C-M05-4",
                    "2025-05-14", Etapa.REMITIDO_CADUCADA, false),
            new CasoDef("DEMO-M06", "Mateus", "Ferreira Lima", (short) 21, "Paula Cordero Ruiz", "DEMO-C-M06-2",
                    "2025-06-16", Etapa.APROBADO, false),
            new CasoDef("DEMO-M07", "Ayaka", "Tanaka Mori", (short) 23, "Diego Ponce Salas", "DEMO-C-M07-2",
                    "2025-07-18", Etapa.PRESENTADO, false),
            new CasoDef("DEMO-M08", "Oliver", "Schmidt Braun", (short) 25, "Carla Paredes Nieto", "DEMO-C-M08-2",
                    "2025-08-24", Etapa.PRESENTADO_SUBSANACION, false),
            new CasoDef("DEMO-M09", "Sara", "Haddad Nasser", (short) 26, "Andrés Cuesta Mora", "DEMO-C-M09-2",
                    "2025-09-22", Etapa.CERRADO, false));

    /** Usuario sembrado con su identidad de sesion. */
    private record Actor(UsuarioSesion sesion) {
        UUID id() {
            return sesion.usuarioId();
        }
    }

    private final EjecutorTenant ejecutor;
    private final SemillaCarteraRepositorio carteraRepo;
    private final ClienteRepositorio clientes;
    private final CatalogoRepositorio catalogo;
    private final ExpedienteService expedientes;
    private final FormularioService formularios;
    private final FormularioRepositorio formularioRepo;
    private final DocumentoService documentos;
    private final AdjuntoRepositorio adjuntoRepo;
    private final PoderService poderes;
    private final AutorizacionConsultaRepositorio autorizaciones;
    private final VerificacionService verificaciones;
    private final AplicarVerificacionService comprobaciones;
    private final CaducarComprobacionesService caducidad;
    private final RevisionService revision;
    private final SubsanacionService subsanacion;
    private final SeguimientoService seguimiento;
    private final IntegracionRepositorio integraciones;
    private final AuditoriaService auditoria;

    public SemillaRevision(EjecutorTenant ejecutor, SemillaCarteraRepositorio carteraRepo, ClienteRepositorio clientes,
                           CatalogoRepositorio catalogo, ExpedienteService expedientes, FormularioService formularios,
                           FormularioRepositorio formularioRepo,
                           DocumentoService documentos, AdjuntoRepositorio adjuntoRepo, PoderService poderes,
                           AutorizacionConsultaRepositorio autorizaciones, VerificacionService verificaciones,
                           AplicarVerificacionService comprobaciones, CaducarComprobacionesService caducidad,
                           RevisionService revision, SubsanacionService subsanacion, SeguimientoService seguimiento,
                           IntegracionRepositorio integraciones, AuditoriaService auditoria) {
        this.ejecutor = ejecutor;
        this.carteraRepo = carteraRepo;
        this.clientes = clientes;
        this.catalogo = catalogo;
        this.expedientes = expedientes;
        this.formularios = formularios;
        this.formularioRepo = formularioRepo;
        this.documentos = documentos;
        this.adjuntoRepo = adjuntoRepo;
        this.poderes = poderes;
        this.autorizaciones = autorizaciones;
        this.verificaciones = verificaciones;
        this.comprobaciones = comprobaciones;
        this.caducidad = caducidad;
        this.revision = revision;
        this.subsanacion = subsanacion;
        this.seguimiento = seguimiento;
        this.integraciones = integraciones;
        this.auditoria = auditoria;
    }

    /** Pone los conectores en modo SIMULADO (solo si nadie los configuro) y siembra los casos que falten; devuelve cuantos. */
    public int sembrar(UUID bufeteId, String dominio) {
        ejecutor.comoProveedor(UUID.randomUUID(), () -> {
            for (String entidad : List.of("TE", "CSS", "RP")) {
                integraciones.simularSiNoConfigurado(entidad);
            }
            return null;
        });
        Actor titular = actor(bufeteId, ABOGADO1, dominio, Set.of(Rol.ABOGADO));
        Actor revisor = actor(bufeteId, REVISOR, dominio, Set.of(Rol.ABOGADO, Rol.REVISOR));
        int creados = 0;
        for (CasoDef caso : CASOS) {
            if (como(titular, () -> carteraRepo.clientePorPasaporte(bufeteId, caso.pasaporte())).isPresent()) {
                continue;
            }
            sembrarCaso(bufeteId, titular, revisor, caso);
            creados++;
        }
        if (creados > 0) {
            int total = creados;
            ejecutor.enBufete(bufeteId, null, () -> {
                auditoria.registrar(bufeteId, AuditoriaService.ACTOR_SISTEMA, null, Acciones.SEMILLA_EJECUTADA, "BUFETE",
                        bufeteId, Map.of("origen", "semilla del recorrido piloto Matrimonio", "casos", total));
                return null;
            });
            LOG.info("Semilla del recorrido piloto Matrimonio: {} casos nuevos", total);
        }
        return creados;
    }

    // ===== un caso =====

    private void sembrarCaso(UUID bufete, Actor titular, Actor revisor, CasoDef c) {
        String k = "SEMILLA-" + c.pasaporte() + "-";
        UUID cliente = como(titular, () -> carteraRepo.insertarCliente(bufete, new SemillaCarteraRepositorio.Cliente(c.nombres(),
                c.apellidos(), c.nacionalidad(), c.pasaporte(), null, LocalDate.of(1988, 4, 12)), titular.id()));
        UUID exp = como(titular, () -> expedientes.crear(titular.sesion(), cliente, MATRIMONIO).id());
        poder(bufete, titular, revisor, cliente, c);
        autorizacion(bufete, titular, cliente);
        como(titular, () -> {
            FichaCliente ficha = clientes.buscar(bufete, cliente).orElseThrow();
            Map<String, String> iso = new HashMap<>();
            for (Nacionalidad n : catalogo.nacionalidades()) {
                iso.put(String.valueOf(n.id()), n.iso3());
            }
            Map<String, Object> datos = new java.util.LinkedHashMap<>(DatosDemo.para("MATRIMONIO", ficha,
                    iso.get(String.valueOf(ficha.nacionalidadId())), LocalDate.now(PANAMA), true));
            datos.put("conyuge_nombre", c.conyuge());
            datos.put("conyuge_documento_id", c.docConyuge());
            datos.put("fecha_matrimonio", c.fechaMatrimonio());
            return formularios.guardar(titular.sesion(), exp, datos, formularios.ver(titular.sesion(), exp).version().revision());
        });
        cargarDocumentos(bufete, titular, exp, c.pasaporte(), false);

        switch (c.etapa()) {
            case BORRADOR_NO_COINCIDE -> {
                comprobar(titular, exp, COD_IDENTIDAD, k + "id");   // ultimo digito 1: No coincide
                comprobar(titular, exp, COD_VINCULO, k + "vin");    // dia 10: Desconocido (respuesta nula)
            }
            case BORRADOR_MIXTO -> {
                manual(titular, exp, k + "man");
                comprobar(titular, exp, COD_VINCULO, k + "vin");    // token ERROR: Sin conexion
            }
            default -> avanzar(bufete, titular, revisor, exp, c, k);
        }
    }

    /** Etapas desde "remitido" en adelante: ambas comprobaciones Coincide, revisor asignado y remision. */
    private void avanzar(UUID bufete, Actor titular, Actor revisor, UUID exp, CasoDef c, String k) {
        comprobar(titular, exp, COD_IDENTIDAD, k + "id");
        comprobar(titular, exp, COD_VINCULO, k + "vin");
        como(titular, () -> expedientes.asignarRevisor(titular.sesion(), exp, revisor.id(), expedientes.detalle(titular.sesion(), exp).revision()));
        remitir(titular, exp, k + "rem");
        if (c.etapa() == Etapa.REMITIDO) {
            return;
        }
        if (c.etapa() == Etapa.REMITIDO_CADUCADA) {
            caducarUna(bufete, exp);
            return;
        }
        if (c.etapa() == Etapa.OBSERVADO_SUBSANACION) {
            observar(bufete, titular, revisor, exp, c.pasaporte(), k);
            return;
        }
        aprobar(bufete, revisor, exp, k + "apr");
        if (c.etapa() == Etapa.APROBADO) {
            return;
        }
        // Segundos y no minutos: la presentacion no puede caer en un dia anterior al de la aprobacion (hora de Panama),
        // y con minutos fallaba si la semilla corria justo despues de la medianoche.
        OffsetDateTime base = OffsetDateTime.now().minusSeconds(40);
        actuar(titular, exp, k + "pre", TipoActuacion.PRESENTACION, base, null, "SNM-DEMO-" + c.pasaporte().substring(5), null, false);
        switch (c.etapa()) {
            case PRESENTADO -> {
                actuar(titular, exp, k + "tra", TipoActuacion.EN_TRAMITE, base.plusSeconds(5), null, null,
                        "El SNM confirma que el caso está en trámite (demostración)", false);
                actuar(titular, exp, k + "cit", TipoActuacion.CITA, base.plusSeconds(8), OffsetDateTime.now().plusDays(14)
                        .withHour(9).withMinute(30).withSecond(0).withNano(0), null, "Cita de entrevista (demostración)", false);
            }
            case PRESENTADO_SUBSANACION -> {
                actuar(titular, exp, k + "not", TipoActuacion.NOTIFICACION, base.plusSeconds(6), null, "NOT-DEMO-" + c.pasaporte().substring(5),
                        "El SNM solicita completar el certificado de antecedentes (demostración)", true);
                como(titular, () -> subsanacion.crear(titular.sesion(), exp, expedientes.detalle(titular.sesion(), exp).revision(), k + "sub"));
            }
            case CERRADO -> cerrar(titular, exp, k, base);
            default -> { }
        }
    }

    private void cerrar(Actor titular, UUID exp, String k, OffsetDateTime base) {
        actuar(titular, exp, k + "tra", TipoActuacion.EN_TRAMITE, base.plusSeconds(4), null, null, null, false);
        actuar(titular, exp, k + "cit", TipoActuacion.CITA, base.plusSeconds(6), OffsetDateTime.now().plusDays(1)
                .withHour(10).withMinute(0).withSecond(0).withNano(0), null, "Cita de huellas (demostración)", false);
        actuar(titular, exp, k + "not", TipoActuacion.NOTIFICACION, base.plusSeconds(8), null, "NOT-DEMO-0009",
                "Notificación de resolución (demostración)", false);
        actuar(titular, exp, k + "res", TipoActuacion.RESOLUCION_FAVORABLE, base.plusSeconds(10), null, "RES-DEMO-0009",
                "Resolución favorable (demostración)", false);
        actuar(titular, exp, k + "cie", TipoActuacion.CIERRE, base.plusSeconds(12), null, null, "Se cierra el seguimiento (demostración)", false);
    }

    // ===== pasos =====

    private void poder(UUID bufete, Actor titular, Actor revisor, UUID cliente, CasoDef c) {
        Poder p = como(titular, () -> poderes.registrar(titular.sesion(), cliente, new PoderService.NuevoPoder(null,
                "Trámites migratorios del cliente (demostración)", List.of("PRESENTAR_SOLICITUD", "APORTAR_DOCUMENTOS"),
                LocalDate.now(PANAMA).minusDays(30), null, "DEMO-PODER-" + c.pasaporte())));
        if (!c.poderPendiente()) {
            como(revisor, () -> poderes.decidir(revisor.sesion(), p.id(), true, null, p.revision()));
        }
    }

    private void autorizacion(UUID bufete, Actor titular, UUID cliente) {
        como(titular, () -> {
            LocalDate hoy = LocalDate.now(PANAMA);
            autorizaciones.insertar(new AutorizacionConsultaRepositorio.Nueva(UUID.randomUUID(), bufete, cliente,
                    "Verificar identidad y vínculo civil (demostración)", "Consentimiento informado del titular",
                    autorizaciones.avisoVigente(hoy).orElseThrow().id(), List.of("TE"), titular.id(), IP_DOCUMENTACION, null,
                    hoy.plusDays(300)));
            return null;
        });
    }

    private void cargarDocumentos(UUID bufete, Actor titular, UUID exp, String pasaporte, boolean soloAntecedentes) {
        LocalDate hoy = LocalDate.now(PANAMA);
        como(titular, () -> {
            for (RequisitoCtx r : adjuntoRepo.requisitosDocumentales(bufete, exp)) {
                if (r.adjuntoActivoId() != null || (soloAntecedentes && !DOC_ANTECEDENTES.equals(r.codigo()))) {
                    continue;
                }
                switch (r.codigo()) {
                    case DOC_PASAPORTE -> documentos.subirAdjunto(titular.sesion(), exp, r.requisitoId(),
                            new ArchivoEntrante("pasaporte-" + pasaporte + ".pdf", null,
                                    ArchivosDemo.pdf("Pasaporte " + pasaporte)), hoy.minusYears(1), hoy.plusYears(3));
                    case DOC_CERTIFICADO -> documentos.subirAdjunto(titular.sesion(), exp, r.requisitoId(),
                            new ArchivoEntrante("certificado-matrimonio-" + pasaporte + ".png", null,
                                    ArchivosDemo.png(pasaporte.hashCode() & 0xff)), null, null);
                    case DOC_ANTECEDENTES -> documentos.subirAdjunto(titular.sesion(), exp, r.requisitoId(),
                            new ArchivoEntrante("antecedentes-" + pasaporte + (soloAntecedentes ? "-corregido" : "") + ".pdf",
                                    null, ArchivosDemo.pdf("Antecedentes penales " + pasaporte)), null, null);
                    default -> { }
                }
            }
            return null;
        });
    }

    private void comprobar(Actor titular, UUID exp, String codigoRequisito, String clave) {
        como(titular, () -> comprobaciones.comprobar(titular.sesion(), exp, requisitoVerificacion(titular, exp, codigoRequisito),
                clave));
    }

    private void manual(Actor titular, UUID exp, String clave) {
        como(titular, () -> verificaciones.registrarManual(titular.sesion(), exp, new VerificacionService.Manual(
                requisitoVerificacion(titular, exp, COD_IDENTIDAD), "COINCIDE", "Certificación presencial del Tribunal Electoral (demostración)",
                "TE-CERT-DEMO-0002"), clave));
    }

    private UUID requisitoVerificacion(Actor titular, UUID exp, String codigo) {
        return verificaciones.ver(titular.sesion(), exp).requisitos().stream().filter((RequisitoVerificacion r) -> r.codigo().equals(codigo))
                .findFirst().orElseThrow().requisitoId();
    }

    private void remitir(Actor titular, UUID exp, String clave) {
        como(titular, () -> revision.remitir(titular.sesion(), exp, formularios.ver(titular.sesion(), exp).version().revision(), clave));
    }

    /** El revisor acepta pasaporte y certificado, observa antecedentes y el expediente; el responsable abre la subsanacion. */
    private void observar(UUID bufete, Actor titular, Actor revisor, UUID exp, String pasaporte, String k) {
        como(revisor, () -> {
            for (AdjuntoVista a : adjuntosDeVersionActual(bufete, exp)) {
                if (DOC_ANTECEDENTES.equals(a.requisitoCodigo())) {
                    revision.observar(revisor.sesion(), a.id().toString(), "El certificado de antecedentes está ilegible (demostración)");
                } else {
                    revision.aceptar(revisor.sesion(), a.id().toString());
                }
            }
            return revision.observarExpediente(revisor.sesion(), exp, "Reemplace el certificado de antecedentes (demostración)",
                    expedientes.detalle(revisor.sesion(), exp).revision(), k + "obs");
        });
        como(titular, () -> subsanacion.crear(titular.sesion(), exp, expedientes.detalle(titular.sesion(), exp).revision(), k + "sub"));
        cargarDocumentos(bufete, titular, exp, pasaporte, true);
    }

    private void aprobar(UUID bufete, Actor revisor, UUID exp, String clave) {
        como(revisor, () -> {
            for (AdjuntoVista a : adjuntosDeVersionActual(bufete, exp)) {
                revision.aceptar(revisor.sesion(), a.id().toString());
            }
            return revision.aprobar(revisor.sesion(), exp, expedientes.detalle(revisor.sesion(), exp).revision(), clave);
        });
    }

    private List<AdjuntoVista> adjuntosDeVersionActual(UUID bufete, UUID exp) {
        UUID version = formularioVersion(bufete, exp);
        return adjuntoRepo.deVersion(bufete, version).stream().filter(a -> a.retiradoEn() == null).toList();
    }

    private UUID formularioVersion(UUID bufete, UUID exp) {
        return formularioRepo.versionActual(bufete, exp).orElseThrow().versionId();
    }

    private void actuar(Actor titular, UUID exp, String clave, TipoActuacion tipo, OffsetDateTime fecha, OffsetDateTime cita,
                        String referencia, String detalle, boolean requiereSubsanacion) {
        como(titular, () -> {
            int rev = expedientes.detalle(titular.sesion(), exp).revision();
            return seguimiento.registrar(titular.sesion(), exp, new Solicitud(tipo, fecha.toString(),
                    cita == null ? null : cita.toString(), referencia, detalle, requiereSubsanacion, rev), rev, clave);
        });
    }

    /** Deja vencida una comprobacion (como si hubieran pasado los dias de vigencia) y corre la caducidad. */
    private void caducarUna(UUID bufete, UUID exp) {
        ejecutor.enBufete(bufete, null, () -> {
            carteraRepo.vencerUnaComprobacion(bufete, exp);
            return caducidad.caducar(bufete);
        });
    }

    // ===== infraestructura =====

    private Actor actor(UUID bufeteId, String local, String dominio, Set<Rol> roles) {
        String email = local + "@" + dominio;
        UUID id = ejecutor.enBufete(bufeteId, null, () -> carteraRepo.miembro(bufeteId, email)
                .orElseThrow(() -> new IllegalStateException("Falta el usuario sembrado " + local)));
        return new Actor(new UsuarioSesion(id, bufeteId, false, email, "Semilla " + local, roles));
    }

    /** Ejecuta con la sesion del actor (seguridad + contexto de BD + transaccion), como una peticion real. */
    private <T> T como(Actor a, Supplier<T> trabajo) {
        Authentication anterior = SecurityContextHolder.getContext().getAuthentication();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(a.sesion(), null, List.of()));
        try {
            return ejecutor.enBufete(a.sesion().bufeteId(), a.id(), trabajo);
        } finally {
            SecurityContextHolder.getContext().setAuthentication(anterior);
        }
    }

}
