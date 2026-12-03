package pa.tramites.portal.semilla.infra;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.semilla.app.SemillaCarteraRepositorio;

/** SQL parametrizado de la semilla de cartera/expedientes (corre como tm_app: triggers, CHECK y RLS aplican). */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class SemillaCarteraJdbcRepo implements SemillaCarteraRepositorio {

    private static final String P_MODALIDAD = "modalidad";

    private static final String P_BUFETE = "bufete";
    private static final String P_CLIENTE = "cliente";
    private static final String P_VERSION = "version";
    private static final String P_EXPEDIENTE = "expediente";
    private static final String P_RESPONSABLE = "responsable";

    private final JdbcClient jdbc;

    public SemillaCarteraJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> miembro(UUID bufeteId, String email) {
        return jdbc.sql("SELECT usuario_id FROM portal.miembro WHERE bufete_id = :bufete AND email = CAST(:email AS citext)")
                .param(P_BUFETE, bufeteId)
                .param("email", email)
                .query(UUID.class)
                .optional();
    }

    @Override
    public Optional<UUID> cliente(UUID bufeteId, short nacionalidadId, String pasaporte) {
        return jdbc.sql("""
                SELECT cliente_id FROM portal.cliente
                 WHERE bufete_id = :bufete AND nacionalidad_id = :nacionalidad
                   AND pasaporte_norm = upper(regexp_replace(:pasaporte, '[^A-Za-z0-9]', '', 'g'))
            """)
                .param(P_BUFETE, bufeteId)
                .param("nacionalidad", nacionalidadId)
                .param("pasaporte", pasaporte)
                .query(UUID.class)
                .optional();
    }

    @Override
    public Optional<UUID> clientePorPasaporte(UUID bufeteId, String pasaporte) {
        return jdbc.sql("SELECT cliente_id FROM portal.cliente WHERE bufete_id = :bufete AND pasaporte = :pasaporte")
                .param(P_BUFETE, bufeteId)
                .param("pasaporte", pasaporte)
                .query(UUID.class)
                .optional();
    }

    @Override
    public UUID insertarCliente(UUID bufeteId, Cliente c, UUID titularId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO portal.cliente (cliente_id, bufete_id, nombres, apellidos, fecha_nacimiento, nacionalidad_id,
                                            pasaporte, ruex, abogado_titular_id, creado_por)
                VALUES (:id, :bufete, :nombres, :apellidos, :nacimiento, :nacionalidad, :pasaporte,
                        CAST(:ruex AS text), :titular, :titular)
            """)
                .param("id", id)
                .param(P_BUFETE, bufeteId)
                .param("nombres", c.nombres())
                .param("apellidos", c.apellidos())
                .param("nacimiento", c.fechaNacimiento())
                .param("nacionalidad", c.nacionalidadId())
                .param("pasaporte", c.pasaporte())
                .param("ruex", c.ruex())
                .param("titular", titularId)
                .update();
        return id;
    }

    @Override
    public void archivarCliente(UUID bufeteId, UUID clienteId) {
        jdbc.sql("""
                UPDATE portal.cliente SET estado = 'ARCHIVADO', archivado_en = now(), revision = revision + 1
                 WHERE bufete_id = :bufete AND cliente_id = :cliente AND estado = 'ACTIVO'
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .update();
    }

    @Override
    public void delegar(UUID bufeteId, UUID asistenteId, UUID clienteId, UUID expedienteId, UUID otorgante,
                        boolean permiteEdicion, boolean revocada) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO portal.delegacion (delegacion_id, bufete_id, asistente_id, cliente_id, expediente_id,
                                               permite_edicion, otorgada_por, desde)
                VALUES (:id, :bufete, :asistente, :cliente, CAST(:expediente AS uuid), :edicion, :otorgante,
                        now() - interval '2 days')
            """)
                .param("id", id)
                .param(P_BUFETE, bufeteId)
                .param("asistente", asistenteId)
                .param(P_CLIENTE, clienteId)
                .param(P_EXPEDIENTE, expedienteId)
                .param("edicion", permiteEdicion)
                .param("otorgante", otorgante)
                .update();
        if (revocada) {
            jdbc.sql("""
                    UPDATE portal.delegacion
                       SET revocada_en = now() - interval '1 day', revocada_por = :otorgante,
                           motivo_revocacion = 'Demostración: delegación revocada'
                     WHERE bufete_id = :bufete AND delegacion_id = :id
            """)
                    .param("otorgante", otorgante)
                    .param(P_BUFETE, bufeteId)
                    .param("id", id)
                    .update();
        }
    }

    @Override
    public Optional<UUID> expediente(UUID bufeteId, UUID clienteId, String modalidad) {
        return jdbc.sql("""
                SELECT e.expediente_id FROM portal.expediente e
                  JOIN catalogo.modalidad m ON m.modalidad_id = e.modalidad_id
                 WHERE e.bufete_id = :bufete AND e.cliente_id = :cliente AND m.codigo = :modalidad
                 ORDER BY e.creado_en LIMIT 1
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .param(P_MODALIDAD, modalidad)
                .query(UUID.class)
                .optional();
    }

    @Override
    public int vencerUnaComprobacion(UUID bufeteId, UUID expedienteId) {
        return jdbc.sql("""
                UPDATE portal.consulta_externa SET valida_hasta = portal.fn_hoy() - 1
                 WHERE bufete_id = :bufete AND consulta_id = (
                       SELECT c.consulta_id FROM portal.consulta_externa c
                        WHERE c.bufete_id = :bufete AND c.expediente_id = :expediente AND c.vigente AND c.estado = 'COINCIDE'
                        ORDER BY c.consultada_en, c.consulta_id LIMIT 1)
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .update();
    }

    @Override
    public UUID insertarExpediente(UUID bufeteId, UUID clienteId, UUID responsableId, UUID revisorId, Expediente d) {
        UUID id = UUID.randomUUID();
        UUID v1 = UUID.randomUUID();
        UUID v2 = d.version() == EscenarioVersion.SUBSANACION ? UUID.randomUUID() : null;
        UUID actual = v2 != null ? v2 : v1;
        String codigo = jdbc.sql("select portal.fn_siguiente_codigo_expediente()").query(String.class).single();
        UUID formulario = jdbc.sql("""
                SELECT fv.formulario_version_id FROM catalogo.formulario_version fv
                  JOIN catalogo.modalidad m ON m.modalidad_id = fv.modalidad_id
                 WHERE m.codigo = :modalidad AND fv.estado = 'PUBLICADA'
            """)
                .param(P_MODALIDAD, d.modalidad())
                .query(UUID.class)
                .single();
        jdbc.sql("""
                INSERT INTO portal.expediente (expediente_id, bufete_id, cliente_id, codigo, modalidad_id,
                       formulario_version_id, responsable_id, revisor_id, version_actual_id, fase, seguimiento, vence_en,
                       vence_motivo, es_demostracion, cerrado_en, creado_por)
                VALUES (:id, :bufete, :cliente, :codigo, (SELECT modalidad_id FROM catalogo.modalidad WHERE codigo = :modalidad),
                        :formulario, :responsable, CAST(:revisor AS uuid), :actual, :fase, :seguimiento,
                        CAST(:vence AS date), CAST(:motivo AS text), true,
                        CASE WHEN :cerrado THEN now() ELSE NULL END, :responsable)
            """)
                .param("id", id)
                .param(P_BUFETE, bufeteId)
                .param(P_CLIENTE, clienteId)
                .param("codigo", codigo)
                .param(P_MODALIDAD, d.modalidad())
                .param("formulario", formulario)
                .param(P_RESPONSABLE, responsableId)
                .param("revisor", revisorId)
                .param("actual", actual)
                .param("fase", d.fase())
                .param("seguimiento", d.seguimiento())
                .param("vence", d.venceEn())
                .param("motivo", d.venceMotivo())
                .param("cerrado", d.cerrado())
                .update();
        insertarVersiones(bufeteId, id, v1, v2, responsableId, revisorId, d);
        jdbc.sql("""
                INSERT INTO portal.requisito_expediente (bufete_id, version_id, requisito_def_id, aplica, estado)
                SELECT :bufete, :version, r.requisito_def_id, (r.aplica_si IS NULL),
                       CASE WHEN r.aplica_si IS NULL THEN 'SIN_EVIDENCIA' ELSE 'NO_APLICA' END
                  FROM catalogo.requisito_def r WHERE r.formulario_version_id = :formulario
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_VERSION, actual)
                .param("formulario", formulario)
                .update();
        return id;
    }

    private void insertarVersiones(UUID bufeteId, UUID expedienteId, UUID v1, UUID v2, UUID responsableId,
                                   UUID revisorId, Expediente d) {
        EscenarioVersion esc = d.version();
        String estado1 = switch (esc) {
            case BORRADOR -> "BORRADOR";
            case REMITIDA -> "REMITIDA";
            case SUBSANACION -> "SUPERADA";
            case APROBADA -> "APROBADA";
        };
        boolean remitida = esc != EscenarioVersion.BORRADOR;
        jdbc.sql("""
                INSERT INTO portal.expediente_version (version_id, bufete_id, expediente_id, numero, estado, remitida_en,
                       remitida_por, contenido_hash, aprobada_en, aprobada_por, aprobacion_demostracion)
                VALUES (:version, :bufete, :expediente, 1, :estado,
                        CASE WHEN :remitida THEN now() - interval '3 days' ELSE NULL END,
                        CASE WHEN :remitida THEN CAST(:responsable AS uuid) ELSE NULL END,
                        CASE WHEN :remitida THEN CAST(:hash AS bytea) ELSE NULL END,
                        CASE WHEN :estado = 'APROBADA' THEN now() - interval '1 day' ELSE NULL END,
                        CASE WHEN :estado = 'APROBADA' THEN CAST(:aprobador AS uuid) ELSE NULL END,
                        :estado = 'APROBADA')
            """)
                .param(P_VERSION, v1)
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .param("estado", estado1)
                .param("remitida", remitida)
                .param("hash", huella(v1))
                .param(P_RESPONSABLE, responsableId)
                .param("aprobador", revisorId == null ? responsableId : revisorId)
                .update();
        if (remitida) {
            jdbc.sql("""
                    INSERT INTO portal.expediente_version_preparador (bufete_id, version_id, usuario_id)
                    VALUES (:bufete, :version, :usuario)
            """)
                    .param(P_BUFETE, bufeteId)
                    .param(P_VERSION, v1)
                    .param("usuario", responsableId)
                    .update();
        }
        if (v2 != null) {
            jdbc.sql("""
                    INSERT INTO portal.expediente_version (version_id, bufete_id, expediente_id, numero, estado,
                           origen_version_id)
                    VALUES (:version, :bufete, :expediente, 2, 'BORRADOR', :origen)
            """)
                    .param(P_VERSION, v2)
                    .param(P_BUFETE, bufeteId)
                    .param(P_EXPEDIENTE, expedienteId)
                    .param("origen", v1)
                    .update();
        }
        hito(bufeteId, expedienteId, v1, "APERTURA");
        if (remitida) {
            hito(bufeteId, expedienteId, v1, "REMISION");
        }
        if (esc == EscenarioVersion.SUBSANACION) {
            hito(bufeteId, expedienteId, v1, "OBSERVACION");
        }
        if (esc == EscenarioVersion.APROBADA) {
            hito(bufeteId, expedienteId, v1, "APROBACION");
        }
        if (!"NO_PRESENTADO".equals(d.seguimiento())) {
            hito(bufeteId, expedienteId, v1, "PRESENTACION");
        }
    }

    /** SHA-256 sintetico del contenido congelado de la version de demostracion. */
    private static byte[] huella(UUID version) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256")
                    .digest(("DEMO-" + version).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void hito(UUID bufeteId, UUID expedienteId, UUID versionId, String tipo) {
        jdbc.sql("""
                INSERT INTO portal.expediente_hito (bufete_id, expediente_id, version_id, tipo)
                VALUES (:bufete, :expediente, :version, :tipo)
            """)
                .param(P_BUFETE, bufeteId)
                .param(P_EXPEDIENTE, expedienteId)
                .param(P_VERSION, versionId)
                .param("tipo", tipo)
                .update();
    }
}
