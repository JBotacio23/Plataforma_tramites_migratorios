package pa.tramites.portal.equipo.app;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pa.tramites.portal.equipo.dominio.Miembro;
import pa.tramites.portal.seguridad.Rol;

/** Puerto de persistencia de integrantes. Todas las operaciones exigen transaccion con contexto de bufete (RLS). */
public interface MiembroRepositorio {

    /** Candidato minimo para selectores (sin correo). */
    record Candidato(UUID id, String nombre) { }

    List<Miembro> listar(UUID bufeteId, int pagina, int tamano);

    long contar(UUID bufeteId);

    Optional<Miembro> buscar(UUID bufeteId, UUID id);

    void insertar(UUID id, UUID bufeteId, String email, String nombre, String passwordHash);

    void insertarRoles(UUID bufeteId, UUID usuarioId, Set<Rol> roles);

    void borrarRoles(UUID bufeteId, UUID usuarioId);

    /** Incrementa la revision si coincide con la esperada; devuelve filas afectadas (0 = conflicto). */
    int tocarRevision(UUID bufeteId, UUID usuarioId, int revisionEsperada);

    int actualizarActivo(UUID bufeteId, UUID usuarioId, boolean activo);

    int actualizarIdoneidad(UUID bufeteId, UUID usuarioId, String referencia, LocalDate vigenteHasta);

    int actualizarClave(UUID usuarioId, String passwordHash);

    long contarAdministradoresActivosExcepto(UUID bufeteId, UUID usuarioId);

    /** True si el correo ya pertenece a un integrante visible en este bufete. */
    boolean existeEmail(UUID bufeteId, String email);

    /** True si el bufete es una practica INDIVIDUAL que ya tiene su abogado principal activo (V18). */
    boolean practicaIndividualConAbogado(UUID bufeteId);

    /** Candidatos activos; {@code soloIdoneos} exige idoneidad profesional vigente (titulares de cartera, HU-010). */
    List<Candidato> selector(UUID bufeteId, Rol rol, boolean soloIdoneos);

    /** Fuerza la validacion inmediata de los triggers diferidos de roles / ultimo administrador. */
    void exigirRestriccionesInmediatas();
}
