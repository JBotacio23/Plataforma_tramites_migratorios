/** Piezas compartidas de documentos: chips de seguridad/vigencia, fila de archivo y descarga con manejo de errores. */
import { manejarError } from '../components/errores.js';
import { chipEstadoSeguro } from '../components/estados.js';
import { toast } from '../components/toast.js';
import { apiDescargar } from '../core/api.js';
import { formatearBytes, formatearFecha } from '../core/format.js';
import { h } from '../core/html.js';
import { icono } from '../core/iconos.js';

/** Chips de un documento o adjunto: seguridad (si no esta disponible) y vigencia. */
export function chipsDeArchivo(a) {
  const seguridad = a.estadoSeguridad ?? 'DISPONIBLE';
  return h`${chipEstadoSeguro(seguridad)}${a.vencido ? chipEstadoSeguro('VENCIDO') : ''}`;
}

export const huellaCorta = (sha) => (sha ? `${sha.slice(0, 10)}…${sha.slice(-4)}` : '—');

/** ¿Se puede bajar? Cuarentena y rechazado nunca (409 ARCHIVO_NO_DISPONIBLE). */
export const descargable = (a) => (a.estadoSeguridad ?? 'DISPONIBLE') === 'DISPONIBLE';

/** Linea de metadatos de un archivo: tamano, huella, emision y vencimiento. */
export function metaArchivo(a) {
  const partes = [
    formatearBytes(a.tamanoBytes),
    a.versionDoc > 1 ? `versión ${a.versionDoc}` : null,
    a.emitidoEn ? `emitido ${formatearFecha(a.emitidoEn)}` : null,
    a.venceEn ? `vence ${formatearFecha(a.venceEn)}` : null,
  ].filter(Boolean);
  return h`${partes.join(' · ')} · <span class="mono" title="SHA-256 ${a.sha256 ?? ''}">${huellaCorta(a.sha256)}</span>`;
}

export function botonDescarga(ruta, nombre, a, etiqueta = 'Descargar') {
  if (!descargable(a)) {
    return h`<span class="chip chip--sm chip--quieto" data-tone="neutral" title="Un archivo en cuarentena o rechazado no se descarga">${icono('lock', 'i--sm')}<span>No descargable</span></span>`;
  }
  return h`<button class="btn btn--ghost btn--sm" type="button" data-descargar="${ruta}" data-nombre="${nombre}">${icono('download', 'i--sm')}${etiqueta}</button>`;
}

/** Descarga con fetch + blob; los errores salen como toast con el motivo del servidor. */
export async function descargar(boton) {
  const { descargar: ruta, nombre } = boton.dataset;
  boton.setAttribute('aria-busy', 'true');
  try {
    await apiDescargar(ruta, nombre);
    toast({ titulo: 'Descarga lista', texto: nombre, tono: 'success', duracion: 2800 });
  } catch (e) {
    manejarError(e, { titulo: 'No se pudo descargar' });
  } finally {
    boton.removeAttribute('aria-busy');
  }
}

/** Delegacion de clics [data-descargar] dentro de un contenedor. */
export function enlazarDescargas(raiz) {
  raiz.addEventListener('click', (ev) => {
    const b = ev.target instanceof Element ? ev.target.closest('[data-descargar]') : null;
    if (b) descargar(b);
  });
}
