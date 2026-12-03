package pa.tramites.portal.verificaciones.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.ContextoPeticion;
import pa.tramites.portal.comun.IdempotenciaService;
import pa.tramites.portal.expedientes.app.PreparacionExpediente;
import pa.tramites.portal.expedientes.app.PreparacionExpediente.Contexto;
import pa.tramites.portal.expedientes.dominio.EstadoVersion;
import pa.tramites.portal.formularios.app.FormularioRepositorio;
import pa.tramites.portal.formularios.app.FormularioRepositorio.VersionTrabajo;
import pa.tramites.portal.integraciones.app.AdaptadorEntidad;
import pa.tramites.portal.integraciones.app.IntegracionService;
import pa.tramites.portal.integraciones.app.LimitadorProveedor;
import pa.tramites.portal.integraciones.dominio.ClaseRespuesta;
import pa.tramites.portal.integraciones.dominio.ConfigIntegracion;
import pa.tramites.portal.integraciones.dominio.ModoIntegracion;
import pa.tramites.portal.integraciones.dominio.RespuestaEntidad;
import pa.tramites.portal.poder.app.AutorizacionConsultaRepositorio;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.UsuarioSesion;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio.ConsultaFila;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio.Nueva;
import pa.tramites.portal.verificaciones.app.VerificacionRepositorio.RequisitoVer;
import pa.tramites.portal.verificaciones.dominio.ContratoMinimo;
import pa.tramites.portal.verificaciones.dominio.EstadoConsulta;
import pa.tramites.portal.verificaciones.dominio.OrigenConsulta;
import pa.tramites.portal.verificaciones.dominio.VerificacionVistas.ConsultaVista;

/**
 * Las TRANSACCIONES CORTAS de una comprobacion (plan 5.1, concurrencia con entidades externas): {@link #prepararNueva} /
 * {@link #prepararReintento} validan, reservan la idempotencia y dejan la consulta PENDIENTE; la llamada a la entidad
 * ocurre despues, FUERA de toda transaccion (lo orquesta {@link AplicarVerificacionService}); {@link #aplicar} registra
 * el intento y aplica el resultado si los datos transmitidos no cambiaron mientras tanto (D07).
 */
@Service
@Transactional
public class VerificacionTx {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_EXPEDIENTE = "EXPEDIENTE";
    private static final TypeReference<Map<String, Object>> MAPA = new TypeReference<>() { };
    /** Una consulta PENDIENTE solo se reintenta cuando ya paso su plazo mas este margen (proceso abandonado). */
    private static final long MARGEN_PENDIENTE_MS = 10_000;

    /**
     * Lo necesario para llamar al adaptador y aplicar el resultado. Si {@code repetida} no es nulo, la peticion ya se
     * habia atendido con esa Idempotency-Key (no se llama a la entidad otra vez).
     */
    public record Preparado(ConsultaVista repetida, UUID bufeteId, UUID expedienteId, UUID consultaId, String clave,
                            String entidad, String verificacionTipo, List<String> parametrosCampos,
                            Map<String, String> parametros, byte[] hash, ConfigIntegracion config, AdaptadorEntidad adaptador,
                            UUID correlacion, int numeroIntento, long limiteEsperaSegundos, String requisitoCodigo) { }

    private final VerificacionRepositorio repo;
    private final PreparacionExpediente preparacion;
    private final AutorizacionRecurso autorizacion;
    private final FormularioRepositorio formularios;
    private final AutorizacionConsultaRepositorio autorizaciones;
    private final IntegracionService integraciones;
    private final LimitadorProveedor limitador;
    private final IdempotenciaService idempotencia;
    private final AuditoriaService auditoria;
    private final ObjectMapper mapper;

    public VerificacionTx(VerificacionRepositorio repo, PreparacionExpediente preparacion, AutorizacionRecurso autorizacion,
                          FormularioRepositorio formularios,
                          AutorizacionConsultaRepositorio autorizaciones, IntegracionService integraciones,
                          LimitadorProveedor limitador, IdempotenciaService idempotencia, AuditoriaService auditoria,
                          ObjectMapper mapper) {
        this.repo = repo;
        this.preparacion = preparacion;
        this.autorizacion = autorizacion;
        this.formularios = formularios;
        this.autorizaciones = autorizaciones;
        this.integraciones = integraciones;
        this.limitador = limitador;
        this.idempotencia = idempotencia;
        this.auditoria = auditoria;
        this.mapper = mapper;
    }

    // ===== VER-01: comprobacion nueva =====

    public Preparado prepararNueva(UsuarioSesion u, UUID expedienteId, UUID requisitoId, String clave) {
        Contexto ctx = preparacion.preparacion(u, expedienteId, Permiso.EJECUTAR_COMPROBACION);
        String ruta = "POST /expedientes/" + expedienteId + "/verificaciones";
        Optional<ConsultaVista> repetida = idempotencia.reservar(u.usuarioId(), clave, ruta,
                Map.of("requisitoId", requisitoId), ConsultaVista.class);
        if (repetida.isPresent()) {
            return repeticion(repetida.get());
        }
        RequisitoVer r = repo.requisito(ctx.bufeteId(), expedienteId, requisitoId).orElseThrow(ApiException::noEncontrado);
        ConfigIntegracion cfg = integraciones.config(r.entidad());
        Optional<ConsultaFila> vigente = repo.vigenteDe(ctx.bufeteId(), requisitoId);
        if (vigente.isPresent() && vigente.get().estado() == EstadoConsulta.PENDIENTE && !abandonada(vigente.get(), cfg)) {
            throw ApiException.conflicto("CONSULTA_EN_CURSO", "Ya hay una comprobación en curso para este requisito.");
        }
        Validado val = validar(ctx, r);
        repo.desvigentar(ctx.bufeteId(), requisitoId);
        UUID id = UUID.randomUUID();
        repo.insertar(new Nueva(id, ctx.bufeteId(), expedienteId, r.versionId(), requisitoId, r.entidad(), val.hash(),
                val.datosRevision(), EstadoConsulta.PENDIENTE, null, OrigenConsulta.ENTIDAD, null, val.autorizacionId(),
                null, null, u.usuarioId()));
        return listo(ctx, r, cfg, id, clave, val, 1);
    }

    // ===== VER-04: reintento =====

    public Preparado prepararReintento(UsuarioSesion u, UUID consultaId, String clave) {
        UUID bufete = autorizacion.bufeteDeSesion();
        ConsultaFila c = repo.consulta(bufete, consultaId).orElseThrow(ApiException::noEncontrado);
        Contexto ctx = preparacion.preparacion(u, c.expedienteId(), Permiso.EJECUTAR_COMPROBACION);
        String ruta = "POST /verificaciones/" + consultaId + "/reintentar";
        Optional<ConsultaVista> repetida = idempotencia.reservar(u.usuarioId(), clave, ruta, Map.of("consultaId", consultaId),
                ConsultaVista.class);
        if (repetida.isPresent()) {
            return repeticion(repetida.get());
        }
        ConfigIntegracion cfg = integraciones.config(c.entidad());
        if (!c.vigente()) {
            throw ApiException.conflicto("CONSULTA_NO_VIGENTE", "Esa comprobación ya fue reemplazada por otra más reciente.");
        }
        boolean reintentable = c.estado() == EstadoConsulta.DESCONOCIDO || c.estado() == EstadoConsulta.SIN_CONEXION
                || (c.estado() == EstadoConsulta.PENDIENTE && abandonada(c, cfg));
        if (!reintentable) {
            throw ApiException.conflicto(c.estado() == EstadoConsulta.PENDIENTE ? "CONSULTA_EN_CURSO" : "CONSULTA_NO_REINTENTABLE",
                    "Solo se reintenta una comprobación Desconocida o Sin conexión.");
        }
        RequisitoVer r = repo.requisito(ctx.bufeteId(), c.expedienteId(), c.requisitoId()).orElseThrow(() ->
                ApiException.conflicto("CONSULTA_DESACTUALIZADA", "La comprobación pertenece a una versión anterior; ejecute una nueva."));
        if (!r.versionId().equals(c.versionId())) {
            throw ApiException.conflicto("CONSULTA_DESACTUALIZADA", "La comprobación pertenece a una versión anterior; ejecute una nueva.");
        }
        Validado val = validar(ctx, r);
        if (!Arrays.equals(val.hash(), c.parametrosHash())) {
            throw ApiException.conflicto("CONSULTA_DESACTUALIZADA",
                    "Cambiaron los datos transmitidos desde esta comprobación; ejecute una nueva.");
        }
        if (c.intentos() >= cfg.maxIntentos()) {
            throw ApiException.conflicto("REINTENTOS_AGOTADOS", "Se agotaron los reintentos de esta comprobación (máximo "
                    + cfg.maxIntentos() + "). Ejecute una nueva o registre una comprobación manual.")
                    .con("maxIntentos", cfg.maxIntentos());
        }
        repo.fijarPendiente(ctx.bufeteId(), consultaId);
        return listo(ctx, r, cfg, consultaId, clave, val, repo.numeroIntento(ctx.bufeteId(), consultaId));
    }

    // ===== aplicar el resultado =====

    /**
     * Registra el intento y aplica la respuesta SI la consulta sigue PENDIENTE y los parametros no cambiaron; si cambiaron
     * mientras la entidad respondia, la respuesta tardia se descarta (la consulta queda INVALIDADA, historial intacto).
     */
    public ConsultaVista aplicar(UsuarioSesion u, Preparado p, RespuestaEntidad respuesta, OffsetDateTime inicio,
                                 OffsetDateTime fin, boolean completarIdempotencia) {
        UUID bufete = p.bufeteId();
        repo.insertarIntento(bufete, p.consultaId(), p.numeroIntento(), p.correlacion(), inicio, fin,
                respuesta.tecnico().name(), respuesta.codigoError(), p.config().modo() == ModoIntegracion.SIMULADO);
        ConsultaFila actual = repo.consulta(bufete, p.consultaId()).orElseThrow(ApiException::noEncontrado);
        boolean descartada = false;
        if (actual.estado() == EstadoConsulta.PENDIENTE) {
            VersionTrabajo v = formularios.versionActual(bufete, p.expedienteId()).orElseThrow(ApiException::noEncontrado);
            byte[] hoyHash = ContratoMinimo.hash(p.entidad(), p.verificacionTipo(),
                    ContratoMinimo.parametros(p.parametrosCampos(), leer(v.datosJson())));
            if (!Arrays.equals(hoyHash, p.hash()) || v.estado() != EstadoVersion.BORRADOR) {
                repo.invalidar(bufete, p.consultaId(),
                        "La respuesta llegó después de que cambiaran los datos transmitidos; se descartó");
                descartada = true;
            } else {
                aplicarRespuesta(bufete, p, respuesta, v.datosRevision());
            }
        } else {
            descartada = true;
        }
        ConsultaVista vista = ConsultaVistas.aVista(repo.consulta(bufete, p.consultaId()).orElseThrow(ApiException::noEncontrado),
                p.config().maxIntentos());
        auditoria.registrarDe(u, p.numeroIntento() > 1 ? Acciones.COMPROBACION_REINTENTADA : Acciones.COMPROBACION_EJECUTADA,
                OBJ_EXPEDIENTE, p.expedienteId(),
                Map.of("requisito", p.requisitoCodigo(), "entidad", p.entidad(), "estado", vista.estado().name(),
                        "origen", vista.origen().name(), "intento", p.numeroIntento(), "resultadoTecnico",
                        respuesta.tecnico().name(), "descartada", descartada, "correlacion", p.correlacion().toString()));
        if (completarIdempotencia) {
            idempotencia.completar(u.usuarioId(), p.clave(), vista);
        }
        return vista;
    }

    // ===== internos =====

    private void aplicarRespuesta(UUID bufete, Preparado p, RespuestaEntidad respuesta, int datosRevision) {
        // D06: UNICO mapeo; solo una respuesta valida produce un booleano.
        ClaseRespuesta clase = ClaseRespuesta.de(respuesta);
        EstadoConsulta estado = EstadoConsulta.valueOf(clase.name());
        Boolean coincide = estado == EstadoConsulta.COINCIDE ? Boolean.TRUE
                : estado == EstadoConsulta.NO_COINCIDE ? Boolean.FALSE : null;
        OrigenConsulta origen = p.config().modo() == ModoIntegracion.SIMULADO ? OrigenConsulta.SIMULADO : OrigenConsulta.ENTIDAD;
        boolean definitiva = coincide != null;
        LocalDate validaHasta = definitiva ? LocalDate.now(PANAMA).plusDays(p.config().vigenciaDias()) : null;
        String referencia = clase == ClaseRespuesta.SIN_CONEXION ? null : respuesta.referencia();
        repo.aplicarRespuesta(bufete, p.consultaId(), estado, coincide, origen, referencia, validaHasta, datosRevision);
    }

    private Preparado listo(Contexto ctx, RequisitoVer r, ConfigIntegracion cfg, UUID consultaId, String clave, Validado val,
                            int numeroIntento) {
        UUID correlacion = ContextoPeticion.correlacion() == null ? UUID.randomUUID() : ContextoPeticion.correlacion();
        long espera = cfg.modo() == ModoIntegracion.SIN_CONEXION ? 0 : limitador.intentar(r.entidad(), cfg.limitePorMinuto());
        AdaptadorEntidad adaptador = cfg.modo() == ModoIntegracion.SIN_CONEXION ? null
                : integraciones.adaptador(r.entidad(), cfg.modo());
        return new Preparado(null, ctx.bufeteId(), r.expedienteId(), consultaId, clave, r.entidad(), r.verificacionTipo(),
                r.parametrosCampos(), val.parametros(), val.hash(), cfg, adaptador, correlacion, numeroIntento, espera,
                r.codigo());
    }

    private static Preparado repeticion(ConsultaVista vista) {
        return new Preparado(vista, null, null, null, null, null, null, null, null, null, null, null, null, 0, 0, null);
    }

    private static boolean abandonada(ConsultaFila c, ConfigIntegracion cfg) {
        return c.consultadaEn().plus(Duration.ofMillis(cfg.timeoutMs() + MARGEN_PENDIENTE_MS)).isBefore(OffsetDateTime.now());
    }

    /** Parametros a transmitir, su hash, la autorizacion que los ampara y la revision de datos al consultar. */
    private record Validado(Map<String, String> parametros, byte[] hash, UUID autorizacionId, int datosRevision) { }

    private Validado validar(Contexto ctx, RequisitoVer r) {
        if (r.versionEstado() != EstadoVersion.BORRADOR) {
            throw ApiException.conflicto("VERSION_NO_EDITABLE",
                    "La versión ya fue remitida a revisión; no admite nuevas comprobaciones. Para corregir se abre una subsanación.");
        }
        if (!r.aplica()) {
            throw ApiException.conflicto("REQUISITO_NO_APLICA", "Este requisito no aplica según los datos del formulario.");
        }
        VersionTrabajo v = formularios.versionActual(ctx.bufeteId(), r.expedienteId()).orElseThrow(ApiException::noEncontrado);
        Map<String, Object> datos = leer(v.datosJson());
        List<String> faltan = ContratoMinimo.faltantes(r.parametrosCampos(), datos);
        if (!faltan.isEmpty()) {
            List<ApiException.Campo> campos = new ArrayList<>();
            faltan.forEach(k -> campos.add(new ApiException.Campo(k, "Obligatorio para esta comprobación")));
            throw ApiException.invalido("CAMPOS_EXIGIDOS_FALTANTES",
                    "Complete los campos que exige el contrato de esta comprobación antes de consultar.", campos);
        }
        // HU-040: solo con autorizacion de consulta vigente del cliente que cubra la entidad.
        UUID autorizacionId = autorizaciones.idVigente(ctx.bufeteId(), r.clienteId(), r.entidad(), LocalDate.now(PANAMA))
                .orElseThrow(() -> ApiException.conflicto("SIN_AUTORIZACION_CONSULTA",
                        "El cliente no tiene una autorización de consulta vigente para " + r.entidad()
                                + ". Regístrela antes de comprobar.").con("clienteId", r.clienteId().toString())
                        .con("entidad", r.entidad()));
        Map<String, String> parametros = ContratoMinimo.parametros(r.parametrosCampos(), datos);
        return new Validado(parametros, ContratoMinimo.hash(r.entidad(), r.verificacionTipo(), parametros), autorizacionId,
                v.datosRevision());
    }

    private Map<String, Object> leer(String json) {
        try {
            return mapper.readValue(json == null || json.isBlank() ? "{}" : json, MAPA);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Datos de formulario ilegibles", e);
        }
    }
}
