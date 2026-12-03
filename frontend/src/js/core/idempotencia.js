/**
 * Idempotency-Key (HU-100, contrato F7-F8 §0): una clave por intento del usuario, reutilizada si reintenta la MISMA peticion
 * (p. ej. tras un corte de red) y nueva si cambia el contenido o la accion termino bien.
 */
import { apiPost } from './api.js';

const pendientes = new Map();

const nuevaClave = () =>
  globalThis.crypto?.randomUUID?.() ??
  `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}-${Math.random().toString(36).slice(2, 12)}`;

/**
 * Clave vigente de una accion (`remitir:<id>`): igual mientras la peticion no cambie.
 * @param {string} accion
 * @param {unknown} cuerpo
 */
export function claveDe(accion, cuerpo) {
  const firma = JSON.stringify(cuerpo ?? null);
  const previa = pendientes.get(accion);
  if (previa?.firma === firma) return previa.clave;
  const clave = nuevaClave();
  pendientes.set(accion, { clave, firma });
  return clave;
}

export const liberarClave = (accion) => pendientes.delete(accion);

/**
 * POST con Idempotency-Key. Si falla por red o validacion conserva la clave (el reintento identico no repite efectos);
 * al terminar bien, o si el servidor dice que la clave se uso con otra peticion, la descarta.
 * @param {string} accion identificador de la accion (incluye el expediente)
 * @param {string} ruta
 * @param {unknown} [cuerpo]
 */
export async function postIdempotente(accion, ruta, cuerpo) {
  const clave = claveDe(accion, cuerpo);
  try {
    const r = await apiPost(ruta, cuerpo, { cabeceras: { 'Idempotency-Key': clave } });
    liberarClave(accion);
    return r;
  } catch (e) {
    if (e?.codigo === 'IDEMPOTENCIA_CONFLICTO' || e?.codigo === 'IDEMPOTENCIA_INVALIDA') {
      liberarClave(accion);
    }
    throw e;
  }
}
