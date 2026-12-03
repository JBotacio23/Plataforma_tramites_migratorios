/**
 * Consultas compartidas y de poco cambio (catalogo, nacionalidades, selector de personas del bufete).
 * Se guardan en memoria mientras dura la pagina; los datos de negocio (clientes, expedientes) nunca se cachean.
 */
import { apiGet } from '../core/api.js';

const cache = new Map();

function unaVez(clave, obtener) {
  if (!cache.has(clave)) {
    const promesa = obtener().catch((e) => {
      cache.delete(clave);
      throw e;
    });
    cache.set(clave, promesa);
  }
  return cache.get(clave);
}

/** CAT-01: modalidades con insignias. */
export const modalidades = () => unaVez('modalidades', () => apiGet('/catalogo/modalidades'));

/** CAT-04: nacionalidades. */
export const nacionalidades = () =>
  unaVez('nacionalidades', () => apiGet('/catalogo/nacionalidades'));

/** Olvida el catalogo (tras publicar desde la consola del proveedor). */
export function olvidarCatalogo() {
  cache.delete('modalidades');
}

/**
 * EQP-15: personas del bufete por rol (abogados idoneos para titular/responsable, revisores, asistentes).
 * @param {{ rol?: string, idoneos?: boolean }} [filtro]
 * @returns {Promise<Array<{ id: string, nombre: string }>>}
 */
export function selectorPersonas({ rol, idoneos = false } = {}) {
  return apiGet('/equipo/selector', { params: { rol, idoneos: idoneos ? 'true' : undefined } });
}

/** Opciones [[id, nombre]] para un <select>. */
export const aOpciones = (personas) => personas.map((p) => [p.id, p.nombre]);

/** Total de una lista paginada pidiendo una sola fila (para tableros y contadores). */
export async function totalDe(ruta, params = {}) {
  const pagina = await apiGet(ruta, { params: { ...params, page: 0, size: 1 } });
  return pagina.total ?? 0;
}

/** Texto de la fecha larga en español de Panama ("martes, 20 de octubre"). */
export function fechaLarga(fecha = new Date()) {
  const texto = new Intl.DateTimeFormat('es-PA', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    timeZone: 'America/Panama',
  }).format(fecha);
  return texto.charAt(0).toUpperCase() + texto.slice(1);
}

/** DOC-12: limites de subida (tipos admitidos y tamano maximo). Se muestran antes de subir. */
export const limitesDocumentos = () => unaVez('limites', () => apiGet('/documentos/limites'));

/** CAT: tipos de documento del catalogo ({ codigo, nombre, exigeVigencia }). */
export const tiposDocumento = () =>
  unaVez('tiposDocumento', () => apiGet('/catalogo/tipos-documento'));

/** POD-11: aviso de privacidad vigente. Nunca se cachea: la version mostrada queda fijada en la autorizacion. */
export const avisoVigente = () => apiGet('/privacidad/aviso-vigente');
