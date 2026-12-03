package pa.tramites.portal.documentos.app;

import java.util.Objects;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.clientes.dominio.NormalizadorIdentidad;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.config.AppProperties;
import pa.tramites.portal.documentos.app.AdjuntoRepositorio.AdjuntoCtx;
import pa.tramites.portal.documentos.app.AdjuntoRepositorio.RequisitoCtx;
import pa.tramites.portal.documentos.dominio.ArchivoEntrante;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.AdjuntoVista;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.AdjuntosExpediente;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.DocumentoVista;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.Limites;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.RequisitoAdjuntos;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.ResultadoSubida;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.TipoPermitido;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.VersionDocumento;
import pa.tramites.portal.documentos.dominio.EstadoAdjunto;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.documentos.dominio.OrigenAdjunto;
import pa.tramites.portal.documentos.dominio.TiposAdmitidos;
import pa.tramites.portal.expedientes.app.PreparacionExpediente;
import pa.tramites.portal.expedientes.app.PreparacionExpediente.Contexto;
import pa.tramites.portal.expedientes.dominio.EstadoRequisito;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.formularios.app.FormularioRepositorio;
import pa.tramites.portal.formularios.app.FormularioRepositorio.VersionTrabajo;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.NivelAcceso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Documentos y adjuntos (DOC-01..09, 11, 12, 15; HU-058..069). Un documento es del CLIENTE (y del bufete); un adjunto lo
 * vincula a un requisito de una version en BORRADOR. Subir deja el adjunto EN_REVISION con coincidencia nula; reemplazar
 * reinicia la revision; retirar solo es posible en borrador; reutilizar valida cliente, tipo, estado de seguridad y
 * vigencia. Los permisos se deciden por la relacion con el caso / cliente / documento (404 uniforme si no hay).
 */
@Service
@Transactional
public class DocumentoService {

    private static final String OBJ_ADJUNTO = "ADJUNTO";
    private static final String OBJ_DOCUMENTO = "DOCUMENTO";
    private static final String C_EXPEDIENTE = "expedienteId";
    private static final String C_DOCUMENTO = "documentoId";
    private static final String C_REQUISITO = "requisito";
    private static final String C_TIPO = "tipoDocumento";
    private static final String NIVEL_CLIENTE = "CLIENTE";
    private static final String NIVEL_EXPEDIENTE = "EXPEDIENTE";

    /** Cambios de catalogacion (DOC-07); {@code limpiarVence} borra el vencimiento declarado. */
    public record Catalogacion(String tipoDocumento, LocalDate emitidoEn, LocalDate venceEn, boolean limpiarVence) { }

    private final PreparacionExpediente preparacion;
    private final AutorizacionRecurso autorizacion;
    private final DocumentoRepositorio documentos;
    private final AdjuntoRepositorio adjuntos;
    private final IngestaArchivo ingesta;
    private final FormularioRepositorio formularios;
    private final AuditoriaService auditoria;
    private final ValidadorArchivo validador;
    private final AppProperties props;
    private final HuellaService huella;

    public DocumentoService(PreparacionExpediente preparacion, AutorizacionRecurso autorizacion,
                            DocumentoRepositorio documentos, AdjuntoRepositorio adjuntos, IngestaArchivo ingesta,
                            FormularioRepositorio formularios, AuditoriaService auditoria, ValidadorArchivo validador,
                            AppProperties props, HuellaService huella) {
        this.huella = huella;
        this.preparacion = preparacion;
        this.autorizacion = autorizacion;
        this.documentos = documentos;
        this.adjuntos = adjuntos;
        this.ingesta = ingesta;
        this.formularios = formularios;
        this.auditoria = auditoria;
        this.validador = validador;
        this.props = props;
    }

    // ===== DOC-01 =====

    public ResultadoSubida subirAdjunto(UsuarioSesion u, UUID expedienteId, UUID requisitoId, ArchivoEntrante archivo,
                                        LocalDate emitidoEn, LocalDate venceEn) {
        Contexto ctx = preparacion.preparacion(u, expedienteId, Permiso.ADJUNTAR_DOCUMENTOS);
        RequisitoCtx req = adjuntos.requisito(ctx.bufeteId(), expedienteId, requisitoId).orElseThrow(ApiException::noEncontrado);
        exigirAdjuntable(req);
        if (req.adjuntoActivoId() != null) {
            throw ApiException.conflicto("REQUISITO_YA_TIENE_ADJUNTO",
                    "El requisito ya tiene un archivo: use reemplazar o retírelo primero.");
        }
        validarFechas(emitidoEn, venceEn);
        exigirArchivoUnicoEnExpediente(ctx.bufeteId(), req, archivo, null);
        IngestaArchivo.Salida s = ingesta.recibir(new IngestaArchivo.Entrada(u, req.clienteId(), req.tipoDocumentoId(),
                archivo, emitidoEn, venceEn, null, 1));
        return vincular(u, ctx.bufeteId(), req, s, OrigenAdjunto.CARGA_NUEVA, null);
    }

    // ===== DOC-03 =====

    public ResultadoSubida reemplazar(UsuarioSesion u, UUID adjuntoId, ArchivoEntrante archivo, LocalDate emitidoEn,
                                      LocalDate venceEn) {
        UUID bufete = autorizacion.bufeteDeSesion();
        AdjuntoCtx a = adjuntos.visible(bufete, adjuntoId).orElseThrow(ApiException::noEncontrado);
        preparacion.preparacion(u, a.adjunto().expedienteId(), Permiso.ADJUNTAR_DOCUMENTOS);
        exigirBorradorActivo(a);
        validarFechas(emitidoEn, venceEn);
        RequisitoCtx req = adjuntos.requisito(bufete, a.adjunto().expedienteId(), a.adjunto().requisitoId())
                .orElseThrow(ApiException::noEncontrado);
        exigirAdjuntable(req);
        exigirArchivoUnicoEnExpediente(bufete, req, archivo, null);
        DocumentoVista anterior = documentos.buscar(bufete, a.documentoId()).orElseThrow(ApiException::noEncontrado);
        IngestaArchivo.Salida s = ingesta.recibir(new IngestaArchivo.Entrada(u, a.clienteId(), a.tipoDocumentoId(), archivo,
                emitidoEn, venceEn, anterior.id(), anterior.versionDoc() + 1));
        if (s.estado() == EstadoSeguridad.RECHAZADO) {
            return vincular(u, bufete, req, s, OrigenAdjunto.CARGA_NUEVA, null);
        }
        adjuntos.cambiarEstado(bufete, adjuntoId, EstadoAdjunto.RETIRADO, u.usuarioId(), "Reemplazado por un archivo nuevo");
        ResultadoSubida r = vincular(u, bufete, req, s, OrigenAdjunto.CARGA_NUEVA, adjuntoId);
        auditoria.registrarDe(u, Acciones.ADJUNTO_REEMPLAZADO, OBJ_ADJUNTO, adjuntoId,
                Map.of("nuevo", r.adjunto().id().toString(), C_EXPEDIENTE, a.adjunto().expedienteId().toString()));
        return r;
    }

    // ===== DOC-04 =====

    public AdjuntoVista retirar(UsuarioSesion u, UUID adjuntoId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        AdjuntoCtx a = adjuntos.visible(bufete, adjuntoId).orElseThrow(ApiException::noEncontrado);
        preparacion.preparacion(u, a.adjunto().expedienteId(), Permiso.ADJUNTAR_DOCUMENTOS);
        if (a.versionEstado() != EstadoVersion.BORRADOR) {
            throw ApiException.conflicto("RETIRO_VERSION_REMITIDA",
                    "No se retira un adjunto de una versión ya remitida; el historial se conserva.");
        }
        exigirBorradorActivo(a);
        adjuntos.cambiarEstado(bufete, adjuntoId, EstadoAdjunto.RETIRADO, u.usuarioId(), null);
        auditoria.registrarDe(u, Acciones.ADJUNTO_RETIRADO, OBJ_ADJUNTO, adjuntoId,
                Map.of(C_EXPEDIENTE, a.adjunto().expedienteId().toString(), C_REQUISITO, a.adjunto().requisitoCodigo()));
        return adjuntos.buscar(bufete, adjuntoId).orElseThrow(ApiException::noEncontrado);
    }

    // ===== DOC-05 =====

    @Transactional(readOnly = true)
    public AdjuntosExpediente adjuntos(UsuarioSesion u, UUID expedienteId) {
        Contexto ctx = preparacion.lectura(expedienteId);
        VersionTrabajo v = formularios.versionActual(ctx.bufeteId(), expedienteId).orElseThrow(ApiException::noEncontrado);
        List<AdjuntoVista> todos = adjuntos.deVersion(ctx.bufeteId(), v.versionId());
        Map<UUID, EstadoRequisito> estados = new LinkedHashMap<>();
        formularios.requisitos(ctx.bufeteId(), v.versionId()).forEach(f -> estados.put(f.requisitoId(), f.estado()));
        List<RequisitoAdjuntos> lista = new ArrayList<>();
        for (RequisitoCtx r : adjuntos.requisitosDocumentales(ctx.bufeteId(), expedienteId)) {
            List<AdjuntoVista> propios = todos.stream().filter(a -> a.requisitoId().equals(r.requisitoId())).toList();
            AdjuntoVista activo = propios.stream().filter(a -> a.estado() != EstadoAdjunto.RETIRADO).findFirst().orElse(null);
            List<AdjuntoVista> historial = propios.stream().filter(a -> a.estado() == EstadoAdjunto.RETIRADO).toList();
            lista.add(new RequisitoAdjuntos(r.requisitoId(), r.codigo(), r.nombre(), r.tipo(), true, r.aplica(),
                    estados.getOrDefault(r.requisitoId(), EstadoRequisito.SIN_EVIDENCIA), r.tipoDocumentoCodigo(),
                    r.exigeVigencia(), activo, historial));
        }
        boolean editable = v.estado() == EstadoVersion.BORRADOR
                && preparacion.puedePreparar(u, ctx, Permiso.ADJUNTAR_DOCUMENTOS);
        return new AdjuntosExpediente(expedienteId, v.versionId(), v.numero(), v.estado(), editable, lista);
    }

    // ===== DOC-06 =====

    @Transactional(readOnly = true)
    public Pagina<DocumentoVista> deCliente(UsuarioSesion u, UUID clienteId, String tipo, EstadoSeguridad estado, String q,
                                            int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelCliente(clienteId);
        return listar(bufete, new DocumentoRepositorio.Filtro(clienteId, vacioANulo(tipo), estado,
                List.of(NormalizadorIdentidad.tokens(q))), pagina, tamano);
    }

    // ===== DOC-11 =====

    @Transactional(readOnly = true)
    public Pagina<DocumentoVista> historial(UsuarioSesion u, UUID clienteId, String tipo, EstadoSeguridad estado, String q,
                                            int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        if (!u.tieneRol(Rol.ABOGADO) && !u.tieneRol(Rol.ASISTENTE) && !u.tieneRol(Rol.REVISOR)) {
            throw ApiException.prohibido("Su rol no consulta archivos; use las vistas minimizadas del bufete.");
        }
        return listar(bufete, new DocumentoRepositorio.Filtro(clienteId, vacioANulo(tipo), estado,
                List.of(NormalizadorIdentidad.tokens(q))), pagina, tamano);
    }

    // ===== DOC-07 =====

    public DocumentoVista catalogar(UsuarioSesion u, UUID documentoId, Catalogacion cambios) {
        UUID bufete = autorizacion.bufeteDeSesion();
        DocumentoVista d = documentos.visible(bufete, documentoId).orElseThrow(ApiException::noEncontrado);
        if (!NIVEL_CLIENTE.equals(d.nivel()) && !NIVEL_EXPEDIENTE.equals(d.nivel())) {
            throw ApiException.prohibido("Su relación con el documento no permite catalogarlo.");
        }
        Short tipoId = null;
        if (cambios.tipoDocumento() != null && !cambios.tipoDocumento().equals(d.tipo().codigo())) {
            if (d.usos() > 0) {
                throw ApiException.conflicto("DOCUMENTO_EN_USO",
                        "El tipo no cambia mientras el documento esté adjunto a un requisito.");
            }
            tipoId = documentos.tipoDocumentoId(cambios.tipoDocumento()).orElseThrow(() -> ApiException.invalido(
                    "TIPO_DOCUMENTO_INVALIDO", "El tipo de documento indicado no existe.",
                    List.of(new ApiException.Campo(C_TIPO, "No existe"))));
        }
        LocalDate emitido = cambios.emitidoEn() != null ? cambios.emitidoEn() : d.emitidoEn();
        LocalDate vence = venceFinal(cambios, d);
        validarFechas(emitido, vence);
        documentos.catalogar(bufete, documentoId, tipoId, emitido, vence);
        int cambiados = adjuntos.sincronizarVigencia(bufete, documentoId);
        auditoria.registrarDe(u, Acciones.DOCUMENTO_CATALOGADO, OBJ_DOCUMENTO, documentoId,
                Map.of("tipoCambiado", tipoId != null, "adjuntosActualizados", cambiados));
        return documentos.buscar(bufete, documentoId).orElseThrow(ApiException::noEncontrado);
    }

    // ===== DOC-08 =====

    public ResultadoSubida reutilizar(UsuarioSesion u, UUID expedienteId, UUID requisitoId, UUID documentoId) {
        Objects.requireNonNull(documentoId, C_DOCUMENTO);
        Contexto ctx = preparacion.preparacion(u, expedienteId, Permiso.ADJUNTAR_DOCUMENTOS);
        RequisitoCtx req = adjuntos.requisito(ctx.bufeteId(), expedienteId, requisitoId).orElseThrow(ApiException::noEncontrado);
        exigirAdjuntable(req);
        if (req.adjuntoActivoId() != null) {
            throw ApiException.conflicto("REQUISITO_YA_TIENE_ADJUNTO",
                    "El requisito ya tiene un archivo: use reemplazar o retírelo primero.");
        }
        DocumentoVista d = documentos.visible(ctx.bufeteId(), documentoId).orElseThrow(ApiException::noEncontrado);
        exigirArchivoUnicoEnExpediente(ctx.bufeteId(), req, null, documentoId);
        if (!NIVEL_CLIENTE.equals(d.nivel()) && !NIVEL_EXPEDIENTE.equals(d.nivel())) {
            throw ApiException.prohibido("Su relación con el documento no permite reutilizarlo.");
        }
        if (!d.clienteId().equals(req.clienteId())) {
            throw ApiException.invalido("DOCUMENTO_DE_OTRO_CLIENTE", "Solo se reutilizan documentos del mismo cliente.");
        }
        if (d.estadoSeguridad() != EstadoSeguridad.DISPONIBLE) {
            throw ApiException.conflicto("DOCUMENTO_NO_DISPONIBLE", "El documento no está disponible (cuarentena o rechazado).");
        }
        if (!d.tipo().codigo().equals(req.tipoDocumentoCodigo())) {
            throw ApiException.invalido("TIPO_DOCUMENTO_NO_COINCIDE",
                    "El documento es de otro tipo que el que pide el requisito.");
        }
        if (d.vencido()) {
            throw ApiException.invalido("DOCUMENTO_VENCIDO", "El documento está vencido; no puede reutilizarse.");
        }
        if (req.exigeVigencia() && d.venceEfectivo() == null) {
            throw ApiException.invalido("VIGENCIA_REQUERIDA",
                    "El requisito exige vigencia: catalogue primero la fecha de vencimiento del documento.");
        }
        IngestaArchivo.Salida s = new IngestaArchivo.Salida(documentoId, EstadoSeguridad.DISPONIBLE, null, null);
        ResultadoSubida r = vincular(u, ctx.bufeteId(), req, s, OrigenAdjunto.REUTILIZADO, null);
        auditoria.registrarDe(u, Acciones.ADJUNTO_REUTILIZADO, OBJ_ADJUNTO, r.adjunto().id(),
                Map.of(C_DOCUMENTO, documentoId.toString(), C_EXPEDIENTE, expedienteId.toString()));
        return r;
    }

    // ===== DOC-09 =====

    @Transactional(readOnly = true)
    public List<VersionDocumento> versiones(UsuarioSesion u, UUID documentoId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        documentos.visible(bufete, documentoId).orElseThrow(ApiException::noEncontrado);
        return documentos.cadena(bufete, documentoId).stream()
                .map(d -> new VersionDocumento(d, documentos.usos(bufete, d.id()))).toList();
    }

    // ===== DOC-12 =====

    @Transactional(readOnly = true)
    public Limites limites() {
        autorizacion.bufeteDeSesion();
        List<TipoPermitido> tipos = validador.mimesPermitidos().stream()
                .map(m -> new TipoPermitido(m, TiposAdmitidos.extensiones(m), TiposAdmitidos.etiqueta(m))).toList();
        long mb = validador.maxBytes() / (1024 * 1024);
        return new Limites(validador.maxBytes(), mb, tipos, props.documentos().analizador(),
                props.documentos().maxPaqueteBytes());
    }

    // ===== DOC-15 (extension): repositorio documental del cliente =====

    public ResultadoSubida subirACliente(UsuarioSesion u, UUID clienteId, String tipoCodigo, ArchivoEntrante archivo,
                                         LocalDate emitidoEn, LocalDate venceEn) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(clienteId);
        autorizacion.exigir(Permiso.ADJUNTAR_DOCUMENTOS);
        if (!nivel.fichaCompleta()) {
            throw ApiException.prohibido("Su relación con el cliente no permite subir documentos a su repositorio.");
        }
        short tipoId = documentos.tipoDocumentoId(tipoCodigo == null ? "" : tipoCodigo.trim()).orElseThrow(
                () -> ApiException.invalido("TIPO_DOCUMENTO_INVALIDO", "El tipo de documento indicado no existe.",
                        List.of(new ApiException.Campo(C_TIPO, "Obligatorio y existente"))));
        validarFechas(emitidoEn, venceEn);
        IngestaArchivo.Salida s = ingesta.recibir(new IngestaArchivo.Entrada(u, clienteId, tipoId, archivo, emitidoEn,
                venceEn, null, 1));
        DocumentoVista d = documentos.buscar(bufete, s.documentoId()).orElseThrow(ApiException::noEncontrado);
        return new ResultadoSubida(d, null, s.estado() == EstadoSeguridad.RECHAZADO, s.motivo(), s.duplicadoDe());
    }

    // ===== internos =====

    /** Crea el adjunto (si el archivo no fue rechazado), sincroniza vigencia y arma la respuesta. */
    private ResultadoSubida vincular(UsuarioSesion u, UUID bufete, RequisitoCtx req, IngestaArchivo.Salida s,
                                     OrigenAdjunto origen, UUID reemplazaAdjuntoId) {
        DocumentoVista doc = documentos.buscar(bufete, s.documentoId()).orElseThrow(ApiException::noEncontrado);
        if (s.estado() == EstadoSeguridad.RECHAZADO) {
            return new ResultadoSubida(doc, null, true, s.motivo(), s.duplicadoDe());
        }
        UUID id = UUID.randomUUID();
        adjuntos.insertar(new AdjuntoRepositorio.Nuevo(id, bufete, req.versionId(), req.requisitoId(), s.documentoId(),
                origen, reemplazaAdjuntoId, u.usuarioId()));
        formularios.registrarPreparador(bufete, req.versionId(), u.usuarioId());
        if (adjuntos.sincronizarVigencia(bufete, s.documentoId()) > 0) {
            auditoria.registrarDe(u, Acciones.ADJUNTO_VENCIDO, OBJ_ADJUNTO, id, Map.of(C_DOCUMENTO, s.documentoId().toString()));
        }
        auditoria.registrarDe(u, Acciones.ADJUNTO_CREADO, OBJ_ADJUNTO, id,
                Map.of(C_EXPEDIENTE, req.expedienteId().toString(), C_REQUISITO, req.codigo(), "origen", origen.name()));
        AdjuntoVista vista = adjuntos.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        return new ResultadoSubida(doc, vista, false, null, s.duplicadoDe());
    }

    private static LocalDate venceFinal(Catalogacion cambios, DocumentoVista d) {
        if (cambios.limpiarVence()) {
            return null;
        }
        return cambios.venceEn() != null ? cambios.venceEn() : d.venceEn();
    }

    private static void exigirAdjuntable(RequisitoCtx req) {
        if (!"DOCUMENTO".equals(req.tipo())) {
            throw ApiException.invalido("REQUISITO_NO_DOCUMENTAL", "Ese requisito no admite archivos adjuntos.");
        }
        if (!req.aplica()) {
            throw ApiException.conflicto("REQUISITO_NO_APLICA",
                    "El requisito no aplica según el formulario guardado; revise las respuestas condicionales.");
        }
        if (req.versionEstado() != EstadoVersion.BORRADOR) {
            throw ApiException.conflicto("VERSION_NO_EDITABLE",
                    "La versión ya fue remitida; para corregir se abre una nueva versión.");
        }
    }

    private static void exigirBorradorActivo(AdjuntoCtx a) {
        if (a.versionEstado() != EstadoVersion.BORRADOR) {
            throw ApiException.conflicto("VERSION_NO_EDITABLE",
                    "La versión ya fue remitida; para corregir se abre una nueva versión.");
        }
        if (a.adjunto().estado() == EstadoAdjunto.RETIRADO) {
            throw ApiException.conflicto("ADJUNTO_RETIRADO", "El adjunto ya fue retirado.");
        }
    }

    private static void validarFechas(LocalDate emitido, LocalDate vence) {
        if (emitido != null && vence != null && vence.isBefore(emitido)) {
            throw ApiException.invalido("VALIDACION", "El vencimiento no puede ser anterior a la emisión.",
                    List.of(new ApiException.Campo("venceEn", "Debe ser igual o posterior a la emisión")));
        }
    }

    private Pagina<DocumentoVista> listar(UUID bufete, DocumentoRepositorio.Filtro filtro, int pagina, int tamano) {
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        return new Pagina<>(documentos.listar(bufete, filtro, p, t), p, t, documentos.contar(bufete, filtro));
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }

    /**
     * Un archivo por documento solicitado: el mismo archivo (o el mismo documento reutilizado) no puede respaldar dos
     * requisitos distintos de la misma version del expediente.
     */
    private void exigirArchivoUnicoEnExpediente(UUID bufete, RequisitoCtx req, ArchivoEntrante archivo, UUID documentoId) {
        String sha = archivo == null || archivo.contenido() == null || archivo.tamano() == 0 ? null
                : huella.sha256Hex(archivo.contenido());
        if ((sha != null || documentoId != null)
                && adjuntos.archivoEnOtroRequisito(bufete, req.versionId(), req.requisitoId(), sha, documentoId)) {
            throw ApiException.conflicto("DOCUMENTO_DUPLICADO",
                    "Ese archivo ya está adjunto a otro requisito de este expediente. Cada documento solicitado "
                            + "necesita su propio archivo.");
        }
    }

}
