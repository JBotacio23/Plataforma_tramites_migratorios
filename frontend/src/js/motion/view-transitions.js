import { movimientoReducido } from './movimiento.js';

/**
 * A21: envuelve un cambio de DOM en una View Transition si el navegador la soporta
 * y el movimiento no esta reducido; si no, aplica el cambio sin animacion.
 * @param {() => void | Promise<void>} cambio
 * @returns {Promise<void>}
 */
export async function conTransicion(cambio) {
  if (typeof document.startViewTransition !== 'function' || movimientoReducido()) {
    await cambio();
    return;
  }
  const t = document.startViewTransition(async () => {
    await cambio();
  });
  try {
    await t.updateCallbackDone;
  } catch {
    /* transicion abortada: el cambio ya se aplico o se reintenta en la siguiente navegacion */
  }
}
