/** Validaciones de campo reutilizables. Cada una devuelve null (valido) o el mensaje de error en espanol. */

/** @param {unknown} v */
export function requerido(v) {
  return String(v ?? '').trim() === '' ? 'Este campo es obligatorio.' : null;
}

/**
 * Formato basico nombre@dominio.tld con busquedas lineales (sin expresion con retroceso: evita ReDoS).
 * @param {string} t
 */
export function formatoCorreo(t) {
  if (t.length > 254 || /\s/.test(t)) return false;
  const arroba = t.indexOf('@');
  if (arroba < 1 || arroba !== t.lastIndexOf('@')) return false;
  const dominio = t.slice(arroba + 1);
  const punto = dominio.lastIndexOf('.');
  return punto > 0 && dominio.length - punto - 1 >= 2;
}

/** @param {string} v */
export function correo(v) {
  const t = String(v ?? '').trim();
  if (t === '') return 'Escribe tu correo electrónico.';
  return formatoCorreo(t) ? null : 'Revisa el formato del correo (nombre@dominio.com).';
}

/**
 * @param {string} v
 * @param {number} min
 */
export function longitudMinima(v, min) {
  return String(v ?? '').length >= min ? null : `Usa al menos ${min} caracteres.`;
}

/**
 * Fortaleza de clave de 0 a 4 (medidor visual; la politica real la valida el servidor).
 * @param {string} clave
 */
export function fortalezaClave(clave) {
  const c = String(clave ?? '');
  if (c.length === 0) return 0;
  let puntos = 0;
  if (c.length >= 12) puntos += 1;
  if (/[a-z]/.test(c) && /[A-Z]/.test(c)) puntos += 1;
  if (/\d/.test(c)) puntos += 1;
  if (/[^A-Za-z0-9]/.test(c)) puntos += 1;
  if (c.length < 8) puntos = Math.min(puntos, 1);
  return Math.max(c.length > 0 ? 1 : 0, Math.min(4, puntos));
}

/**
 * @param {string} v
 * @param {string} otro
 */
export function coincide(v, otro) {
  return v === otro ? null : 'Las claves no coinciden.';
}
