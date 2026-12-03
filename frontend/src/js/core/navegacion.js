/**
 * Ruta de retorno tras el login: solo rutas internas del portal (/app...), nunca URLs externas
 * ni esquemas (evita redireccion abierta).
 * @param {string|null|undefined} volver
 * @returns {string}
 */
export function destinoSeguro(volver) {
  const v = String(volver ?? '');
  const valido =
    (v === '/app' || v.startsWith('/app/') || v.startsWith('/app?')) &&
    !v.includes('//') &&
    !v.includes('\\') &&
    !v.includes('\n') &&
    !v.includes('\r');
  return valido ? v : '/app';
}

/**
 * Token del enlace: `?token=` o ultimo segmento de la ruta (/invitacion/{token}).
 * @param {string} busqueda location.search
 * @param {string} camino location.pathname
 */
export function tokenDeEnlace(busqueda, camino) {
  const q = new URLSearchParams(busqueda).get('token');
  if (q) return q.trim();
  const partes = camino.split('/').filter(Boolean);
  return partes.length > 1 ? (partes.at(-1) ?? '') : '';
}
