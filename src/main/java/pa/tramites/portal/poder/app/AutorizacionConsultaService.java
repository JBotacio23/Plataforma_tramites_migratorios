package pa.tramites.portal.poder.app;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.catalogo.dominio.EntidadExterna;
import pa.tramites.portal.clientes.app.ClienteRepositorio;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.FichaCliente;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.ContextoPeticion;
import pa.tramites.portal.poder.dominio.PoderVistas.Autorizacion;
import pa.tramites.portal.poder.dominio.PoderVistas.Aviso;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.NivelAcceso;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Autorizacion de consulta a entidades (POD-08..11; HU-040, 041). Una casilla aislada no es prueba: se exige finalidad,
 * base aplicable, la version VIGENTE del aviso (que queda fijada) y la IP real; la evidencia documental es opcional.
 * Revocar bloquea las consultas posteriores (F7). El migrante no tiene cuenta: registra y revoca el abogado titular.
 */
@Service
@Transactional
public class AutorizacionConsultaService {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_AUTORIZACION = "AUTORIZACION_CONSULTA";
    private static final int MAX_FINALIDAD = 300;
    private static final int MAX_BASE = 500;
    private static final int MAX_MOTIVO = 500;
    private static final String C_MOTIVO = "motivo";

    /** Datos de una autorizacion a registrar. */
    public record NuevaAutorizacion(String finalidad, String baseAplicable, String avisoVersion, boolean confirmaAviso,
                                    List<String> entidades, UUID evidenciaDocumentoId, LocalDate vigenteHasta) { }

    private final AutorizacionConsultaRepositorio repo;
    private final ClienteRepositorio clientes;
    private final AutorizacionRecurso autorizacion;
    private final AuditoriaService auditoria;

    public AutorizacionConsultaService(AutorizacionConsultaRepositorio repo, ClienteRepositorio clientes,
                                       AutorizacionRecurso autorizacion, AuditoriaService auditoria) {
        this.repo = repo;
        this.clientes = clientes;
        this.autorizacion = autorizacion;
        this.auditoria = auditoria;
    }

    // ===== POD-11 =====

    @Transactional(readOnly = true)
    public Aviso avisoVigente() {
        autorizacion.bufeteDeSesion();
        return repo.avisoVigente(LocalDate.now(PANAMA)).orElseThrow(ApiException::noEncontrado);
    }

    // ===== POD-08 =====

    public Autorizacion registrar(UsuarioSesion u, UUID clienteId, NuevaAutorizacion datos) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(clienteId);
        if (!nivel.fichaCompleta()) {
            throw ApiException.prohibido("Su relación con el cliente no permite registrar su autorización de consulta.");
        }
        FichaCliente cliente = clientes.buscar(bufete, clienteId).orElseThrow(ApiException::noEncontrado);
        if (cliente.estado() == ClienteEstado.ARCHIVADO) {
            throw ApiException.conflicto("CLIENTE_ARCHIVADO", "El cliente está archivado; reactívelo primero.");
        }
        LocalDate hoy = LocalDate.now(PANAMA);
        Aviso aviso = repo.avisoVigente(hoy).orElseThrow(ApiException::noEncontrado);
        if (datos.avisoVersion() == null || !aviso.version().equals(datos.avisoVersion().trim())) {
            throw ApiException.conflicto("AVISO_DESACTUALIZADO",
                    "El aviso de privacidad cambió: muestre al titular la versión vigente y vuelva a registrar.")
                    .con("avisoVigente", aviso.version());
        }
        if (!datos.confirmaAviso()) {
            throw ApiException.invalido("CONFIRMACION_REQUERIDA",
                    "Confirme que se informó al titular el aviso de privacidad vigente.",
                    List.of(new ApiException.Campo("confirmaAviso", "Obligatorio")));
        }
        String finalidad = obligatorio(datos.finalidad(), "finalidad", MAX_FINALIDAD);
        String base = obligatorio(datos.baseAplicable(), "baseAplicable", MAX_BASE);
        List<String> entidades = entidades(datos.entidades());
        if (datos.vigenteHasta() != null && datos.vigenteHasta().isBefore(hoy)) {
            throw ApiException.invalido("VIGENCIA_PASADA", "La autorización no puede vencer en el pasado.",
                    List.of(new ApiException.Campo("vigenteHasta", "Debe ser hoy o posterior")));
        }
        if (datos.evidenciaDocumentoId() != null && !repo.documentoAccesible(datos.evidenciaDocumentoId())) {
            throw ApiException.noEncontrado();
        }
        UUID id = UUID.randomUUID();
        repo.insertar(new AutorizacionConsultaRepositorio.Nueva(id, bufete, clienteId, finalidad, base, aviso.id(),
                entidades, u.usuarioId(), ipReal(), datos.evidenciaDocumentoId(), datos.vigenteHasta()));
        auditoria.registrarDe(u, Acciones.AUTORIZACION_CONSULTA_REGISTRADA, OBJ_AUTORIZACION, id,
                Map.of("clienteId", clienteId.toString(), "avisoVersion", aviso.version(), "entidades", entidades));
        return repo.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
    }

    // ===== POD-09 =====

    @Transactional(readOnly = true)
    public List<Autorizacion> deCliente(UsuarioSesion u, UUID clienteId) {
        UUID bufete = autorizacion.bufeteDeSesion();
        autorizacion.nivelCliente(clienteId);
        return repo.deCliente(bufete, clienteId);
    }

    // ===== POD-10 =====

    public Autorizacion revocar(UsuarioSesion u, UUID id, String motivo) {
        UUID bufete = autorizacion.bufeteDeSesion();
        Autorizacion a = repo.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        NivelAcceso nivel = autorizacion.nivelCliente(a.clienteId());
        if (nivel != NivelAcceso.TITULAR || !u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo el abogado titular del cliente revoca su autorización de consulta.");
        }
        String razon = obligatorio(motivo, C_MOTIVO, MAX_MOTIVO);
        if (repo.revocar(bufete, id, u.usuarioId(), razon) == 0) {
            throw ApiException.conflicto("AUTORIZACION_YA_REVOCADA", "La autorización ya fue revocada.");
        }
        auditoria.registrarDe(u, Acciones.AUTORIZACION_CONSULTA_REVOCADA, OBJ_AUTORIZACION, id,
                Map.of("clienteId", a.clienteId().toString()));
        return repo.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
    }

    // ===== internos =====

    private static String obligatorio(String valor, String campo, int maximo) {
        String t = valor == null ? "" : valor.trim();
        if (t.isEmpty() || t.length() > maximo) {
            throw ApiException.invalido(C_MOTIVO.equals(campo) ? "MOTIVO_REQUERIDO" : "VALIDACION",
                    t.isEmpty() ? "Indique " + campo + "." : "El campo " + campo + " es demasiado largo.",
                    List.of(new ApiException.Campo(campo, t.isEmpty() ? "Obligatorio" : "Máximo " + maximo + " caracteres")));
        }
        return t;
    }

    private static List<String> entidades(List<String> pedidas) {
        if (pedidas == null || pedidas.isEmpty()) {
            throw ApiException.invalido("VALIDACION", "Indique al menos una entidad a consultar.",
                    List.of(new ApiException.Campo("entidades", "Obligatorio")));
        }
        Set<String> unicas = new LinkedHashSet<>();
        for (String e : pedidas) {
            try {
                unicas.add(EntidadExterna.valueOf(e == null ? "" : e.trim().toUpperCase(java.util.Locale.ROOT)).name());
            } catch (IllegalArgumentException ex) {
                throw ApiException.invalido("VALIDACION", "Hay una entidad que no existe (use TE, CSS o RP).",
                        List.of(new ApiException.Campo("entidades", "Entidad no válida")));
            }
        }
        return new ArrayList<>(unicas);
    }

    /** IP real de la peticion (sin zona de alcance IPv6); si falta, la operacion no puede registrarse. */
    private static String ipReal() {
        String ip = ContextoPeticion.ip();
        if (ip == null || ip.isBlank()) {
            throw new IllegalStateException("IP de origen no disponible para registrar la autorizacion");
        }
        int zona = ip.indexOf('%');
        return zona >= 0 ? ip.substring(0, zona) : ip;
    }
}
