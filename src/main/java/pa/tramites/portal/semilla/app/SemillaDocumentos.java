package pa.tramites.portal.semilla.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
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
import pa.tramites.portal.documentos.app.DocumentoRepositorio;
import pa.tramites.portal.documentos.app.DocumentoService;
import pa.tramites.portal.documentos.app.IngestaArchivo;
import pa.tramites.portal.documentos.dominio.ArchivoEntrante;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.formularios.app.FormularioRepositorio;
import pa.tramites.portal.formularios.app.FormularioRepositorio.VersionTrabajo;
import pa.tramites.portal.formularios.app.FormularioService;
import pa.tramites.portal.poder.app.AutorizacionConsultaRepositorio;
import pa.tramites.portal.poder.app.PoderRepositorio;
import pa.tramites.portal.poder.dominio.EstadoRepresentacion;
import pa.tramites.portal.poder.dominio.TipoDecision;
import pa.tramites.portal.seguridad.EjecutorTenant;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Formularios, documentos, poderes y autorizaciones de demostracion (perfiles demo/qa) sobre la cartera sembrada. Los
 * formularios y archivos pasan por los servicios REALES (validacion, huella, analisis, triggers, RLS); los poderes se
 * insertan por los repositorios para poder mostrar estados con fechas pasadas (vencido). Todo ficticio, idempotente
 * por clave natural (cliente + modalidad / tipo / estado) y sin credenciales. Las versiones remitidas o aprobadas de la
 * semilla de cartera no llevan datos de formulario porque son inmutables.
 */
@Component
public class SemillaDocumentos {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String ABOGADO1 = "abogado1";
    private static final String ABOGADO2 = "abogado2";
    private static final String REVISOR = "abogado3";
    private static final String MATRIMONIO = "MATRIMONIO";
    private static final String PENSIONADO = "PENSIONADO";
    private static final String SOLVENCIA = "SOLVENCIA";
    private static final String VISA = "VISA_TURISTA";
    private static final String DOC_PASAPORTE = "DOC_PASAPORTE";
    private static final String PASAPORTE = "PASAPORTE";
    private static final String P1 = "DEMO-0001";
    private static final String P2 = "DEMO-0002";
    private static final String P3 = "DEMO-0003";
    private static final String P4 = "DEMO-0004";
    private static final String P9 = "DEMO-0009";
    private static final String P10 = "DEMO-0010";
    private static final String P11 = "DEMO-0011";
    private static final String P12 = "DEMO-0012";
    private static final String IP_DOCUMENTACION = "192.0.2.10";

    /** Usuario sembrado con su identidad de sesion. */
    private record Actor(UsuarioSesion sesion) {
        UUID id() {
            return sesion.usuarioId();
        }
    }

    /** Formulario de demostracion de un expediente. */
    private record FormularioDef(String pasaporte, String modalidad, boolean completo) { }

    /** Poder de demostracion: estado final, vigencia relativa a hoy y si lleva documento. */
    private record PoderDef(String pasaporte, EstadoRepresentacion estado, int desdeDias, Integer hastaDias,
                            boolean conDocumento, String motivo) { }

    /** Autorizacion de consulta de demostracion. */
    private record AutorizacionDef(String pasaporte, List<String> entidades, Integer vigenteDias, String motivoRevocacion) { }

    private static final List<FormularioDef> FORMULARIOS = List.of(
            new FormularioDef(P1, MATRIMONIO, false), new FormularioDef(P2, PENSIONADO, false),
            new FormularioDef(P4, SOLVENCIA, true), new FormularioDef(P9, SOLVENCIA, false),
            new FormularioDef(P10, MATRIMONIO, true), new FormularioDef(P11, VISA, true));

    private static final List<PoderDef> PODERES = List.of(
            new PoderDef(P1, EstadoRepresentacion.APROBADA, -60, 300, true, null),
            new PoderDef(P3, EstadoRepresentacion.EN_REVISION, -2, 365, true, null),
            new PoderDef(P4, EstadoRepresentacion.REVOCADA, -120, 200, false, "Cambio de representación (demostración)"),
            new PoderDef("DEMO-0006", EstadoRepresentacion.APROBADA, -30, null, false, null),
            new PoderDef("DEMO-0007", EstadoRepresentacion.APROBADA, -400, -20, false, null),
            new PoderDef("DEMO-0008", EstadoRepresentacion.RECHAZADA, -5, 365, false,
                    "Falta la firma del otorgante (demostración)"),
            new PoderDef(P12, EstadoRepresentacion.APROBADA, -10, 180, true, null));

    private static final List<AutorizacionDef> AUTORIZACIONES = List.of(
            new AutorizacionDef(P1, List.of("TE"), 300, null),
            new AutorizacionDef(P3, List.of("TE", "CSS"), 100, "El titular retiró su autorización (demostración)"),
            new AutorizacionDef(P4, List.of("TE"), -15, null),
            new AutorizacionDef(P12, List.of("TE", "RP"), null, null));

    private final EjecutorTenant ejecutor;
    private final SemillaCarteraRepositorio carteraRepo;
    private final FormularioService formularios;
    private final FormularioRepositorio formularioRepo;
    private final DocumentoService documentos;
    private final DocumentoRepositorio documentoRepo;
    private final AdjuntoRepositorio adjuntoRepo;
    private final IngestaArchivo ingesta;
    private final PoderRepositorio poderes;
    private final AutorizacionConsultaRepositorio autorizaciones;
    private final ClienteRepositorio clientes;
    private final CatalogoRepositorio catalogo;
    private final AuditoriaService auditoria;
    private final ObjectMapper mapper;

    public SemillaDocumentos(EjecutorTenant ejecutor, SemillaCarteraRepositorio carteraRepo, FormularioService formularios,
                             FormularioRepositorio formularioRepo, DocumentoService documentos,
                             DocumentoRepositorio documentoRepo, AdjuntoRepositorio adjuntoRepo, IngestaArchivo ingesta,
                             PoderRepositorio poderes, AutorizacionConsultaRepositorio autorizaciones,
                             ClienteRepositorio clientes, CatalogoRepositorio catalogo, AuditoriaService auditoria,
                             ObjectMapper mapper) {
        this.ejecutor = ejecutor;
        this.carteraRepo = carteraRepo;
        this.formularios = formularios;
        this.formularioRepo = formularioRepo;
        this.documentos = documentos;
        this.documentoRepo = documentoRepo;
        this.adjuntoRepo = adjuntoRepo;
        this.ingesta = ingesta;
        this.poderes = poderes;
        this.autorizaciones = autorizaciones;
        this.clientes = clientes;
        this.catalogo = catalogo;
        this.auditoria = auditoria;
        this.mapper = mapper;
    }

    /** Siembra lo que falte en el bufete principal; devuelve cuantos elementos nuevos creo. */
    public int sembrar(UUID bufeteId, String dominio) {
        Map<String, Actor> actores = new HashMap<>();
        actores.put(ABOGADO1, actor(bufeteId, ABOGADO1, dominio, Set.of(Rol.ABOGADO)));
        actores.put(ABOGADO2, actor(bufeteId, ABOGADO2, dominio, Set.of(Rol.ABOGADO)));
        actores.put(REVISOR, actor(bufeteId, REVISOR, dominio, Set.of(Rol.ABOGADO, Rol.REVISOR)));
        int creados = 0;
        for (FormularioDef f : FORMULARIOS) {
            creados += formulario(bufeteId, titularDe(f.pasaporte(), actores), f);
        }
        creados += archivos(bufeteId, actores);
        for (PoderDef p : PODERES) {
            creados += poder(bufeteId, titularDe(p.pasaporte(), actores), actores.get(REVISOR), p);
        }
        for (AutorizacionDef a : AUTORIZACIONES) {
            creados += autorizacion(bufeteId, titularDe(a.pasaporte(), actores), a);
        }
        if (creados > 0) {
            int total = creados;
            ejecutor.enBufete(bufeteId, null, () -> {
                auditoria.registrar(bufeteId, AuditoriaService.ACTOR_SISTEMA, null, Acciones.SEMILLA_EJECUTADA, "BUFETE",
                        bufeteId, Map.of("origen", "semilla de formularios, documentos y poderes", "registros", total));
                return null;
            });
        }
        return creados;
    }

    private Actor actor(UUID bufeteId, String local, String dominio, Set<Rol> roles) {
        String email = local + "@" + dominio;
        UUID id = ejecutor.enBufete(bufeteId, null, () -> carteraRepo.miembro(bufeteId, email)
                .orElseThrow(() -> new IllegalStateException("Falta el usuario sembrado " + local)));
        return new Actor(new UsuarioSesion(id, bufeteId, false, email, "Semilla " + local, roles));
    }

    /** Los clientes DEMO-0001..0006 son de abogado1; los demas, de abogado2 (cartera sembrada). */
    private static Actor titularDe(String pasaporte, Map<String, Actor> actores) {
        int n = Integer.parseInt(pasaporte.substring(pasaporte.length() - 4));
        return actores.get(n <= 6 ? ABOGADO1 : ABOGADO2);
    }

    /** Ejecuta con la sesion del actor (seguridad + contexto de BD), como lo haria una peticion real. */
    private <T> T como(Actor a, Supplier<T> trabajo) {
        Authentication anterior = SecurityContextHolder.getContext().getAuthentication();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(a.sesion(), null, List.of()));
        try {
            return ejecutor.enBufete(a.sesion().bufeteId(), a.id(), trabajo);
        } finally {
            SecurityContextHolder.getContext().setAuthentication(anterior);
        }
    }

    private Optional<UUID> cliente(UUID bufeteId, String pasaporte) {
        return carteraRepo.clientePorPasaporte(bufeteId, pasaporte);
    }

    // ===== formularios =====

    private int formulario(UUID bufeteId, Actor titular, FormularioDef def) {
        return como(titular, () -> {
            UUID cliente = cliente(bufeteId, def.pasaporte()).orElse(null);
            UUID expediente = cliente == null ? null : carteraRepo.expediente(bufeteId, cliente, def.modalidad()).orElse(null);
            if (expediente == null) {
                return 0;
            }
            VersionTrabajo v = formularioRepo.versionActual(bufeteId, expediente).orElseThrow();
            if (!"{}".equals(v.datosJson().replaceAll("\\s", "")) || v.estado() != EstadoVersion.BORRADOR) {
                return 0;
            }
            FichaCliente ficha = clientes.buscar(bufeteId, cliente).orElseThrow();
            Map<String, String> iso = new HashMap<>();
            for (Nacionalidad n : catalogo.nacionalidades()) {
                iso.put(String.valueOf(n.id()), n.iso3());
            }
            Map<String, Object> datos = DatosDemo.para(def.modalidad(), ficha, iso.get(String.valueOf(ficha.nacionalidadId())),
                    LocalDate.now(PANAMA), def.completo());
            formularios.guardar(titular.sesion(), expediente, datos, v.revision());
            return 1;
        });
    }

    // ===== archivos =====

    private int archivos(UUID bufeteId, Map<String, Actor> actores) {
        LocalDate hoy = LocalDate.now(PANAMA);
        Actor a1 = actores.get(ABOGADO1);
        Actor a2 = actores.get(ABOGADO2);
        int n = 0;
        n += adjunto(bufeteId, a1, P1, MATRIMONIO, DOC_PASAPORTE, "pasaporte.pdf", ArchivosDemo.pdf("Pasaporte (ficticio)"),
                hoy.minusYears(1), hoy.plusYears(2));
        n += adjunto(bufeteId, a1, P1, MATRIMONIO, "DOC_CERT_MATRIMONIO", "certificado-matrimonio.png", ArchivosDemo.png(70),
                null, null);
        n += adjunto(bufeteId, a2, P10, MATRIMONIO, DOC_PASAPORTE, "pasaporte-vencido.pdf",
                ArchivosDemo.pdf("Pasaporte vencido (ficticio)"), hoy.minusYears(6), hoy.minusDays(10));
        n += adjunto(bufeteId, a2, P11, VISA, "DOC_ITINERARIO", "itinerario.pdf",
                ArchivosDemo.pdfConContenidoActivo("Itinerario con contenido activo (demostración de cuarentena)"), null, null);
        n += repositorio(bufeteId, a1, P2, "ANTECEDENTES_PENALES", "antecedentes.pdf", ArchivosDemo.pdf("Antecedentes (ficticio)"),
                EstadoSeguridad.DISPONIBLE);
        n += repositorio(bufeteId, a1, P2, "OTRO", "archivo-rechazado.pdf",
                ArchivosDemo.pdfConFirmaDePrueba("Archivo con firma de prueba"), EstadoSeguridad.RECHAZADO);
        n += repositorio(bufeteId, a2, P9, PASAPORTE, "pasaporte-lucas.pdf", ArchivosDemo.pdf("Pasaporte reutilizable (ficticio)"),
                EstadoSeguridad.DISPONIBLE);
        n += reutilizar(bufeteId, a2, P9, SOLVENCIA, DOC_PASAPORTE);
        return n;
    }

    private int adjunto(UUID bufeteId, Actor actor, String pasaporte, String modalidad, String codigoRequisito,
                        String nombre, byte[] contenido, LocalDate emitido, LocalDate vence) {
        return como(actor, () -> {
            UUID expediente = expediente(bufeteId, pasaporte, modalidad);
            RequisitoCtx req = requisito(bufeteId, expediente, codigoRequisito);
            if (req == null || req.adjuntoActivoId() != null) {
                return 0;
            }
            documentos.subirAdjunto(actor.sesion(), expediente, req.requisitoId(),
                    new ArchivoEntrante(nombre, null, contenido), emitido, vence);
            return 1;
        });
    }

    private int repositorio(UUID bufeteId, Actor actor, String pasaporte, String tipo, String nombre, byte[] contenido,
                            EstadoSeguridad esperado) {
        return como(actor, () -> {
            UUID cliente = cliente(bufeteId, pasaporte).orElse(null);
            if (cliente == null || !documentoRepo.listar(bufeteId, new DocumentoRepositorio.Filtro(cliente, tipo, esperado,
                    List.of()), 0, 1).isEmpty()) {
                return 0;
            }
            LocalDate vence = esperado == EstadoSeguridad.DISPONIBLE && PASAPORTE.equals(tipo)
                    ? LocalDate.now(PANAMA).plusYears(1) : null;
            documentos.subirACliente(actor.sesion(), cliente, tipo, new ArchivoEntrante(nombre, null, contenido), null, vence);
            return 1;
        });
    }

    private int reutilizar(UUID bufeteId, Actor actor, String pasaporte, String modalidad, String codigoRequisito) {
        return como(actor, () -> {
            UUID cliente = cliente(bufeteId, pasaporte).orElse(null);
            UUID expediente = cliente == null ? null : carteraRepo.expediente(bufeteId, cliente, modalidad).orElse(null);
            RequisitoCtx req = expediente == null ? null : requisito(bufeteId, expediente, codigoRequisito);
            if (req == null || req.adjuntoActivoId() != null) {
                return 0;
            }
            var candidatos = documentoRepo.listar(bufeteId, new DocumentoRepositorio.Filtro(cliente, PASAPORTE,
                    EstadoSeguridad.DISPONIBLE, List.of()), 0, 1);
            if (candidatos.isEmpty()) {
                return 0;
            }
            documentos.reutilizar(actor.sesion(), expediente, req.requisitoId(), candidatos.get(0).id());
            return 1;
        });
    }

    private UUID expediente(UUID bufeteId, String pasaporte, String modalidad) {
        UUID cliente = cliente(bufeteId, pasaporte).orElseThrow();
        return carteraRepo.expediente(bufeteId, cliente, modalidad).orElseThrow();
    }

    private RequisitoCtx requisito(UUID bufeteId, UUID expediente, String codigo) {
        return adjuntoRepo.requisitosDocumentales(bufeteId, expediente).stream()
                .filter(r -> r.codigo().equals(codigo)).findFirst().orElse(null);
    }

    // ===== poderes =====

    private int poder(UUID bufeteId, Actor abogado, Actor revisor, PoderDef def) {
        return como(abogado, () -> {
            UUID cliente = cliente(bufeteId, def.pasaporte()).orElse(null);
            if (cliente == null || !poderes.deCliente(bufeteId, cliente).isEmpty()) {
                return 0;
            }
            LocalDate hoy = LocalDate.now(PANAMA);
            UUID id = UUID.randomUUID();
            poderes.insertar(new PoderRepositorio.Nuevo(id, bufeteId, cliente, abogado.id(),
                    "Trámites migratorios del cliente (demostración)", List.of("PRESENTAR_SOLICITUD", "APORTAR_DOCUMENTOS"),
                    hoy.plusDays(def.desdeDias()), def.hastaDias() == null ? null : hoy.plusDays(def.hastaDias()),
                    "DEMO-PODER-" + def.pasaporte(), abogado.id()));
            if (def.conDocumento()) {
                byte[] contenido = ArchivosDemo.pdf("Poder de representación (ficticio)");
                short tipo = documentoRepo.tipoDocumentoId("PODER_REPRESENTACION").orElseThrow();
                IngestaArchivo.Salida s = ingesta.recibir(new IngestaArchivo.Entrada(abogado.sesion(), cliente, tipo,
                        new ArchivoEntrante("poder.pdf", null, contenido), hoy.plusDays(def.desdeDias()), null, null, 1));
                poderes.fijarDocumento(bufeteId, id, s.documentoId(), 1);
            }
            // fijar el documento incrementa la revision del poder
            resolverPoder(bufeteId, id, abogado, revisor, def, def.conDocumento() ? 2 : 1);
            return 1;
        });
    }

    private void resolverPoder(UUID bufeteId, UUID id, Actor abogado, Actor revisor, PoderDef def, int revision) {
        switch (def.estado()) {
            case EN_REVISION -> { }
            case RECHAZADA -> {
                poderes.insertarDecision(bufeteId, id, revisor.id(), TipoDecision.RECHAZADO.name(), def.motivo(), null);
                poderes.cambiarEstado(bufeteId, id, EstadoRepresentacion.RECHAZADA, revision);
            }
            case APROBADA, REVOCADA -> {
                poderes.insertarDecision(bufeteId, id, revisor.id(), TipoDecision.APROBADO.name(), null, evidencia(def));
                poderes.cambiarEstado(bufeteId, id, EstadoRepresentacion.APROBADA, revision);
                if (def.estado() == EstadoRepresentacion.REVOCADA) {
                    poderes.insertarDecision(bufeteId, id, abogado.id(), TipoDecision.REVOCADO.name(), def.motivo(), null);
                    poderes.revocar(bufeteId, id, abogado.id(), def.motivo(), revision + 1);
                }
            }
        }
    }

    private String evidencia(PoderDef def) {
        try {
            return mapper.writeValueAsString(Map.of("referenciaDocumental", "DEMO-PODER-" + def.pasaporte()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    // ===== autorizaciones de consulta =====

    private int autorizacion(UUID bufeteId, Actor abogado, AutorizacionDef def) {
        return como(abogado, () -> {
            UUID cliente = cliente(bufeteId, def.pasaporte()).orElse(null);
            if (cliente == null || !autorizaciones.deCliente(bufeteId, cliente).isEmpty()) {
                return 0;
            }
            LocalDate hoy = LocalDate.now(PANAMA);
            UUID id = UUID.randomUUID();
            UUID aviso = autorizaciones.avisoVigente(hoy).orElseThrow().id();
            autorizaciones.insertar(new AutorizacionConsultaRepositorio.Nueva(id, bufeteId, cliente,
                    "Verificar identidad y vínculo del solicitante (demostración)", "Consentimiento informado del titular",
                    aviso, def.entidades(), abogado.id(), IP_DOCUMENTACION, null,
                    def.vigenteDias() == null ? null : hoy.plusDays(def.vigenteDias())));
            if (def.motivoRevocacion() != null) {
                autorizaciones.revocar(bufeteId, id, abogado.id(), def.motivoRevocacion());
            }
            return 1;
        });
    }
}
