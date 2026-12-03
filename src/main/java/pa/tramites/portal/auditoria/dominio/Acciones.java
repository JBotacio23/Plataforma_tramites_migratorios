package pa.tramites.portal.auditoria.dominio;

import java.util.Set;

/** Catalogo de acciones auditadas (valores estables de {@code auditoria_evento.accion}). */
public final class Acciones {

    public static final String LOGIN_OK = "LOGIN_OK";
    public static final String LOGIN_FALLIDO = "LOGIN_FALLIDO";
    public static final String LOGIN_BLOQUEADO = "LOGIN_BLOQUEADO";
    public static final String LOGOUT = "LOGOUT";
    public static final String SESION_CERRADA = "SESION_CERRADA";
    public static final String CLAVE_CAMBIADA = "CLAVE_CAMBIADA";
    public static final String RECUPERACION_SOLICITADA = "RECUPERACION_SOLICITADA";
    public static final String RECUPERACION_ENLACE_GENERADO = "RECUPERACION_ENLACE_GENERADO";
    public static final String CLAVE_RESTABLECIDA = "CLAVE_RESTABLECIDA";
    public static final String ACCESO_DENEGADO = "ACCESO_DENEGADO";
    public static final String MIEMBRO_CREADO = "MIEMBRO_CREADO";
    public static final String MIEMBRO_DESACTIVADO = "MIEMBRO_DESACTIVADO";
    public static final String MIEMBRO_REACTIVADO = "MIEMBRO_REACTIVADO";
    public static final String ROLES_CAMBIADOS = "ROLES_CAMBIADOS";
    public static final String IDONEIDAD_ACTUALIZADA = "IDONEIDAD_ACTUALIZADA";
    public static final String INVITACION_CREADA = "INVITACION_CREADA";
    public static final String INVITACION_REVOCADA = "INVITACION_REVOCADA";
    public static final String INVITACION_ACEPTADA = "INVITACION_ACEPTADA";
    public static final String BUFETE_CREADO = "BUFETE_CREADO";
    public static final String BUFETE_ACTUALIZADO = "BUFETE_ACTUALIZADO";
    public static final String SEMILLA_EJECUTADA = "SEMILLA_EJECUTADA";

    // F3: cartera y clientes
    public static final String CLIENTE_CREADO = "CLIENTE_CREADO";
    public static final String CLIENTE_ACTUALIZADO = "CLIENTE_ACTUALIZADO";
    public static final String RUEX_ACTUALIZADO = "RUEX_ACTUALIZADO";
    public static final String TITULAR_ASIGNADO = "TITULAR_ASIGNADO";
    public static final String CLIENTE_ARCHIVADO = "CLIENTE_ARCHIVADO";
    public static final String CLIENTE_REACTIVADO = "CLIENTE_REACTIVADO";
    public static final String DELEGACION_OTORGADA = "DELEGACION_OTORGADA";
    public static final String DELEGACION_REVOCADA = "DELEGACION_REVOCADA";

    // F4: catalogo, expedientes y avisos
    public static final String EXPEDIENTE_CREADO = "EXPEDIENTE_CREADO";
    public static final String RESPONSABLE_REASIGNADO = "RESPONSABLE_REASIGNADO";
    public static final String REVISOR_ASIGNADO = "REVISOR_ASIGNADO";
    public static final String VENCIMIENTO_REGISTRADO = "VENCIMIENTO_REGISTRADO";
    public static final String ALERTA_PLAZO_GENERADA = "ALERTA_PLAZO_GENERADA";
    public static final String AJUSTE_ALERTAS_ACTUALIZADO = "AJUSTE_ALERTAS_ACTUALIZADO";
    public static final String CATALOGO_VERSION_CREADA = "CATALOGO_VERSION_CREADA";
    public static final String CATALOGO_VERSION_EDITADA = "CATALOGO_VERSION_EDITADA";
    public static final String CATALOGO_VERSION_PUBLICADA = "CATALOGO_VERSION_PUBLICADA";
    public static final String CATALOGO_VERSION_RETIRADA = "CATALOGO_VERSION_RETIRADA";

    // F5: formularios, poder y autorizacion de consulta
    public static final String FORMULARIO_GUARDADO = "FORMULARIO_GUARDADO";
    public static final String PODER_REGISTRADO = "PODER_REGISTRADO";
    public static final String PODER_DOCUMENTO_ADJUNTADO = "PODER_DOCUMENTO_ADJUNTADO";
    public static final String PODER_APROBADO = "PODER_APROBADO";
    public static final String PODER_RECHAZADO = "PODER_RECHAZADO";
    public static final String PODER_REVOCADO = "PODER_REVOCADO";
    public static final String AUTORIZACION_CONSULTA_REGISTRADA = "AUTORIZACION_CONSULTA_REGISTRADA";
    public static final String AUTORIZACION_CONSULTA_REVOCADA = "AUTORIZACION_CONSULTA_REVOCADA";

    // F6: documentos y adjuntos
    public static final String DOCUMENTO_SUBIDO = "DOCUMENTO_SUBIDO";
    public static final String DOCUMENTO_RECHAZADO = "DOCUMENTO_RECHAZADO";
    public static final String DOCUMENTO_EN_CUARENTENA = "DOCUMENTO_EN_CUARENTENA";
    public static final String DOCUMENTO_REANALIZADO = "DOCUMENTO_REANALIZADO";
    public static final String DOCUMENTO_CATALOGADO = "DOCUMENTO_CATALOGADO";
    public static final String DOCUMENTO_DESCARGADO = "DOCUMENTO_DESCARGADO";
    public static final String ADJUNTO_CREADO = "ADJUNTO_CREADO";
    public static final String ADJUNTO_REEMPLAZADO = "ADJUNTO_REEMPLAZADO";
    public static final String ADJUNTO_RETIRADO = "ADJUNTO_RETIRADO";
    public static final String ADJUNTO_REUTILIZADO = "ADJUNTO_REUTILIZADO";
    public static final String ADJUNTO_VENCIDO = "ADJUNTO_VENCIDO";
    public static final String PAQUETE_EXPORTADO = "PAQUETE_EXPORTADO";

    // F7: verificaciones con entidades (sin datos personales en el detalle)
    public static final String INTEGRACION_ACTUALIZADA = "INTEGRACION_ACTUALIZADA";
    public static final String INTEGRACION_PROBADA = "INTEGRACION_PROBADA";
    public static final String COMPROBACION_EJECUTADA = "COMPROBACION_EJECUTADA";
    public static final String COMPROBACION_REINTENTADA = "COMPROBACION_REINTENTADA";
    public static final String COMPROBACION_MANUAL_REGISTRADA = "COMPROBACION_MANUAL_REGISTRADA";
    public static final String COMPROBACIONES_INVALIDADAS = "COMPROBACIONES_INVALIDADAS";
    public static final String COMPROBACIONES_CADUCADAS = "COMPROBACIONES_CADUCADAS";

    // F8: revision independiente, subsanacion y seguimiento SNM
    public static final String EXPEDIENTE_REMITIDO = "EXPEDIENTE_REMITIDO";
    public static final String DOCUMENTO_ACEPTADO = "DOCUMENTO_ACEPTADO";
    public static final String DOCUMENTO_OBSERVADO = "DOCUMENTO_OBSERVADO";
    public static final String EXPEDIENTE_APROBADO = "EXPEDIENTE_APROBADO";
    public static final String EXPEDIENTE_OBSERVADO = "EXPEDIENTE_OBSERVADO";
    public static final String SUBSANACION_CREADA = "SUBSANACION_CREADA";
    public static final String ACTUACION_SNM_REGISTRADA = "ACTUACION_SNM_REGISTRADA";

    // Sprint 9: incidentes, privacidad y metricas
    public static final String INCIDENTE_REGISTRADO = "INCIDENTE_REGISTRADO";
    public static final String INCIDENTE_ACTUALIZADO = "INCIDENTE_ACTUALIZADO";
    public static final String SOLICITUD_DERECHOS_REGISTRADA = "SOLICITUD_DERECHOS_REGISTRADA";
    public static final String SOLICITUD_DERECHOS_RESPONDIDA = "SOLICITUD_DERECHOS_RESPONDIDA";
    public static final String RETENCION_POLITICA_ACTUALIZADA = "RETENCION_POLITICA_ACTUALIZADA";
    public static final String RETENCION_SIMULADA = "RETENCION_SIMULADA";
    public static final String RETENCION_EJECUTADA = "RETENCION_EJECUTADA";
    public static final String LINEA_BASE_REGISTRADA = "LINEA_BASE_REGISTRADA";
    public static final String INFORME_EXPORTADO = "INFORME_EXPORTADO";

    /** Acciones que constituyen un cambio de permisos / acceso (AUD-03, HU-118). Debe coincidir con AuditoriaJdbcRepo. */
    public static final Set<String> DE_PERMISOS = Set.of(MIEMBRO_CREADO, MIEMBRO_DESACTIVADO, MIEMBRO_REACTIVADO,
            ROLES_CAMBIADOS, IDONEIDAD_ACTUALIZADA, INVITACION_CREADA, INVITACION_REVOCADA, INVITACION_ACEPTADA,
            ACCESO_DENEGADO, RECUPERACION_ENLACE_GENERADO, TITULAR_ASIGNADO, DELEGACION_OTORGADA, DELEGACION_REVOCADA,
            RESPONSABLE_REASIGNADO, REVISOR_ASIGNADO);

    // S10 (HU-165, HU-166): segundo factor.
    public static final String MFA_ACTIVADO = "MFA_ACTIVADO";
    public static final String MFA_FALLIDO = "MFA_FALLIDO";
    public static final String MFA_CODIGO_RECUPERACION_USADO = "MFA_CODIGO_RECUPERACION_USADO";
    public static final String MFA_CODIGOS_REGENERADOS = "MFA_CODIGOS_REGENERADOS";
    public static final String MFA_DISPOSITIVO_CAMBIADO = "MFA_DISPOSITIVO_CAMBIADO";
    public static final String MFA_RESTABLECIDO = "MFA_RESTABLECIDO";

    private Acciones() { }
}
