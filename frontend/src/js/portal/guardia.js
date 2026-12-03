import { abrirDialogo } from '../components/dialogos.js';

/**
 * Guardia de salida (S6-UI C8): una vista o pestaña con cambios que no se pueden guardar solos (invalidos o en
 * conflicto) registra una comprobacion; el router y el cambio de pestaña del expediente preguntan antes de salir.
 */
const guardias = new Set();

/** @param {() => boolean} fn devuelve true si se puede salir sin perder nada. Devuelve la funcion para quitarla. */
export function ponerGuardia(fn) {
  guardias.add(fn);
  return () => guardias.delete(fn);
}

export function hayCambiosRetenidos() {
  return [...guardias].some((fn) => !fn());
}

/** Resuelve true si se puede salir (sin cambios retenidos o confirmado por el usuario). */
export async function puedeSalir() {
  if (!hayCambiosRetenidos()) return true;
  const ok = await abrirDialogo({
    titulo: 'Hay cambios sin guardar',
    descripcion:
      'Algunos campos tienen errores o hay una versión más reciente, así que no se guardaron. Si sales, se pierden.',
    confirmar: 'Salir sin guardar',
    cancelar: 'Seguir editando',
    tono: 'danger',
    alEnviar: async () => true,
  });
  if (ok) guardias.clear();
  return ok === true;
}
