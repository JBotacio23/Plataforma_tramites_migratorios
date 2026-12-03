package pa.tramites.portal.verificaciones.dominio;

/** Origen de una comprobacion (CHECK de {@code consulta_externa.origen}), ortogonal a su estado. */
public enum OrigenConsulta {
    /** Respuesta de la entidad real. */
    ENTIDAD,
    /** Adaptador de demostracion: debe rotularse SIMULADO y no habilita aprobar en un bufete de produccion (G-22). */
    SIMULADO,
    /** Registro manual del abogado con su fuente y referencia (HU-083). */
    MANUAL
}
