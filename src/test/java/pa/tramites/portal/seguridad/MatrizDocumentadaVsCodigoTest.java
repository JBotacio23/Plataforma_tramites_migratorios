package pa.tramites.portal.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * HU-113: la matriz documentada (docs/seguridad/matriz-permisos.md) es exactamente la que aplica el codigo.
 * La documentacion no se versiona en el repositorio: sin el archivo local, la comparacion se omite.
 */
@Tag("HU-113")
class MatrizDocumentadaVsCodigoTest {

    private static final Pattern FILA = Pattern.compile("^\\|\\s*(\\d+)\\s*\\|\\s*([^|]+?)\\s*\\|(.*)\\|\\s*$");
    private static final Pattern NIVEL = Pattern.compile("\\*\\*([PCARN])\\*\\*");
    private static final Path MATRIZ = Path.of("docs", "seguridad", "matriz-permisos.md");

    @Test
    void cadaCeldaDeLaMatrizDocumentadaCoincideConElCodigo() throws IOException {
        assumeTrue(Files.exists(MATRIZ), "Sin documentacion local: se omite la comparacion con la matriz");
        List<String> lineas = Files.readAllLines(MATRIZ, StandardCharsets.UTF_8);
        int filas = 0;
        List<String> diferencias = new ArrayList<>();
        for (String linea : lineas) {
            Matcher m = FILA.matcher(linea);
            if (!m.matches()) {
                continue;
            }
            Permiso permiso = Permiso.values()[Integer.parseInt(m.group(1)) - 1];
            assertThat(m.group(2)).as("nombre de la operacion %d", permiso.fila()).isEqualTo(permiso.operacion());
            Matcher n = NIVEL.matcher(m.group(3));
            int col = 0;
            while (n.find()) {
                Rol rol = PermisoMatriz.ROLES[col];
                if (!PermisoMatriz.nivel(rol, permiso).name().equals(n.group(1))) {
                    diferencias.add(permiso + "/" + rol + ": doc=" + n.group(1) + " codigo=" + PermisoMatriz.nivel(rol, permiso));
                }
                col++;
            }
            assertThat(col).as("celdas por fila en %s", permiso).isEqualTo(PermisoMatriz.ROLES.length);
            filas++;
        }
        assertThat(filas).as("filas documentadas").isEqualTo(Permiso.values().length).isEqualTo(20);
        assertThat(diferencias).isEmpty();
    }

    @Test
    void noExisteRolSocioYElProveedorNoEsRolDeMiembro() throws IOException {
        for (Rol r : Rol.values()) {
            assertThat(r.name()).doesNotContainIgnoringCase("SOCIO");
        }
        assertThat(Rol.deMiembro()).doesNotContain(Rol.PROVEEDOR).hasSize(5);
        if (Files.exists(MATRIZ)) {
            assertThat(Files.readString(MATRIZ).toLowerCase()).contains("no existe rol «socio»");
        }
    }

    @Test
    void reglasClaveDeLaMatrizSeCumplenEnCodigo() {
        // Revisor no edita; asistente no remite/revisa; auditor solo lee; administrador sin acceso ordinario a la cartera.
        assertThat(PermisoMatriz.puede(java.util.Set.of(Rol.REVISOR), Permiso.PREPARAR_BORRADOR)).isFalse();
        assertThat(PermisoMatriz.puede(java.util.Set.of(Rol.ASISTENTE), Permiso.REMITIR_REVISION)).isFalse();
        assertThat(PermisoMatriz.puede(java.util.Set.of(Rol.ASISTENTE), Permiso.REVISAR_APROBAR)).isFalse();
        assertThat(PermisoMatriz.puede(java.util.Set.of(Rol.AUDITOR), Permiso.GESTIONAR_EQUIPO)).isFalse();
        assertThat(PermisoMatriz.mejor(java.util.Set.of(Rol.ADMINISTRADOR), Permiso.CONSULTAR_CARTERA)).isEqualTo(Nivel.A);
        assertThat(PermisoMatriz.mejor(java.util.Set.of(Rol.ABOGADO, Rol.REVISOR), Permiso.REVISAR_APROBAR)).isEqualTo(Nivel.P);
        assertThat(PermisoMatriz.mejor(java.util.Set.of(Rol.PROVEEDOR), Permiso.GESTIONAR_EQUIPO)).isEqualTo(Nivel.C);
        assertThat(PermisoMatriz.puede(java.util.Set.of(Rol.PROVEEDOR), Permiso.PUBLICAR_CATALOGO)).isTrue();
        assertThat(PermisoMatriz.puede(java.util.Set.of(Rol.ADMINISTRADOR), Permiso.PUBLICAR_CATALOGO)).isFalse();
    }
}
