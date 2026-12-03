import { guardar, leer } from '../core/storage.js';

const CLAVE = 'tm-movimiento';
const consulta = globalThis.matchMedia?.('(prefers-reduced-motion: reduce)');

/** Preferencia manual: 'reduce' | 'full' | null (seguir al sistema). */
export function preferenciaManual() {
  const v = leer(CLAVE);
  return v === 'reduce' || v === 'full' ? v : null;
}

/** true si el movimiento debe reducirse (sistema o conmutador manual "Reducir animaciones"). */
export function movimientoReducido() {
  const manual = preferenciaManual();
  if (manual === 'reduce') return true;
  if (manual === 'full') return false;
  return Boolean(consulta?.matches);
}

export function puntero() {
  return Boolean(globalThis.matchMedia?.('(hover: hover) and (pointer: fine)').matches);
}

/** Refleja la preferencia manual en <html data-motion>. */
export function aplicarMovimiento() {
  const manual = preferenciaManual();
  if (manual) document.documentElement.dataset.motion = manual;
  else delete document.documentElement.dataset.motion;
}

/** @param {boolean} reducir */
export function fijarReduccion(reducir) {
  guardar(CLAVE, reducir ? 'reduce' : 'full');
  aplicarMovimiento();
  document.dispatchEvent(new CustomEvent('tm:movimiento', { detail: { reducido: reducir } }));
}

/** Suscripcion a cambios del sistema. */
export function alCambiarMovimiento(fn) {
  consulta?.addEventListener('change', fn);
  document.addEventListener('tm:movimiento', fn);
}
