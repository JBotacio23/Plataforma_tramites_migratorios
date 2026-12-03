package pa.tramites.portal.documentos.dominio;

/** Resultado del analisis: veredicto, nombre del analizador y motivo (sin datos personales). */
public record ResultadoAnalisis(Veredicto veredicto, String analizador, String motivo) {

    public static ResultadoAnalisis limpio(String analizador) {
        return new ResultadoAnalisis(Veredicto.LIMPIO, analizador, null);
    }
}
