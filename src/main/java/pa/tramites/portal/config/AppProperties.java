package pa.tramites.portal.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Propiedades de la aplicacion ({@code app.*}). Los valores sensibles llegan por variables de entorno (R-02).
 *
 * @param baseUrl      URL publica base usada para construir enlaces de invitacion y recuperacion
 * @param cryptoKey    clave AES-256 en base64 (32 bytes) para cifrar enlaces salientes; obligatoria
 * @param docsPublicas expone /v3/api-docs y Swagger UI sin sesion (solo perfiles dev/test)
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @DefaultValue("http://localhost:8080") String baseUrl,
        String cryptoKey,
        @DefaultValue("false") boolean docsPublicas,
        @DefaultValue Sesion sesion,
        @DefaultValue Login login,
        @DefaultValue Limites limites,
        @DefaultValue Invitacion invitacion,
        @DefaultValue Recuperacion recuperacion,
        @DefaultValue Semilla semilla,
        @DefaultValue Documentos documentos) {

    /**
     * Documentos y adjuntos (F6): limite de tamano, tipos admitidos (por contenido), analizador ({@code heuristico} o
     * {@code clamav}), tope del paquete ZIP y cron de la revision de vigencias ({@code -} la desactiva).
     */
    public record Documentos(
            @DefaultValue("10485760") long maxBytes,
            @DefaultValue({"application/pdf", "image/jpeg", "image/png"}) java.util.List<String> mimePermitidos,
            @DefaultValue("heuristico") String analizador,
            @DefaultValue("localhost") String clamavHost,
            @DefaultValue("3310") int clamavPuerto,
            @DefaultValue("125829120") long maxPaqueteBytes,
            @DefaultValue("0 30 3 * * *") String vigenciaCron,
            @DefaultValue("50") int pdfMaxPaginas,
            java.util.Map<String, Integer> pdfMaxPaginasPorTipo) {

        /** Maximo de paginas de un PDF del tipo indicado (codigo de catalogo); sin valor propio, el general. */
        public int maxPaginasPdf(String tipoDocumento) {
            Integer propio = pdfMaxPaginasPorTipo == null || tipoDocumento == null ? null
                    : pdfMaxPaginasPorTipo.get(tipoDocumento);
            return propio != null && propio > 0 ? Math.min(propio, pdfMaxPaginas) : pdfMaxPaginas;
        }
    }

    /** Caducidad de sesion: inactividad y duracion absoluta. */
    public record Sesion(@DefaultValue("15") int idleMinutos, @DefaultValue("8") int absolutaHoras) { }

    /** Bloqueo temporal por intentos fallidos. */
    public record Login(@DefaultValue("5") int maxIntentos, @DefaultValue("15") int bloqueoMinutos) { }

    /** Limitacion de tasa por IP en endpoints publicos de autenticacion. */
    public record Limites(@DefaultValue("30") int authPorMinuto) { }

    /** Invitaciones: validez en dias (maximo 7 por restriccion de BD). */
    public record Invitacion(@DefaultValue("5") int diasValidez) { }

    /** Enlaces de recuperacion: validez en minutos (maximo 30 por restriccion de BD). */
    public record Recuperacion(@DefaultValue("30") int minutosValidez) { }

    /** Semilla de demostracion. */
    public record Semilla(
            @DefaultValue("false") boolean habilitada,
            @DefaultValue("1") int bufetes,
            @DefaultValue("secrets/credenciales-semilla.local.txt") String rutaCredenciales) { }
}
