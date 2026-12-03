package pa.tramites.portal.seguridad;

/** Operaciones de la matriz rol x operacion (PLANIFICACION 5.3). El orden es el numero de fila de la matriz. */
public enum Permiso {
    CONSULTAR_CARTERA("Consultar cartera"),
    PREPARAR_BORRADOR("Preparar borrador"),
    ASIGNAR_TITULAR_RESPONSABLE("Asignar titular o responsable"),
    REGISTRAR_PODER("Registrar poder"),
    REVISAR_APROBAR("Revisar y aprobar"),
    REGISTRAR_ACTUACION("Registrar actuación"),
    CREAR_CORREGIR_CLIENTE("Crear/corregir cliente, RUEX"),
    DELEGAR("Delegar / revocar delegación"),
    ADJUNTAR_DOCUMENTOS("Adjuntar/reemplazar/retirar documentos"),
    DESCARGAR_ADJUNTO("Descargar adjunto"),
    EJECUTAR_COMPROBACION("Ejecutar comprobación TE/CSS/RP"),
    REMITIR_REVISION("Remitir a revisión"),
    GESTIONAR_EQUIPO("Gestionar personal, roles, invitaciones, 2FA de miembros"),
    CONSULTAR_AUDITORIA("Consultar auditoría"),
    REPORTES("Reportes e indicadores / exportar informe"),
    LICENCIA("Licencia: consultar / iniciar pago"),
    PRIVACIDAD("Privacidad: retención, derechos, incidentes"),
    PUBLICAR_CATALOGO("Catálogo de trámites (publicar versión)"),
    SOPORTE_EXCEPCIONAL("Acceso excepcional de soporte"),
    CREAR_EXPEDIENTE("Crear expediente");

    private final String operacion;

    Permiso(String operacion) {
        this.operacion = operacion;
    }

    public String operacion() {
        return operacion;
    }

    /** Numero de fila en la matriz del plan (1..20). */
    public int fila() {
        return ordinal() + 1;
    }
}
