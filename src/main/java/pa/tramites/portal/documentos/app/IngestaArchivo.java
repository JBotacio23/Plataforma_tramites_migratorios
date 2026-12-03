package pa.tramites.portal.documentos.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.documentos.dominio.ArchivoEntrante;
import pa.tramites.portal.documentos.dominio.DocumentoVistas;
import pa.tramites.portal.documentos.dominio.EstadoSeguridad;
import pa.tramites.portal.documentos.dominio.ResultadoAnalisis;
import pa.tramites.portal.documentos.dominio.Veredicto;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.notificaciones.app.NotificacionService;
import pa.tramites.portal.notificaciones.dominio.Aviso;
import pa.tramites.portal.notificaciones.dominio.TipoNotificacion;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Recepcion de un archivo: valida (tamano, tipo real), calcula la huella SHA-256 EN EL SERVIDOR, registra el documento en
 * CUARENTENA, lo analiza y lo resuelve: LIMPIO -> DISPONIBLE; MALICIOSO -> RECHAZADO (no se conserva el contenido);
 * NO_CONCLUYENTE -> sigue en CUARENTENA hasta un reanalisis del administrador. Nada sale hacia el navegador mientras el
 * documento no este DISPONIBLE (HU-059, 065, 070).
 */
@Component
@Transactional
public class IngestaArchivo {

    private static final String OBJ_DOCUMENTO = "DOCUMENTO";

    /** Datos de la recepcion; {@code versionDoc} > 1 y {@code reemplazaDocumentoId} cuando reemplaza a otro archivo. */
    public record Entrada(UsuarioSesion usuario, UUID clienteId, short tipoDocumentoId, ArchivoEntrante archivo,
                          LocalDate emitidoEn, LocalDate venceEn, UUID reemplazaDocumentoId, int versionDoc) { }

    /** Resultado: estado de seguridad final, motivo si no quedo disponible y posible duplicado del mismo cliente. */
    public record Salida(UUID documentoId, EstadoSeguridad estado, String motivo, UUID duplicadoDe) { }

    private final ValidadorArchivo validador;
    private final HuellaService huella;
    private final DocumentoRepositorio documentos;
    private final AlmacenDocumental almacen;
    private final AnalizadorArchivo analizador;
    private final AuditoriaService auditoria;
    private final NotificacionService avisos;
    private final MiembroRepositorio miembros;
    private final AdjuntoRepositorio adjuntos;

    public IngestaArchivo(ValidadorArchivo validador, HuellaService huella, DocumentoRepositorio documentos,
                          AlmacenDocumental almacen, AnalizadorArchivo analizador, AuditoriaService auditoria,
                          NotificacionService avisos, MiembroRepositorio miembros, AdjuntoRepositorio adjuntos) {
        this.validador = validador;
        this.huella = huella;
        this.documentos = documentos;
        this.almacen = almacen;
        this.analizador = analizador;
        this.auditoria = auditoria;
        this.avisos = avisos;
        this.miembros = miembros;
        this.adjuntos = adjuntos;
    }

    public Salida recibir(Entrada e) {
        String tipo = documentos.tipoDeDocumento(e.tipoDocumentoId()).map(DocumentoVistas.TipoDoc::codigo).orElse(null);
        ValidadorArchivo.Valido valido = validador.validar(e.archivo(), tipo);
        byte[] contenido = e.archivo().contenido();
        String sha = huella.sha256Hex(contenido);
        UUID bufete = e.usuario().bufeteId();
        UUID id = UUID.randomUUID();
        documentos.insertar(new DocumentoRepositorio.Nuevo(id, bufete, e.clienteId(), e.tipoDocumentoId(),
                valido.nombre(), valido.mime(), contenido.length, sha, e.emitidoEn(), e.venceEn(), e.versionDoc(),
                e.reemplazaDocumentoId(), e.usuario().usuarioId()));
        UUID duplicado = documentos.duplicadoEnCliente(bufete, e.clienteId(), sha, id).orElse(null);
        ResultadoAnalisis r = analizador.analizar(contenido, valido.mime());
        EstadoSeguridad estado = resolver(bufete, id, contenido, r, false);
        auditoria.registrarDe(e.usuario(), accionDe(estado), OBJ_DOCUMENTO, id, Map.of("estadoSeguridad", estado.name(), "tamanoBytes", contenido.length,
                        "analizador", r.analizador()));
        if (estado != EstadoSeguridad.DISPONIBLE) {
            avisarAdministradores(bufete, id, estado);
        }
        return new Salida(id, estado, estado == EstadoSeguridad.DISPONIBLE ? null : r.motivo(), duplicado);
    }

    private static String accionDe(EstadoSeguridad estado) {
        return switch (estado) {
            case RECHAZADO -> Acciones.DOCUMENTO_RECHAZADO;
            case CUARENTENA -> Acciones.DOCUMENTO_EN_CUARENTENA;
            case DISPONIBLE -> Acciones.DOCUMENTO_SUBIDO;
        };
    }

    /** Reanalisis (DOC-14) de un documento en CUARENTENA con el analizador vigente. Devuelve el estado resultante. */
    public EstadoSeguridad reanalizar(UsuarioSesion admin, UUID documentoId, String mime) {
        UUID bufete = admin.bufeteId();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (!almacen.leer(bufete, documentoId, bytes)) {
            throw ApiException.conflicto("SIN_CONTENIDO", "El documento no tiene contenido para analizar.");
        }
        byte[] contenido = bytes.toByteArray();
        ResultadoAnalisis r = analizador.analizar(contenido, mime);
        EstadoSeguridad estado = resolver(bufete, documentoId, contenido, r, true);
        if (estado == EstadoSeguridad.RECHAZADO) {
            adjuntos.retirarPorRechazo(bufete, documentoId, admin.usuarioId());
        }
        auditoria.registrarDe(admin, Acciones.DOCUMENTO_REANALIZADO, OBJ_DOCUMENTO, documentoId,
                Map.of("estadoSeguridad", estado.name(), "analizador", r.analizador()));
        return estado;
    }

    /** Aplica el veredicto; {@code yaGuardado}: el contenido ya esta en el almacen (reanalisis). */
    private EstadoSeguridad resolver(UUID bufete, UUID id, byte[] contenido, ResultadoAnalisis r, boolean yaGuardado) {
        if (r.veredicto() == Veredicto.MALICIOSO) {
            documentos.resolver(bufete, id, EstadoSeguridad.RECHAZADO, r.motivo(), r.analizador());
            if (yaGuardado) {
                almacen.eliminar(bufete, id);
            }
            return EstadoSeguridad.RECHAZADO;
        }
        if (!yaGuardado) {
            almacen.guardar(bufete, id, new ByteArrayInputStream(contenido), contenido.length);
        }
        if (r.veredicto() == Veredicto.LIMPIO) {
            documentos.resolver(bufete, id, EstadoSeguridad.DISPONIBLE, null, r.analizador());
            return EstadoSeguridad.DISPONIBLE;
        }
        documentos.anotarAnalisis(bufete, id, r.analizador());
        return EstadoSeguridad.CUARENTENA;
    }

    private void avisarAdministradores(UUID bufete, UUID documentoId, EstadoSeguridad estado) {
        String titulo = estado == EstadoSeguridad.RECHAZADO ? "Archivo rechazado por seguridad" : "Archivo en cuarentena";
        for (MiembroRepositorio.Candidato admin : miembros.selector(bufete, Rol.ADMINISTRADOR, false)) {
            avisos.avisar(new Aviso(bufete, admin.id(), TipoNotificacion.CUARENTENA, titulo,
                    "Revise el archivo en la bandeja de cuarentena del bufete.", OBJ_DOCUMENTO, documentoId,
                    "CUARENTENA:" + documentoId + ":" + estado + ":" + admin.id()));
        }
    }
}
