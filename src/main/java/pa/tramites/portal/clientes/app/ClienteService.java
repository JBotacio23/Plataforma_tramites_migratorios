package pa.tramites.portal.clientes.app;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auditoria.app.AuditoriaService;
import pa.tramites.portal.auditoria.dominio.Acciones;
import pa.tramites.portal.clientes.dominio.AsignacionVista;
import pa.tramites.portal.clientes.dominio.ClienteAdmin;
import pa.tramites.portal.clientes.dominio.ClienteEstado;
import pa.tramites.portal.clientes.dominio.ClienteResumen;
import pa.tramites.portal.clientes.dominio.FichaCliente;
import pa.tramites.portal.clientes.dominio.NormalizadorIdentidad;
import pa.tramites.portal.comun.ApiException;
import pa.tramites.portal.comun.Pagina;
import pa.tramites.portal.equipo.app.MiembroRepositorio;
import pa.tramites.portal.equipo.dominio.Miembro;
import pa.tramites.portal.notificaciones.app.NotificacionService;
import pa.tramites.portal.notificaciones.dominio.Aviso;
import pa.tramites.portal.notificaciones.dominio.TipoNotificacion;
import pa.tramites.portal.seguridad.AutorizacionRecurso;
import pa.tramites.portal.seguridad.Nivel;
import pa.tramites.portal.seguridad.NivelAcceso;
import pa.tramites.portal.seguridad.Permiso;
import pa.tramites.portal.seguridad.PermisoMatriz;
import pa.tramites.portal.seguridad.Rol;
import pa.tramites.portal.seguridad.UsuarioSesion;

/**
 * Cartera y clientes (HU-001..008, 010..014, 031, 032; reglas D01/D03). El acceso se decide con la relacion del usuario
 * (titular, delegacion vigente, responsable o revisor) y un recurso sin relacion responde 404 uniforme. Cada cambio
 * se audita sin pasaporte ni RUEX (solo nombres de campos).
 */
@Service
@Transactional
public class ClienteService {

    private static final ZoneId PANAMA = ZoneId.of("America/Panama");
    private static final String OBJ_CLIENTE = "CLIENTE";
    private static final String CAMPO_TITULAR = "abogadoTitularId";
    private static final String CAMPO_MOTIVO = "motivo";
    private static final String CAMPO_PASAPORTE = "pasaporte";
    private static final String COD_RUEX_DUPLICADO = "RUEX_DUPLICADO";
    private static final String MSG_RUEX_DUPLICADO = "Ya existe un cliente del bufete con ese RUEX.";
    private static final String COD_VALIDACION = "VALIDACION";
    private static final int MAX_TEXTO = 120;

    /** Datos corregibles de identidad y contacto. */
    public record DatosCliente(String nombres, String apellidos, LocalDate fechaNacimiento, Short nacionalidadId,
                               String pasaporte, String telefono, String emailContacto, String direccionPa) { }

    /** Alta (CLI-01): el titular es la propia sesion salvo que el administrador indique otro. */
    public record AltaCliente(DatosCliente datos, String ruex, UUID abogadoTitularId) { }

    /** Resultado del pre-chequeo de identidad (CLI-06): sin datos de clientes ajenos. */
    public record ResultadoDuplicado(boolean duplicado, boolean accesible, UUID clienteId, String nombreCompleto,
                                     String mensaje) { }

    private final ClienteRepositorio clientes;
    private final MiembroRepositorio miembros;
    private final AutorizacionRecurso autorizacion;
    private final AuditoriaService auditoria;
    private final NotificacionService avisos;
    private final DelegacionRepositorio delegaciones;

    public ClienteService(ClienteRepositorio clientes, MiembroRepositorio miembros, AutorizacionRecurso autorizacion,
                          AuditoriaService auditoria, NotificacionService avisos, DelegacionRepositorio delegaciones) {
        this.clientes = clientes;
        this.miembros = miembros;
        this.autorizacion = autorizacion;
        this.auditoria = auditoria;
        this.avisos = avisos;
        this.delegaciones = delegaciones;
    }

    // ===== CLI-01 =====

    public FichaCliente crear(UsuarioSesion u, AltaCliente alta) {
        UUID bufete = autorizacion.bufeteDeSesion();
        UUID titular = alta.abogadoTitularId() == null ? u.usuarioId() : alta.abogadoTitularId();
        boolean comoAdmin = !titular.equals(u.usuarioId());
        if (comoAdmin) {
            // Indicar un titular distinto es "asignar titular": solo el administrador (matriz fila 3).
            if (autorizacion.nivel(Permiso.ASIGNAR_TITULAR_RESPONSABLE) != Nivel.P) {
                throw ApiException.prohibido("Solo el administrador puede registrar un cliente a nombre de otro abogado.");
            }
        } else if (!u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo un abogado con idoneidad vigente puede ser titular de un cliente.");
        }
        validarTitular(bufete, titular);
        DatosCliente d = validarDatos(alta.datos());
        String ruex = validarRuex(alta.ruex());
        String norm = NormalizadorIdentidad.pasaporte(d.pasaporte());
        if (clientes.buscarPorIdentidad(bufete, d.nacionalidadId(), norm).isPresent()) {
            throw duplicadoIdentidad(bufete, d.nacionalidadId(), norm);
        }
        if (ruex != null && clientes.buscarPorRuex(bufete, ruex).isPresent()) {
            throw ApiException.conflicto(COD_RUEX_DUPLICADO, MSG_RUEX_DUPLICADO);
        }
        UUID id = UUID.randomUUID();
        try {
            clientes.insertar(new ClienteRepositorio.Nuevo(id, bufete, d.nombres(), d.apellidos(), d.fechaNacimiento(),
                    d.nacionalidadId(), d.pasaporte().trim(), ruex, d.telefono(), d.emailContacto(), d.direccionPa(),
                    titular, u.usuarioId()));
        } catch (DuplicateKeyException e) {
            throw traducirDuplicado(e);
        }
        auditoria.registrarDe(u, Acciones.CLIENTE_CREADO, OBJ_CLIENTE, id,
                Map.of(CAMPO_TITULAR, titular.toString(), "conRuex", ruex != null));
        if (comoAdmin) {
            avisos.avisar(new Aviso(bufete, titular, TipoNotificacion.ASIGNACION, "Nuevo cliente en su cartera",
                    "El administrador registró un cliente a su nombre.", OBJ_CLIENTE, id, "CLIENTE-ALTA:" + id));
        }
        FichaCliente ficha = clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        return comoAdmin ? ficha.minimizada() : completar(u, ficha, NivelAcceso.TITULAR);
    }

    // ===== CLI-02 =====

    @Transactional(readOnly = true)
    public Pagina<ClienteResumen> listar(UsuarioSesion u, String q, String ruex, ClienteEstado estado, UUID titularId,
                                         int pagina, int tamano) {
        UUID bufete = autorizacion.bufeteDeSesion();
        if (!u.tieneRol(Rol.ABOGADO) && !u.tieneRol(Rol.ASISTENTE) && !u.tieneRol(Rol.REVISOR)) {
            throw ApiException.prohibido("Su rol no consulta la cartera de clientes; use la cartera del bufete.");
        }
        int p = Pagina.pagina(pagina);
        int t = Pagina.tamano(tamano);
        String ruexNorm = NormalizadorIdentidad.ruex(ruex);
        var filtro = new ClienteRepositorio.Filtro(List.of(NormalizadorIdentidad.tokens(q)), ruexNorm, estado, titularId);
        return new Pagina<>(clientes.cartera(bufete, filtro, p, t), p, t, clientes.contarCartera(bufete, filtro));
    }

    // ===== CLI-03 =====

    @Transactional(readOnly = true)
    public FichaCliente ficha(UsuarioSesion u, UUID id) {
        NivelAcceso nivel = autorizacion.nivelCliente(id);
        FichaCliente f = clientes.buscar(autorizacion.bufeteDeSesion(), id).orElseThrow(ApiException::noEncontrado);
        return completar(u, f, nivel);
    }

    // ===== CLI-04 =====

    public FichaCliente actualizar(UsuarioSesion u, UUID id, DatosCliente nuevos, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(id);
        FichaCliente actual = clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        if (!puedeEditar(u, nivel, id)) {
            throw ApiException.prohibido("No tiene permiso para corregir los datos de este cliente.");
        }
        exigirActivo(actual);
        if (actual.revision() != revision) {
            throw ApiException.conflictoRevision(actual.revision());
        }
        DatosCliente d = validarDatos(nuevos);
        String norm = NormalizadorIdentidad.pasaporte(d.pasaporte());
        clientes.buscarPorIdentidad(bufete, d.nacionalidadId(), norm).filter(otro -> !otro.equals(id)).ifPresent(otro -> {
            throw duplicadoIdentidad(bufete, d.nacionalidadId(), norm);
        });
        List<String> campos = camposCambiados(actual, d);
        if (campos.isEmpty()) {
            return completar(u, actual, nivel);
        }
        int filas;
        try {
            filas = clientes.actualizarDatos(bufete, id, new ClienteRepositorio.Datos(d.nombres(), d.apellidos(),
                    d.fechaNacimiento(), d.nacionalidadId(), d.pasaporte().trim(), d.telefono(), d.emailContacto(),
                    d.direccionPa()), revision);
        } catch (DuplicateKeyException e) {
            throw traducirDuplicado(e);
        }
        if (filas == 0) {
            throw ApiException.conflictoRevision(clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        clientes.registrarCambio(bufete, id, u.usuarioId(), campos);
        auditoria.registrarDe(u, Acciones.CLIENTE_ACTUALIZADO, OBJ_CLIENTE, id, Map.of("campos", campos));
        return completar(u, clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado), nivel);
    }

    // ===== CLI-05 =====

    public FichaCliente actualizarRuex(UsuarioSesion u, UUID id, String ruex, int revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(id);
        FichaCliente actual = clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        if (nivel != NivelAcceso.TITULAR || !u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo el abogado titular registra o limpia el RUEX.");
        }
        exigirActivo(actual);
        if (actual.revision() != revision) {
            throw ApiException.conflictoRevision(actual.revision());
        }
        String nuevo = validarRuex(ruex);
        if (nuevo != null) {
            clientes.buscarPorRuex(bufete, nuevo).filter(otro -> !otro.equals(id)).ifPresent(otro -> {
                throw ApiException.conflicto(COD_RUEX_DUPLICADO, MSG_RUEX_DUPLICADO);
            });
        }
        int filas;
        try {
            filas = clientes.actualizarRuex(bufete, id, nuevo, revision);
        } catch (DuplicateKeyException e) {
            throw traducirDuplicado(e);
        }
        if (filas == 0) {
            throw ApiException.conflictoRevision(clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        clientes.registrarCambio(bufete, id, u.usuarioId(), List.of("ruex"));
        auditoria.registrarDe(u, Acciones.RUEX_ACTUALIZADO, OBJ_CLIENTE, id, Map.of("limpiado", nuevo == null));
        return completar(u, clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado), nivel);
    }

    // ===== CLI-06 =====

    @Transactional(readOnly = true)
    public ResultadoDuplicado duplicado(UsuarioSesion u, short nacionalidadId, String pasaporte) {
        UUID bufete = autorizacion.bufeteDeSesion();
        if (!u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo un abogado consulta duplicados al registrar clientes.");
        }
        String norm = NormalizadorIdentidad.pasaporte(pasaporte);
        if (norm.length() < 4) {
            throw ApiException.invalido(COD_VALIDACION, "El pasaporte debe tener al menos 4 caracteres alfanuméricos.",
                    List.of(new ApiException.Campo(CAMPO_PASAPORTE, "Demasiado corto")));
        }
        var existente = clientes.buscarPorIdentidad(bufete, nacionalidadId, norm);
        if (existente.isEmpty()) {
            return new ResultadoDuplicado(false, false, null, null, "No hay un cliente con esa identidad en el bufete.");
        }
        var nivel = autorizacion.nivelClienteSiExiste(existente.get());
        if (nivel.isPresent() && nivel.get().fichaCompleta()) {
            FichaCliente f = clientes.buscar(bufete, existente.get()).orElseThrow(ApiException::noEncontrado);
            return new ResultadoDuplicado(true, true, f.clienteId(), f.nombreCompleto(),
                    "Ya existe un cliente con esa identidad en su cartera.");
        }
        return new ResultadoDuplicado(true, false, null, null,
                "Ya existe un cliente con esa identidad en el bufete. Consulte al administrador.");
    }

    // ===== CLI-07 / CLI-08 =====

    public ClienteAdmin reasignarTitular(UsuarioSesion admin, UUID id, UUID nuevoTitular, String motivo, Integer revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        ClienteAdmin actual = clientes.buscarAdmin(bufete, id).orElseThrow(ApiException::noEncontrado);
        if (motivo == null || motivo.isBlank()) {
            throw ApiException.invalido("MOTIVO_REQUERIDO", "Indique el motivo del cambio de titular.",
                    List.of(new ApiException.Campo(CAMPO_MOTIVO, "Obligatorio")));
        }
        if (revision != null && revision != actual.revision()) {
            throw ApiException.conflictoRevision(actual.revision());
        }
        if (actual.titularId().equals(nuevoTitular)) {
            throw ApiException.invalido("SIN_CAMBIO", "El abogado indicado ya es el titular del cliente.");
        }
        validarTitular(bufete, nuevoTitular);
        clientes.fijarMotivo(motivo.trim());
        int filas = clientes.cambiarTitular(bufete, id, nuevoTitular, revision);
        clientes.fijarMotivo("");
        if (filas == 0) {
            throw ApiException.conflictoRevision(clientes.buscarAdmin(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        // Se conserva al titular anterior en el historial; los responsables de expedientes NO cambian (D02/D03).
        auditoria.registrarDe(admin, Acciones.TITULAR_ASIGNADO, OBJ_CLIENTE, id,
                Map.of("anterior", actual.titularId().toString(), "nuevo", nuevoTitular.toString(),
                        CAMPO_MOTIVO, motivo.trim()));
        avisos.avisar(new Aviso(bufete, nuevoTitular, TipoNotificacion.ASIGNACION, "Cliente asignado a su cartera",
                "Es el nuevo abogado titular de " + actual.nombreCompleto() + ".", OBJ_CLIENTE, id,
                "TITULAR:" + id + ":" + UUID.randomUUID()));
        return clientes.buscarAdmin(bufete, id).orElseThrow(ApiException::noEncontrado);
    }

    @Transactional(readOnly = true)
    public List<AsignacionVista> titularidad(UsuarioSesion u, UUID id) {
        autorizacion.nivelCliente(id);
        return clientes.historialTitular(autorizacion.bufeteDeSesion(), id);
    }

    // ===== CLI-09 / CLI-10 =====

    public FichaCliente archivar(UsuarioSesion u, UUID id, Integer revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(id);
        FichaCliente actual = clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        exigirTitular(u, nivel, "archiva");
        if (actual.estado() == ClienteEstado.ARCHIVADO) {
            return completar(u, actual, nivel);
        }
        comprobarRevision(actual, revision);
        long abiertos = clientes.contarExpedientesAbiertos(bufete, id);
        if (abiertos > 0) {
            throw ApiException.conflicto("CLIENTE_CON_EXPEDIENTES_ABIERTOS",
                    "No se puede archivar: el cliente tiene " + abiertos + " expediente(s) sin cerrar.")
                    .con("expedientesAbiertos", abiertos);
        }
        if (clientes.cambiarEstado(bufete, id, ClienteEstado.ARCHIVADO, revision) == 0) {
            throw ApiException.conflictoRevision(clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        auditoria.registrarDe(u, Acciones.CLIENTE_ARCHIVADO, OBJ_CLIENTE, id, Map.of());
        return completar(u, clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado), nivel);
    }

    public FichaCliente reactivar(UsuarioSesion u, UUID id, Integer revision) {
        UUID bufete = autorizacion.bufeteDeSesion();
        NivelAcceso nivel = autorizacion.nivelCliente(id);
        FichaCliente actual = clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado);
        exigirTitular(u, nivel, "reactiva");
        if (actual.estado() == ClienteEstado.ACTIVO) {
            return completar(u, actual, nivel);
        }
        comprobarRevision(actual, revision);
        // Reactiva el MISMO registro (sin duplicar) en la cartera del titular vigente.
        if (clientes.cambiarEstado(bufete, id, ClienteEstado.ACTIVO, revision) == 0) {
            throw ApiException.conflictoRevision(clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado).revision());
        }
        auditoria.registrarDe(u, Acciones.CLIENTE_REACTIVADO, OBJ_CLIENTE, id, Map.of());
        return completar(u, clientes.buscar(bufete, id).orElseThrow(ApiException::noEncontrado), nivel);
    }

    // ===== apoyo =====

    private FichaCliente completar(UsuarioSesion u, FichaCliente f, NivelAcceso nivel) {
        FichaCliente.Permitidas acciones = permitidas(u, f, nivel);
        FichaCliente conNivel = f.conNivel(nivel, acciones);
        return nivel.fichaCompleta() ? conNivel : conNivel.minimizada();
    }

    private FichaCliente.Permitidas permitidas(UsuarioSesion u, FichaCliente f, NivelAcceso nivel) {
        boolean activo = f.estado() == ClienteEstado.ACTIVO;
        boolean titularAbogado = nivel == NivelAcceso.TITULAR && u.tieneRol(Rol.ABOGADO);
        return new FichaCliente.Permitidas(activo && puedeEditar(u, nivel, f.clienteId()), titularAbogado && activo,
                titularAbogado && activo, titularAbogado && !activo, titularAbogado && activo, titularAbogado && activo);
    }

    private boolean puedeEditar(UsuarioSesion u, NivelAcceso nivel, UUID clienteId) {
        if (!PermisoMatriz.puede(u.roles(), Permiso.CREAR_CORREGIR_CLIENTE)) {
            return false;
        }
        return switch (nivel) {
            case TITULAR -> u.tieneRol(Rol.ABOGADO);
            case DELEGADO -> u.tieneRol(Rol.ASISTENTE)
                    && delegaciones.delegadoPuedeEditar(autorizacion.bufeteDeSesion(), clienteId, u.usuarioId());
            default -> false;
        };
    }

    private static void exigirTitular(UsuarioSesion u, NivelAcceso nivel, String verbo) {
        if (nivel != NivelAcceso.TITULAR || !u.tieneRol(Rol.ABOGADO)) {
            throw ApiException.prohibido("Solo el abogado titular " + verbo + " al cliente.");
        }
    }

    private static void exigirActivo(FichaCliente f) {
        if (f.estado() == ClienteEstado.ARCHIVADO) {
            throw ApiException.conflicto("CLIENTE_ARCHIVADO", "El cliente está archivado; reactívelo para modificarlo.");
        }
    }

    private static void comprobarRevision(FichaCliente actual, Integer revision) {
        if (revision != null && revision != actual.revision()) {
            throw ApiException.conflictoRevision(actual.revision());
        }
    }

    /** D01: el titular es un abogado activo con idoneidad vigente (la BD lo vuelve a exigir con un trigger). */
    private void validarTitular(UUID bufete, UUID titular) {
        Miembro m = miembros.buscar(bufete, titular).orElse(null);
        if (m == null || !m.activo() || !m.roles().contains(Rol.ABOGADO)) {
            throw ApiException.invalido("TITULAR_INVALIDO", "El titular debe ser un abogado activo del bufete.",
                    List.of(new ApiException.Campo(CAMPO_TITULAR, "Abogado activo del bufete requerido")));
        }
        if (!m.idoneidadVigente()) {
            throw ApiException.invalido("TITULAR_SIN_IDONEIDAD",
                    "El abogado no tiene una idoneidad profesional vigente registrada.",
                    List.of(new ApiException.Campo(CAMPO_TITULAR, "Idoneidad vigente requerida")));
        }
    }

    private ApiException duplicadoIdentidad(UUID bufete, short nacionalidadId, String norm) {
        UUID otro = clientes.buscarPorIdentidad(bufete, nacionalidadId, norm).orElse(null);
        ApiException e = ApiException.conflicto("IDENTIDAD_DUPLICADA",
                "Ya existe un cliente con la misma nacionalidad y pasaporte en el bufete.");
        if (otro != null && autorizacion.nivelClienteSiExiste(otro).map(NivelAcceso::fichaCompleta).orElse(false)) {
            e.con("clienteId", otro.toString());
        }
        return e;
    }

    private static ApiException traducirDuplicado(DuplicateKeyException e) {
        String m = String.valueOf(e.getMessage());
        if (m.contains("ux_cliente_ruex")) {
            return ApiException.conflicto(COD_RUEX_DUPLICADO, MSG_RUEX_DUPLICADO);
        }
        return ApiException.conflicto("IDENTIDAD_DUPLICADA",
                "Ya existe un cliente con la misma nacionalidad y pasaporte en el bufete.");
    }

    private DatosCliente validarDatos(DatosCliente d) {
        List<ApiException.Campo> errores = new ArrayList<>();
        String nombres = texto(d.nombres());
        String apellidos = texto(d.apellidos());
        if (nombres == null || nombres.length() > MAX_TEXTO) {
            errores.add(new ApiException.Campo("nombres", "Obligatorio (máx. 120 caracteres)"));
        }
        if (apellidos == null || apellidos.length() > MAX_TEXTO) {
            errores.add(new ApiException.Campo("apellidos", "Obligatorio (máx. 120 caracteres)"));
        }
        LocalDate hoy = LocalDate.now(PANAMA);
        if (d.fechaNacimiento() != null && (d.fechaNacimiento().isAfter(hoy) || d.fechaNacimiento().getYear() < 1900)) {
            errores.add(new ApiException.Campo("fechaNacimiento", "Debe estar entre 1900 y hoy"));
        }
        if (d.nacionalidadId() == null || !clientes.existeNacionalidad(d.nacionalidadId())) {
            errores.add(new ApiException.Campo("nacionalidadId", "Nacionalidad no válida"));
        }
        String norm = NormalizadorIdentidad.pasaporte(d.pasaporte());
        if (norm.length() < 4 || norm.length() > 20) {
            errores.add(new ApiException.Campo(CAMPO_PASAPORTE, "Entre 4 y 20 caracteres alfanuméricos"));
        }
        if (!errores.isEmpty()) {
            throw ApiException.invalido(COD_VALIDACION, "Revise los campos indicados.", errores);
        }
        return new DatosCliente(nombres, apellidos, d.fechaNacimiento(), d.nacionalidadId(), d.pasaporte().trim(),
                texto(d.telefono()), texto(d.emailContacto()), texto(d.direccionPa()));
    }

    private static String validarRuex(String ruex) {
        String norm = NormalizadorIdentidad.ruex(ruex);
        if (norm != null && !NormalizadorIdentidad.ruexValido(norm)) {
            throw ApiException.invalido(COD_VALIDACION, "El RUEX no tiene un formato válido.",
                    List.of(new ApiException.Campo("ruex", "Use letras, números, guiones o barras (3 a 30 caracteres)")));
        }
        return norm;
    }

    private static String texto(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }

    private static List<String> camposCambiados(FichaCliente a, DatosCliente d) {
        List<String> campos = new ArrayList<>();
        if (!Objects.equals(a.nombres(), d.nombres())) {
            campos.add("nombres");
        }
        if (!Objects.equals(a.apellidos(), d.apellidos())) {
            campos.add("apellidos");
        }
        if (!Objects.equals(a.fechaNacimiento(), d.fechaNacimiento())) {
            campos.add("fechaNacimiento");
        }
        if (!Objects.equals(a.nacionalidadId(), d.nacionalidadId())) {
            campos.add("nacionalidadId");
        }
        if (!Objects.equals(a.pasaporte(), d.pasaporte())) {
            campos.add(CAMPO_PASAPORTE);
        }
        if (!Objects.equals(a.telefono(), d.telefono())) {
            campos.add("telefono");
        }
        if (!Objects.equals(a.emailContacto(), d.emailContacto())) {
            campos.add("emailContacto");
        }
        if (!Objects.equals(a.direccionPa(), d.direccionPa())) {
            campos.add("direccionPa");
        }
        return campos;
    }
}
