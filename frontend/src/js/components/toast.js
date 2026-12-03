import { h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';

const ICONOS = { info: 'info', success: 'check-circle', warning: 'alert', danger: 'x-circle' };
let region;

function obtenerRegion() {
  if (region?.isConnected) return region;
  region = document.createElement('div');
  region.className = 'toasts';
  region.setAttribute('role', 'region');
  region.setAttribute('aria-label', 'Notificaciones');
  document.body.append(region);
  return region;
}

/**
 * Toast accesible (A23): aria-live polite; los errores usan role=alert (assertive).
 * Con `accion` muestra un boton (p. ej. «Deshacer»); no roba el foco y dura un poco mas.
 * @param {{ titulo: string, texto?: string, tono?: 'info'|'success'|'warning'|'danger', duracion?: number, accion?: { texto: string, alPulsar: () => void } }} o
 * @returns {() => void} cerrar
 */
export function toast({ titulo, texto = '', tono = 'info', duracion, accion }) {
  duracion ??= accion ? 8000 : 5200;
  const el = document.createElement('div');
  el.className = 'toast';
  el.dataset.tone = tono;
  el.setAttribute('role', tono === 'danger' ? 'alert' : 'status');
  montar(
    el,
    h`${icono(ICONOS[tono] ?? 'info')}<div><strong>${titulo}</strong>${texto ? h`<span>${texto}</span>` : ''}</div>${accion ? h`<button class="btn btn--ghost btn--sm toast__accion" type="button">${accion.texto}</button>` : ''}`,
  );
  obtenerRegion().append(el);
  let cerrado = false;
  let tiempo;
  const cerrar = () => {
    if (cerrado) return;
    cerrado = true;
    clearTimeout(tiempo);
    el.dataset.leaving = 'true';
    setTimeout(() => el.remove(), 260);
  };
  const armar = () => {
    clearTimeout(tiempo);
    if (duracion > 0) tiempo = setTimeout(cerrar, duracion);
  };
  armar();
  el.querySelector('.toast__accion')?.addEventListener('click', () => {
    cerrar();
    accion.alPulsar();
  });
  el.addEventListener('pointerenter', () => clearTimeout(tiempo));
  el.addEventListener('pointerleave', armar);
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) clearTimeout(tiempo);
    else armar();
  });
  return cerrar;
}
