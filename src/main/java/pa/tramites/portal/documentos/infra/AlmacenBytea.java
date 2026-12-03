package pa.tramites.portal.documentos.infra;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pa.tramites.portal.documentos.app.AlmacenDocumental;

/**
 * Almacen BYTEA: el contenido vive en {@code portal.documento_blob} (tabla aparte, para que los listados nunca lo
 * carguen). Escribe y lee por flujo ({@code setBinaryStream / getBinaryStream}). El rol de la aplicacion no puede
 * actualizar el contenido y solo puede borrarlo de documentos RECHAZADOS (trigger).
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class AlmacenBytea implements AlmacenDocumental {

    private final JdbcTemplate jdbc;

    public AlmacenBytea(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void guardar(UUID bufeteId, UUID documentoId, InputStream contenido, long longitud) {
        jdbc.update("INSERT INTO portal.documento_blob (documento_id, bufete_id, contenido) VALUES (?, ?, ?)", ps -> {
            ps.setObject(1, documentoId);
            ps.setObject(2, bufeteId);
            ps.setBinaryStream(3, contenido, longitud);
        });
    }

    @Override
    public boolean leer(UUID bufeteId, UUID documentoId, OutputStream destino) {
        ResultSetExtractor<Boolean> extractor = rs -> {
            if (!rs.next()) {
                return false;
            }
            try (InputStream in = rs.getBinaryStream(1)) {
                in.transferTo(destino);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return true;
        };
        return Boolean.TRUE.equals(jdbc.query("SELECT contenido FROM portal.documento_blob WHERE bufete_id = ? AND documento_id = ?",
                ps -> {
                    ps.setObject(1, bufeteId);
                    ps.setObject(2, documentoId);
                }, extractor));
    }

    @Override
    public int eliminar(UUID bufeteId, UUID documentoId) {
        return jdbc.update("DELETE FROM portal.documento_blob WHERE bufete_id = ? AND documento_id = ?", ps -> {
            ps.setObject(1, bufeteId);
            ps.setObject(2, documentoId);
        });
    }
}
