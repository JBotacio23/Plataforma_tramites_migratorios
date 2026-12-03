package pa.tramites.portal.documentos.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Identificador;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.comun.ProblemaHttp;
import pa.tramites.portal.documentos.app.CuarentenaService;
import pa.tramites.portal.documentos.app.DescargaService;
import pa.tramites.portal.documentos.app.DocumentoService;
import pa.tramites.portal.documentos.app.PaqueteService;
import pa.tramites.portal.documentos.dominio.ArchivoEntrante;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.AdjuntoVista;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.AdjuntosExpediente;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.CuarentenaItem;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.DocumentoVista;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.Limites;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.ResultadoSubida;
import pa.tramites.portal.documentos.dominio.DocumentoVistas.VersionDocumento;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.seguridad.AutorizacionRecurso;

/**
 * DOC-01..16: documentos y adjuntos. Los identificadores de adjuntos y documentos se reciben como texto: uno mal formado
 * (un RUEX, por ejemplo) responde igual que uno inexistente o ajeno, 404 sin datos. Un archivo rechazado por el analisis
 * responde 422 {@code ARCHIVO_RECHAZADO}; uno en cuarentena responde 201 con {@code documento.estadoSeguridad=CUARENTENA}.
 */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Documentos")
public class DocumentoController {

    private static final String PARTE_ARCHIVO = "archivo";
    private static final String CSP_DESCARGA = "default-src 'none'; sandbox";

    /** Catalogacion parcial (DOC-07): solo los campos informados cambian; {@code limpiarVence} borra el vencimiento. */
    public record CatalogarRequest(@Size(max = 60) String tipoDocumento, LocalDate emitidoEn, LocalDate venceEn,
                                   Boolean limpiarVence) { }

    /** Documento existente del mismo cliente a vincular a un requisito (DOC-08). */
    public record ReutilizarRequest(@NotNull UUID documentoId) { }

    private final DocumentoService documentos;
    private final DescargaService descargas;
    private final PaqueteService paquetes;
    private final CuarentenaService cuarentena;
    private final AutorizacionRecurso autorizacion;

    public DocumentoController(DocumentoService documentos, DescargaService descargas, PaqueteService paquetes,
                               CuarentenaService cuarentena, AutorizacionRecurso autorizacion) {
        this.documentos = documentos;
        this.descargas = descargas;
        this.paquetes = paquetes;
        this.cuarentena = cuarentena;
        this.autorizacion = autorizacion;
    }

    // ===== subida y adjuntos =====

    @PostMapping(path = "/expedientes/{id}/requisitos/{rid}/adjuntos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@perm.puede('ADJUNTAR_DOCUMENTOS')")
    @Operation(summary = "DOC-01 Sube el archivo de un requisito (multipart 'archivo'): tipo real, SHA-256 en servidor, cuarentena y analisis")
    public ResponseEntity<Object> subir(@PathVariable UUID id, @PathVariable UUID rid,
                                        @RequestPart(PARTE_ARCHIVO) MultipartFile archivo,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate emitidoEn,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate venceEn) {
        return responder(documentos.subirAdjunto(autorizacion.sesion(), id, rid, entrante(archivo), emitidoEn, venceEn));
    }

    @GetMapping("/adjuntos/{id}/contenido")
    @PreAuthorize("@perm.puede('DESCARGAR_ADJUNTO')")
    @Operation(summary = "DOC-02 Descarga SOLO si esta DISPONIBLE y autorizado; identificador ajeno o mal formado = 404 sin datos")
    public ResponseEntity<Resource> descargar(@PathVariable String id) {
        return entregar(descargas.porAdjunto(autorizacion.sesion(), id));
    }

    @GetMapping("/documentos/{id}/contenido")
    @PreAuthorize("@perm.puede('DESCARGAR_ADJUNTO')")
    @Operation(summary = "DOC-16 Descarga de un documento del repositorio / poder (mismas reglas que DOC-02)")
    public ResponseEntity<Resource> descargarDocumento(@PathVariable String id) {
        return entregar(descargas.porDocumento(autorizacion.sesion(), id));
    }

    @PostMapping(path = "/adjuntos/{id}/reemplazar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@perm.puede('ADJUNTAR_DOCUMENTOS')")
    @Operation(summary = "DOC-03 Reemplaza un adjunto del borrador: reinicia la revision documental y conserva la traza")
    public ResponseEntity<Object> reemplazar(@PathVariable String id, @RequestPart(PARTE_ARCHIVO) MultipartFile archivo,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate emitidoEn,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate venceEn) {
        return responder(documentos.reemplazar(autorizacion.sesion(), Identificador.uuidONoEncontrado(id), entrante(archivo),
                emitidoEn, venceEn));
    }

    @DeleteMapping("/adjuntos/{id}")
    @PreAuthorize("@perm.puede('ADJUNTAR_DOCUMENTOS')")
    @Operation(summary = "DOC-04 Retira (logico) un adjunto solo si la version es BORRADOR")
    public AdjuntoVista retirar(@PathVariable String id) {
        return documentos.retirar(autorizacion.sesion(), Identificador.uuidONoEncontrado(id));
    }

    @GetMapping("/expedientes/{id}/adjuntos")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "DOC-05 Requisitos documentales con su adjunto activo, estado e historial")
    public AdjuntosExpediente adjuntos(@PathVariable UUID id) {
        return documentos.adjuntos(autorizacion.sesion(), id);
    }

    @PostMapping("/expedientes/{id}/requisitos/{rid}/reutilizar")
    @PreAuthorize("@perm.puede('ADJUNTAR_DOCUMENTOS')")
    @Operation(summary = "DOC-08 Vincula un documento existente del MISMO cliente (valida seguridad, tipo y vigencia)")
    public ResponseEntity<Object> reutilizar(@PathVariable UUID id, @PathVariable UUID rid,
                                             @Valid @RequestBody ReutilizarRequest c) {
        return responder(documentos.reutilizar(autorizacion.sesion(), id, rid, c.documentoId()));
    }

    @GetMapping("/expedientes/{id}/paquete")
    @PreAuthorize("@perm.puede('DESCARGAR_ADJUNTO')")
    @Operation(summary = "DOC-10 ZIP con los archivos disponibles + indice PDF/JSON; rotulado 'no enviado al SNM'")
    public ResponseEntity<byte[]> paquete(@PathVariable UUID id) {
        PaqueteService.Paquete p = paquetes.generar(autorizacion.sesion(), id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(p.nombre(), StandardCharsets.UTF_8)
                        .build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Paquete-Rotulo", "NO-ENVIADO-AL-SNM")
                .contentLength(p.contenido().length)
                .body(p.contenido());
    }

    // ===== repositorio documental del cliente =====

    @GetMapping("/clientes/{id}/documentos")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "DOC-06 Repositorio documental del cliente (cliente + bufete), solo lo que la sesion puede ver")
    public Pagina<DocumentoVista> deCliente(@PathVariable UUID id, @RequestParam(required = false) @Size(max = 60) String tipo,
                                            @RequestParam(required = false) EstadoSeguridad estado,
                                            @RequestParam(required = false) @Size(max = 120) String q,
                                            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return documentos.deCliente(autorizacion.sesion(), id, tipo, estado, q, page, size);
    }

    @PostMapping(path = "/clientes/{id}/documentos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@perm.puede('ADJUNTAR_DOCUMENTOS')")
    @Operation(summary = "DOC-15 (extension) Sube un documento al repositorio del cliente para reutilizarlo despues")
    public ResponseEntity<Object> subirACliente(@PathVariable UUID id, @RequestParam @Size(max = 60) String tipoDocumento,
                                                @RequestPart(PARTE_ARCHIVO) MultipartFile archivo,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate emitidoEn,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate venceEn) {
        return responder(documentos.subirACliente(autorizacion.sesion(), id, tipoDocumento, entrante(archivo), emitidoEn,
                venceEn));
    }

    @PatchMapping("/documentos/{id}")
    @PreAuthorize("@perm.puede('ADJUNTAR_DOCUMENTOS')")
    @Operation(summary = "DOC-07 Cataloga el documento: tipo, emision y vencimiento (detecta vencidos)")
    public DocumentoVista catalogar(@PathVariable String id, @Valid @RequestBody CatalogarRequest c) {
        return documentos.catalogar(autorizacion.sesion(), Identificador.uuidONoEncontrado(id),
                new DocumentoService.Catalogacion(c.tipoDocumento(), c.emitidoEn(), c.venceEn(),
                        Boolean.TRUE.equals(c.limpiarVence())));
    }

    @GetMapping("/documentos/{id}/versiones")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "DOC-09 Versiones del documento y que archivo se uso en cada version / remision")
    public List<VersionDocumento> versiones(@PathVariable String id) {
        return documentos.versiones(autorizacion.sesion(), Identificador.uuidONoEncontrado(id));
    }

    @GetMapping("/documentos")
    @PreAuthorize("@perm.puede('CONSULTAR_CARTERA')")
    @Operation(summary = "DOC-11 Historial de archivos autorizados (vista Documentos)")
    public Pagina<DocumentoVista> historial(@RequestParam(required = false) UUID clienteId,
                                            @RequestParam(required = false) @Size(max = 60) String tipo,
                                            @RequestParam(required = false) EstadoSeguridad estado,
                                            @RequestParam(required = false) @Size(max = 120) String q,
                                            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return documentos.historial(autorizacion.sesion(), clienteId, tipo, estado, q, page, size);
    }

    @GetMapping("/documentos/limites")
    @Operation(summary = "DOC-12 Tamano maximo y tipos admitidos (aviso previo a la subida)")
    public Limites limites() {
        return documentos.limites();
    }

    // ===== cuarentena (administrador) =====

    @GetMapping("/documentos/cuarentena")
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "DOC-13 Metadatos de archivos en cuarentena / rechazados (sin nombre, sin cliente, sin contenido)")
    public Pagina<CuarentenaItem> cuarentena(@RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return cuarentena.listar(page, size);
    }

    @PostMapping("/documentos/{id}/reanalizar")
    @PreAuthorize("@perm.pleno('GESTIONAR_EQUIPO')")
    @Operation(summary = "DOC-14 Reanaliza un archivo en cuarentena con el analizador vigente")
    public CuarentenaItem reanalizar(@PathVariable String id) {
        return cuarentena.reanalizar(autorizacion.sesion(), id);
    }

    // ===== auxiliares =====

    private static ArchivoEntrante entrante(MultipartFile archivo) {
        try {
            return new ArchivoEntrante(archivo.getOriginalFilename(), archivo.getContentType(), archivo.getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static ResponseEntity<Object> responder(ResultadoSubida r) {
        if (r.rechazado()) {
            Map<String, Object> extras = Map.of("documentoId", r.documento().id().toString(),
                    "estadoSeguridad", EstadoSeguridad.RECHAZADO.name(), "motivo", String.valueOf(r.motivo()));
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(ProblemaHttp.cuerpo(HttpStatus.UNPROCESSABLE_ENTITY, "ARCHIVO_RECHAZADO",
                            "El archivo fue rechazado por el análisis de seguridad y no se adjuntó.",
                            List.of(new ApiException.Campo(PARTE_ARCHIVO, "Rechazado por seguridad")), extras));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    /** Cabeceras de descarga seguras: adjunto, sin sniffing, sin cache y con CSP que anula cualquier script. */
    private static ResponseEntity<Resource> entregar(DescargaService.Descarga d) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(d.mime()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(d.nombre(), StandardCharsets.UTF_8)
                        .build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("Content-Security-Policy", CSP_DESCARGA)
                .header("X-Contenido-SHA256", d.sha256())
                .contentLength(d.contenido().getByteArray().length)
                .body(d.contenido());
    }
}
