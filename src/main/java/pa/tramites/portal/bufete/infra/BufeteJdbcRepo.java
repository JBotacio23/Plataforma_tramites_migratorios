package pa.tramites.portal.bufete.infra;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.bufete.app.BufeteRepositorio;
import pa.tramites.portal.bufete.dominio.Bufete;
import pa.tramites.portal.bufete.dominio.ModoBufete;
import pa.tramites.portal.bufete.dominio.TipoOrganizacion;

/** SQL parametrizado del bufete. RLS: un integrante solo ve su propio bufete. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class BufeteJdbcRepo implements BufeteRepositorio {
    private static final String P_RAZON = "razon";
    private static final String P_REVISION = "revision";


    private final JdbcClient jdbc;

    public BufeteJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Bufete> buscar(UUID bufeteId) {
        return jdbc.sql("""
                SELECT bufete_id, razon_social, contacto_nombre, contacto_email::text AS contacto_email, contacto_telefono,
                       modo, umbral_alerta_dias, plazo_derechos_dias_habiles, activo, revision, tipo_organizacion
                  FROM portal.bufete WHERE bufete_id = :id""")
                .param("id", bufeteId)
                .query((rs, n) -> new Bufete(rs.getObject("bufete_id", UUID.class), rs.getString("razon_social"),
                        rs.getString("contacto_nombre"), rs.getString("contacto_email"),
                        rs.getString("contacto_telefono"), rs.getString("modo"), rs.getInt("umbral_alerta_dias"),
                        rs.getInt("plazo_derechos_dias_habiles"), rs.getBoolean("activo"), rs.getInt(P_REVISION),
                        rs.getString("tipo_organizacion")))
                .optional();
    }

    @Override
    public int actualizar(UUID bufeteId, String razonSocial, String contactoNombre, String contactoEmail,
                          String contactoTelefono, int umbralAlertaDias, int plazoDerechosDiasHabiles, int revision) {
        return jdbc.sql("""
                UPDATE portal.bufete
                   SET razon_social = :razon, contacto_nombre = :nombre, contacto_email = CAST(:email AS citext),
                       contacto_telefono = :telefono, umbral_alerta_dias = :umbral,
                       plazo_derechos_dias_habiles = :plazo, revision = revision + 1
                 WHERE bufete_id = :id AND revision = :revision""")
                .param(P_RAZON, razonSocial)
                .param("nombre", contactoNombre)
                .param("email", contactoEmail)
                .param("telefono", contactoTelefono)
                .param("umbral", umbralAlertaDias)
                .param("plazo", plazoDerechosDiasHabiles)
                .param("id", bufeteId)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public int actualizarUmbral(UUID bufeteId, int umbralAlertaDias, int revision) {
        return jdbc.sql("UPDATE portal.bufete SET umbral_alerta_dias = :umbral, revision = revision + 1 WHERE bufete_id = :id AND revision = :revision")
                .param("umbral", umbralAlertaDias)
                .param("id", bufeteId)
                .param(P_REVISION, revision)
                .update();
    }

    @Override
    public List<Resumen> listarParaProveedor() {
        return jdbc.sql("""
                SELECT bufete_id, razon_social, modo, activo, tipo_organizacion
                  FROM portal.v_bufete_proveedor ORDER BY razon_social""")
                .query((rs, n) -> new Resumen(rs.getObject("bufete_id", UUID.class), rs.getString("razon_social"),
                        rs.getString("modo"), rs.getBoolean("activo"), rs.getString("tipo_organizacion")))
                .list();
    }

    @Override
    public Optional<UUID> buscarPorRazonSocial(String razonSocial) {
        return jdbc.sql("SELECT bufete_id FROM portal.v_bufete_proveedor WHERE razon_social = :razon ORDER BY bufete_id LIMIT 1")
                .param(P_RAZON, razonSocial)
                .query(UUID.class)
                .optional();
    }

    @Override
    public UUID crear(String razonSocial, String contactoNombre, String contactoEmail, String contactoTelefono,
                      ModoBufete modo, TipoOrganizacion tipo) {
        return jdbc.sql("SELECT portal.fn_crear_bufete(:razon, :nombre, CAST(:email AS citext), :telefono, :modo, :tipo)")
                .param(P_RAZON, razonSocial)
                .param("nombre", contactoNombre)
                .param("email", contactoEmail)
                .param("telefono", contactoTelefono)
                .param("modo", modo.name())
                .param("tipo", tipo.name())
                .query(UUID.class)
                .single();
    }
}
