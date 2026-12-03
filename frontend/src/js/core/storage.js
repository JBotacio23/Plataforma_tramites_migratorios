/** Acceso a localStorage tolerante a fallos (modo privado, datos bloqueados, previsualizaciones). */
export function leer(clave, porDefecto = null) {
  try {
    const valor = globalThis.localStorage?.getItem(clave);
    return valor ?? porDefecto;
  } catch {
    return porDefecto;
  }
}

export function guardar(clave, valor) {
  try {
    globalThis.localStorage?.setItem(clave, valor);
    return true;
  } catch {
    return false;
  }
}

export function borrar(clave) {
  try {
    globalThis.localStorage?.removeItem(clave);
  } catch {
    /* sin almacenamiento: se ignora */
  }
}
