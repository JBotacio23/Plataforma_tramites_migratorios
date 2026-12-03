package pa.tramites.portal.comun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotencia de las escrituras criticas (HU-100): remitir, aprobar, observar, subsanar, registrar actuaciones y
 * comprobar con entidades. La cabecera {@code Idempotency-Key} es OBLIGATORIA; repetir la misma clave con la misma
 * peticion devuelve la MISMA respuesta sin repetir efectos; la misma clave con otra peticion es un error. Solo se
 * guardan respuestas correctas (un error no se "repite": se corrige y se reintenta con la misma clave).
 *
 * <p>Dos modos: {@link #ejecutar} (una sola transaccion, serializada por bloqueo consultivo de la clave) y
 * {@link #reservar} / {@link #completar} / {@link #liberar} para flujos que llaman a un sistema externo FUERA de la
 * transaccion (no se retiene ninguna transaccion durante la llamada).
 */
@Service
public class IdempotenciaService {

    /** Respuesta y si procede de una peticion anterior ({@code Idempotent-Replay: true}). */
    public record Resultado<T>(T cuerpo, boolean repetido) { }

    private static final Pattern CLAVE = Pattern.compile("^[A-Za-z0-9._:-]{8,100}$");
    private static final int ESTADO_RESERVADA = 0;
    private static final int ESTADO_COMPLETADA = 200;
    /** Una reserva sin completar mas antigua que esto se considera abandonada (proceso caido). */
    private static final long RESERVA_VENCE_SEGUNDOS = 180;

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public IdempotenciaService(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** Valida la cabecera: obligatoria, 8 a 100 caracteres de [A-Za-z0-9._:-]. */
    public static String clave(String cabecera) {
        if (cabecera == null || cabecera.isBlank()) {
            throw ApiException.solicitudInvalida("IDEMPOTENCIA_REQUERIDA",
                    "Esta operación exige la cabecera Idempotency-Key (un identificador único por intento del usuario).");
        }
        String limpia = cabecera.trim();
        if (!CLAVE.matcher(limpia).matches()) {
            throw ApiException.solicitudInvalida("IDEMPOTENCIA_INVALIDA",
                    "Idempotency-Key debe tener entre 8 y 100 caracteres (letras, números, punto, guion, guion bajo o dos puntos).");
        }
        return limpia;
    }

    private record Fila(String ruta, byte[] huella, int estado, String respuesta, OffsetDateTime creadoEn) { }

    // ===== modo transaccion unica =====

    @Transactional
    public <T> Resultado<T> ejecutar(UUID usuario, String clave, String ruta, Object peticion, Class<T> tipo,
                                     Supplier<T> operacion) {
        byte[] huella = huella(ruta, peticion);
        bloquear(usuario, clave);
        Optional<Fila> previa = fila(usuario, clave);
        if (previa.isPresent()) {
            return new Resultado<>(repetir(previa.get(), ruta, huella, tipo), true);
        }
        T cuerpo = operacion.get();
        insertar(usuario, clave, ruta, huella, ESTADO_COMPLETADA, json(cuerpo));
        return new Resultado<>(cuerpo, false);
    }

    // ===== modo reserva (llamadas externas fuera de la transaccion) =====

    /** Reserva la clave; si ya hay una respuesta guardada la devuelve (repeticion). Se invoca dentro de una transaccion. */
    @Transactional
    public <T> Optional<T> reservar(UUID usuario, String clave, String ruta, Object peticion, Class<T> tipo) {
        byte[] huella = huella(ruta, peticion);
        bloquear(usuario, clave);
        Optional<Fila> previa = fila(usuario, clave);
        if (previa.isPresent()) {
            Fila f = previa.get();
            if (f.estado() == ESTADO_RESERVADA) {
                if (f.creadoEn().isAfter(OffsetDateTime.now().minusSeconds(RESERVA_VENCE_SEGUNDOS))) {
                    throw ApiException.conflicto("SOLICITUD_EN_CURSO",
                            "Una solicitud con esta Idempotency-Key sigue en curso; espere su respuesta.");
                }
                jdbc.sql("DELETE FROM portal.idempotencia WHERE usuario_id = :u AND clave = :c")
                        .param("u", usuario).param("c", clave).update();
            } else {
                return Optional.of(repetir(f, ruta, huella, tipo));
            }
        }
        insertar(usuario, clave, ruta, huella, ESTADO_RESERVADA, null);
        return Optional.empty();
    }

    /** Guarda la respuesta definitiva de una clave reservada. */
    @Transactional
    public void completar(UUID usuario, String clave, Object respuesta) {
        jdbc.sql("""
                UPDATE portal.idempotencia SET estado_http = :estado, respuesta = CAST(:respuesta AS jsonb)
                 WHERE usuario_id = :u AND clave = :c
            """)
                .param("estado", ESTADO_COMPLETADA)
                .param("respuesta", json(respuesta))
                .param("u", usuario)
                .param("c", clave)
                .update();
    }

    /** Libera una reserva no completada (la operacion fallo): el usuario puede reintentar con la misma clave. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void liberar(UUID usuario, String clave) {
        jdbc.sql("DELETE FROM portal.idempotencia WHERE usuario_id = :u AND clave = :c AND estado_http = :reservada")
                .param("u", usuario).param("c", clave).param("reservada", ESTADO_RESERVADA).update();
    }

    // ===== internos =====

    private void bloquear(UUID usuario, String clave) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:k, 0))")
                .param("k", usuario + "|" + clave)
                .query((rs, n) -> 1)
                .list();
    }

    private Optional<Fila> fila(UUID usuario, String clave) {
        List<Fila> filas = jdbc.sql("""
                SELECT ruta, huella_peticion, estado_http, respuesta::text AS respuesta, creado_en
                  FROM portal.idempotencia WHERE usuario_id = :u AND clave = :c
            """)
                .param("u", usuario)
                .param("c", clave)
                .query((rs, n) -> new Fila(rs.getString("ruta"), rs.getBytes("huella_peticion"), rs.getInt("estado_http"),
                        rs.getString("respuesta"), rs.getObject("creado_en", OffsetDateTime.class)))
                .list();
        return filas.stream().findFirst();
    }

    private void insertar(UUID usuario, String clave, String ruta, byte[] huella, int estado, String respuesta) {
        jdbc.sql("""
                INSERT INTO portal.idempotencia (usuario_id, clave, ruta, huella_peticion, estado_http, respuesta)
                VALUES (:u, :c, :ruta, :huella, :estado, CAST(:respuesta AS jsonb))
            """)
                .param("u", usuario)
                .param("c", clave)
                .param("ruta", ruta)
                .param("huella", huella)
                .param("estado", estado)
                .param("respuesta", respuesta)
                .update();
    }

    private <T> T repetir(Fila previa, String ruta, byte[] huella, Class<T> tipo) {
        if (!previa.ruta().equals(ruta) || !Arrays.equals(previa.huella(), huella)) {
            throw ApiException.invalido("IDEMPOTENCIA_CONFLICTO",
                    "Esa Idempotency-Key ya se usó con otra petición; use una clave nueva para una operación distinta.");
        }
        try {
            return mapper.readValue(previa.respuesta(), tipo);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Respuesta idempotente ilegible", e);
        }
    }

    private byte[] huella(String ruta, Object peticion) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            return sha.digest((ruta + "|" + json(peticion)).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String json(Object valor) {
        try {
            return mapper.writeValueAsString(valor == null ? "" : valor);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Valor no serializable", e);
        }
    }
}
