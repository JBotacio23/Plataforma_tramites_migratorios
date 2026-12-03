package pa.tramites.portal.auth.infra;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.auth.app.DosFactoresRepositorio;

/** SQL parametrizado del segundo factor. Las dos tablas de cuentas se eligen con sentencias constantes. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class DosFactoresJdbcRepo implements DosFactoresRepositorio {

    private static final String P_ID = "id";
    private static final String P_TIPO = "tipo";
    private static final String P_PASO = "paso";

    private final JdbcClient jdbc;

    public DosFactoresJdbcRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Estado> estado(boolean proveedor, UUID id) {
        return jdbc.sql(proveedor
                        ? "SELECT mfa_activo, mfa_secreto_cifrado FROM portal.proveedor_usuario WHERE proveedor_id = :id"
                        : "SELECT mfa_activo, mfa_secreto_cifrado FROM portal.miembro WHERE usuario_id = :id")
                .param(P_ID, id)
                .query((rs, n) -> new Estado(rs.getBoolean("mfa_activo"), rs.getBytes("mfa_secreto_cifrado")))
                .optional();
    }

    @Override
    public void activar(boolean proveedor, UUID id, byte[] secretoCifrado, long paso) {
        int filas = jdbc.sql(proveedor
                        ? "UPDATE portal.proveedor_usuario SET mfa_activo = true, mfa_secreto_cifrado = :secreto,"
                                + " mfa_ultimo_paso = :paso WHERE proveedor_id = :id"
                        : "UPDATE portal.miembro SET mfa_activo = true, mfa_secreto_cifrado = :secreto,"
                                + " mfa_ultimo_paso = :paso WHERE usuario_id = :id")
                .param("secreto", secretoCifrado)
                .param(P_PASO, paso)
                .param(P_ID, id)
                .update();
        exigirUna(filas);
    }

    @Override
    public boolean consumirPaso(boolean proveedor, UUID id, long paso) {
        return jdbc.sql(proveedor
                        ? "UPDATE portal.proveedor_usuario SET mfa_ultimo_paso = :paso WHERE proveedor_id = :id"
                                + " AND mfa_activo AND (mfa_ultimo_paso IS NULL OR mfa_ultimo_paso < :paso)"
                        : "UPDATE portal.miembro SET mfa_ultimo_paso = :paso WHERE usuario_id = :id"
                                + " AND mfa_activo AND (mfa_ultimo_paso IS NULL OR mfa_ultimo_paso < :paso)")
                .param(P_PASO, paso)
                .param(P_ID, id)
                .update() == 1;
    }

    @Override
    public void reemplazarCodigos(boolean proveedor, UUID id, List<byte[]> huellas) {
        invalidarCodigos(proveedor, id);
        for (byte[] huella : huellas) {
            jdbc.sql("INSERT INTO portal.mfa_codigo_recuperacion (sujeto_tipo, sujeto_id, codigo_hash)"
                            + " VALUES (:tipo, :id, :huella)")
                    .param(P_TIPO, tipo(proveedor))
                    .param(P_ID, id)
                    .param("huella", huella)
                    .update();
        }
    }

    @Override
    public boolean consumirCodigo(boolean proveedor, UUID id, byte[] huella) {
        return jdbc.sql("UPDATE portal.mfa_codigo_recuperacion SET usado_en = now()"
                        + " WHERE sujeto_tipo = :tipo AND sujeto_id = :id AND codigo_hash = :huella AND usado_en IS NULL")
                .param(P_TIPO, tipo(proveedor))
                .param(P_ID, id)
                .param("huella", huella)
                .update() == 1;
    }

    @Override
    public int codigosDisponibles(boolean proveedor, UUID id) {
        return jdbc.sql("SELECT count(*) FROM portal.mfa_codigo_recuperacion"
                        + " WHERE sujeto_tipo = :tipo AND sujeto_id = :id AND usado_en IS NULL")
                .param(P_TIPO, tipo(proveedor))
                .param(P_ID, id)
                .query(Integer.class)
                .single();
    }

    @Override
    public void restablecer(boolean proveedor, UUID id) {
        int filas = jdbc.sql(proveedor
                        ? "UPDATE portal.proveedor_usuario SET mfa_activo = false, mfa_secreto_cifrado = NULL,"
                                + " mfa_ultimo_paso = NULL WHERE proveedor_id = :id"
                        : "UPDATE portal.miembro SET mfa_activo = false, mfa_secreto_cifrado = NULL,"
                                + " mfa_ultimo_paso = NULL WHERE usuario_id = :id")
                .param(P_ID, id)
                .update();
        exigirUna(filas);
        invalidarCodigos(proveedor, id);
    }

    private void invalidarCodigos(boolean proveedor, UUID id) {
        jdbc.sql("UPDATE portal.mfa_codigo_recuperacion SET usado_en = now()"
                        + " WHERE sujeto_tipo = :tipo AND sujeto_id = :id AND usado_en IS NULL")
                .param(P_TIPO, tipo(proveedor))
                .param(P_ID, id)
                .update();
    }

    private static String tipo(boolean proveedor) {
        return proveedor ? "PROVEEDOR" : "MIEMBRO";
    }

    private static void exigirUna(int filas) {
        if (filas != 1) {
            throw new IllegalStateException("No se actualizó el segundo factor de la cuenta");
        }
    }
}
