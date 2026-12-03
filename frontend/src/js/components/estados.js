import { h } from '../core/html.js';
import { icono } from '../core/iconos.js';

/**
 * Catalogo de ChipEstado (7.4): cada estado lleva icono + color + texto (WCAG 1.4.1).
 * tono: success | warning | danger | info | violet | neutral
 */
export const ESTADOS = Object.freeze({
  // fase del expediente
  BORRADOR: { texto: 'Borrador', tono: 'violet', icono: 'pen' },
  EN_REVISION_INTERNA: { texto: 'En revisión', tono: 'warning', icono: 'inbox' },
  REQUIERE_SUBSANACION: { texto: 'Requiere subsanación', tono: 'danger', icono: 'alert' },
  LISTO_PARA_PRESENTAR: { texto: 'Listo para presentar', tono: 'success', icono: 'check-circle' },
  // seguimiento SNM (registro manual)
  NO_PRESENTADO: { texto: 'No presentado', tono: 'neutral', icono: 'clock' },
  PRESENTADO: { texto: 'Presentado', tono: 'info', icono: 'flag' },
  EN_TRAMITE: { texto: 'En trámite', tono: 'info', icono: 'route' },
  RESUELTO_FAVORABLE: { texto: 'Resuelto favorable', tono: 'success', icono: 'check-circle' },
  RESUELTO_DESFAVORABLE: { texto: 'Resuelto desfavorable', tono: 'danger', icono: 'x-circle' },
  CERRADO: { texto: 'Cerrado', tono: 'neutral', icono: 'lock' },
  // comprobaciones TE / CSS / RP (null no es "No coincide")
  COINCIDE: { texto: 'Coincide', tono: 'success', icono: 'check-circle' },
  NO_COINCIDE: { texto: 'No coincide', tono: 'danger', icono: 'x-circle' },
  DESCONOCIDO: { texto: 'Desconocido', tono: 'neutral', icono: 'help' },
  SIN_CONEXION: { texto: 'Sin conexión', tono: 'neutral', icono: 'wifi-off' },
  SIMULADO: { texto: 'SIMULADO', tono: 'info', icono: 'stamp' },
  MANUAL: { texto: 'Manual', tono: 'info', icono: 'pen' },
  CADUCADA: { texto: 'Caducada', tono: 'warning', icono: 'clock' },
  INVALIDADA: { texto: 'Invalidada', tono: 'warning', icono: 'refresh' },
  PENDIENTE: { texto: 'Pendiente', tono: 'info', icono: 'clock' },
  SIN_COMPROBAR: { texto: 'Sin comprobar', tono: 'neutral', icono: 'shield' },
  // adjuntos / poder / catalogo
  ACEPTADO: { texto: 'Aceptado', tono: 'success', icono: 'check-circle' },
  OBSERVADO: { texto: 'Observado', tono: 'danger', icono: 'alert' },
  VENCIDO: { texto: 'Vencido', tono: 'danger', icono: 'clock' },
  A_VALIDAR: { texto: 'A validar', tono: 'warning', icono: 'alert' },
  AMPLIACION: { texto: 'Ampliación', tono: 'violet', icono: 'sparkle' },
  NUCLEO: { texto: 'Núcleo', tono: 'violet', icono: 'layers' },
  // requisitos del expediente
  SIN_EVIDENCIA: { texto: 'Sin evidencia', tono: 'neutral', icono: 'clock' },
  EN_REVISION: { texto: 'En revisión', tono: 'warning', icono: 'inbox' },
  NO_APLICA: { texto: 'No aplica', tono: 'neutral', icono: 'minus' },
  // clientes y delegaciones
  ACTIVO: { texto: 'Activo', tono: 'success', icono: 'check-circle' },
  ARCHIVADO: { texto: 'Archivado', tono: 'neutral', icono: 'archive' },
  VIGENTE: { texto: 'Vigente', tono: 'success', icono: 'check-circle' },
  VENCIDA: { texto: 'Vencida', tono: 'warning', icono: 'clock' },
  REVOCADA: { texto: 'Revocada', tono: 'neutral', icono: 'x-circle' },
  // versiones del catalogo y de los datos del expediente
  BORRADOR_A_VALIDAR: { texto: 'Borrador a validar', tono: 'warning', icono: 'pen' },
  PUBLICADA: { texto: 'Publicada', tono: 'success', icono: 'check-circle' },
  RETIRADA: { texto: 'Retirada', tono: 'neutral', icono: 'archive' },
  REMITIDA: { texto: 'Remitida', tono: 'info', icono: 'inbox' },
  APROBADA: { texto: 'Aprobada', tono: 'success', icono: 'check-circle' },
  OBSERVADA: { texto: 'Observada', tono: 'danger', icono: 'alert' },
  SUPERADA: { texto: 'Superada', tono: 'neutral', icono: 'history' },
  // poder de representacion y vigencia calculada
  RECHAZADA: { texto: 'Rechazada', tono: 'danger', icono: 'x-circle' },
  NO_INICIADO: { texto: 'Aún no inicia', tono: 'info', icono: 'clock' },
  // seguridad de archivos y adjuntos
  EN_ANALISIS: { texto: 'En análisis', tono: 'info', icono: 'refresh' },
  DISPONIBLE: { texto: 'Disponible', tono: 'success', icono: 'check-circle' },
  CUARENTENA: { texto: 'En cuarentena', tono: 'warning', icono: 'shield' },
  RECHAZADO: { texto: 'Rechazado', tono: 'danger', icono: 'x-circle' },
  RETIRADO: { texto: 'Retirado', tono: 'neutral', icono: 'archive' },
});

/**
 * @param {keyof typeof ESTADOS} clave
 * @param {{ sello?: boolean, textoExtra?: string }} [opciones]
 */
/** Como chipEstado, pero con una etiqueta generica si la clave no esta catalogada (datos del servidor). */
export function chipEstadoSeguro(clave, opciones = {}) {
  if (ESTADOS[clave]) return chipEstado(clave, opciones);
  return h`<span class="chip" data-tone="neutral"><span>${opciones.textoExtra ?? String(clave ?? '—')}</span></span>`;
}

export function chipEstado(clave, opciones = {}) {
  const e = ESTADOS[clave];
  if (!e) throw new Error(`Estado desconocido: ${clave}`);
  const clases = `chip${opciones.sello ? ' chip--sello pulse-soft' : ''}`;
  return h`<span class="${clases}" data-tone="${e.tono}" data-estado="${clave}">${icono(e.icono)}<span>${opciones.textoExtra ?? e.texto}</span></span>`;
}
