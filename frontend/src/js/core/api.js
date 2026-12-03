/**
 * Cliente HTTP comun del front (contrato en docs/api/F2-contrato.md).
 * - fetch same-origin con cookie de sesion (TM_SESION) y CSRF por cabecera X-XSRF-TOKEN.
 * - Errores RFC 7807 normalizados en ApiError (codigo, detail, campos, correlacion, retryAfter).
 * - 401 NO_AUTENTICADO fuera de rutas publicas: vuelve a /login conservando la ruta de retorno.
 */

const BASE = '/api/v1';
const COOKIE_CSRF = 'XSRF-TOKEN';
const CABECERA_CSRF = 'X-XSRF-TOKEN';

export class ApiError extends Error {
  /**
   * @param {{ status: number, codigo?: string, detail?: string, titulo?: string, campos?: Array<{campo: string, mensaje: string}>, correlacion?: string, retryAfter?: number|null, extra?: Record<string, unknown> }} datos
   */
  constructor({ status, codigo, detail, titulo, campos, correlacion, retryAfter, extra }) {
    super(detail || titulo || 'Error de red');
    this.name = 'ApiError';
    this.status = status;
    this.codigo = codigo ?? 'ERROR';
    this.detail = detail ?? '';
    this.campos = campos ?? [];
    this.correlacion = correlacion ?? '';
    this.retryAfter = retryAfter ?? null;
    this.extra = extra ?? {};
  }
}

/**
 * Lee una cookie de una cadena `document.cookie` (separada para poder probarla).
 * @param {string} nombre
 * @param {string} cookies
 * @returns {string|null}
 */
export function leerCookie(nombre, cookies) {
  for (const trozo of String(cookies ?? '').split(';')) {
    const corte = trozo.indexOf('=');
    if (corte < 0) continue;
    if (trozo.slice(0, corte).trim() === nombre) {
      const valor = trozo.slice(corte + 1).trim();
      try {
        return decodeURIComponent(valor);
      } catch {
        return valor;
      }
    }
  }
  return null;
}

/**
 * Convierte la respuesta de error (application/problem+json o cuerpo vacio) en un ApiError.
 * @param {number} status
 * @param {any} cuerpo
 * @param {{ get: (n: string) => string|null }} cabeceras
 */
export function normalizarError(status, cuerpo, cabeceras) {
  const p = cuerpo && typeof cuerpo === 'object' ? cuerpo : {};
  const { type, title, detail, codigo, campos, correlacion, ...extra } = p;
  delete extra.status;
  const espera = Number.parseInt(cabeceras.get('Retry-After') ?? '', 10);
  return new ApiError({
    status,
    codigo: typeof codigo === 'string' ? codigo : undefined,
    detail: typeof detail === 'string' ? detail : undefined,
    titulo: typeof title === 'string' ? title : undefined,
    campos: Array.isArray(campos) ? campos : [],
    correlacion: correlacion ?? cabeceras.get('X-Correlacion') ?? '',
    retryAfter: Number.isFinite(espera) ? espera : null,
    extra: { type, ...extra },
  });
}

/** Texto legible de una espera en segundos ("15 min", "40 s"). */
export function textoEspera(segundos) {
  const s = Math.max(1, Math.round(Number(segundos) || 0));
  if (s < 90) return `${s} s`;
  return `${Math.ceil(s / 60)} min`;
}

const config = { alNoAutenticado: null, alActividad: null };

/** Permite al shell o a la pagina enganchar el comportamiento global (401 y actividad). */
export function configurarApi(opciones) {
  Object.assign(config, opciones);
}

let pendienteCsrf = null;

/** Garantiza la cookie XSRF-TOKEN (GET /auth/csrf) y devuelve su valor. */
export async function asegurarCsrf(forzar = false) {
  const actual = leerCookie(COOKIE_CSRF, document.cookie);
  if (actual && !forzar) return actual;
  pendienteCsrf ??= fetch(`${BASE}/auth/csrf`, { credentials: 'same-origin' })
    .then(async (r) => {
      if (!r.ok) throw normalizarError(r.status, null, r.headers);
      const datos = await r.json();
      return leerCookie(COOKIE_CSRF, document.cookie) ?? datos.token;
    })
    .finally(() => {
      pendienteCsrf = null;
    });
  return pendienteCsrf;
}

function irALogin() {
  const volver = `${globalThis.location.pathname}${globalThis.location.search}`;
  const destino = volver.startsWith('/app')
    ? `/login?volver=${encodeURIComponent(volver)}`
    : '/login';
  globalThis.location.assign(destino);
}

function construirUrl(ruta, params) {
  const consulta = new URLSearchParams();
  for (const [k, v] of Object.entries(params ?? {})) {
    if (v !== undefined && v !== null && v !== '') consulta.set(k, String(v));
  }
  return `${BASE}${ruta}${consulta.size ? `?${consulta}` : ''}`;
}

async function cabecerasDe(cuerpo, escribe, renovarCsrf, extra) {
  const cabeceras = { Accept: 'application/json, application/problem+json', ...extra };
  if (cuerpo !== undefined) cabeceras['Content-Type'] = 'application/json';
  if (escribe) cabeceras[CABECERA_CSRF] = (await asegurarCsrf(renovarCsrf)) ?? '';
  return cabeceras;
}

/** fetch con errores de red normalizados (AbortError se propaga tal cual). */
async function enviar(url, opciones) {
  try {
    return await fetch(url, { credentials: 'same-origin', ...opciones });
  } catch (e) {
    if (e?.name === 'AbortError') throw e;
    throw new ApiError({
      status: 0,
      codigo: 'RED',
      detail: 'No se pudo conectar con el servidor. Revisa tu conexión e inténtalo de nuevo.',
    });
  }
}

async function leerExito(respuesta) {
  if (respuesta.status === 204) return null;
  const tipo = respuesta.headers.get('Content-Type') ?? '';
  return tipo.includes('json') ? respuesta.json() : null;
}

async function leerError(respuesta) {
  let datos = null;
  try {
    datos = await respuesta.json();
  } catch {
    /* cuerpo vacio o no JSON */
  }
  return normalizarError(respuesta.status, datos, respuesta.headers);
}

const FALTA_2FA = new Set(['ENROLAMIENTO_2FA_REQUERIDO', 'SEGUNDO_FACTOR_REQUERIDO']);

function avisarNoAutenticado(error, publico) {
  const sinSesion =
    (error.status === 401 && error.codigo === 'NO_AUTENTICADO') ||
    (error.status === 403 && FALTA_2FA.has(error.codigo));
  if (!sinSesion || publico) return;
  if (config.alNoAutenticado) config.alNoAutenticado(error);
  else irALogin();
}

/**
 * @param {string} metodo GET | POST | PUT | PATCH | DELETE
 * @param {string} ruta relativa a /api/v1 (con `/` inicial)
 * @param {{ cuerpo?: unknown, params?: Record<string, unknown>, publico?: boolean, senal?: AbortSignal, cabeceras?: Record<string, string> }} [opciones]
 * @returns {Promise<any>} JSON, o null en 204
 */
export async function api(metodo, ruta, opciones = {}) {
  const { cuerpo, params, publico = false, senal, cabeceras: extra } = opciones;
  const escribe = metodo !== 'GET' && metodo !== 'HEAD';
  const url = construirUrl(ruta, params);

  for (let intento = 0; intento < 2; intento += 1) {
    const respuesta = await enviar(url, {
      method: metodo,
      headers: await cabecerasDe(cuerpo, escribe, intento > 0, extra),
      body: cuerpo === undefined ? undefined : JSON.stringify(cuerpo),
      signal: senal,
    });
    config.alActividad?.();
    if (respuesta.ok) return leerExito(respuesta);

    const error = await leerError(respuesta);
    // token CSRF rotado o caducado: se renueva una vez y se reintenta
    if (escribe && error.codigo === 'CSRF_INVALIDO' && intento === 0) continue;
    avisarNoAutenticado(error, publico);
    throw error;
  }
  throw new ApiError({ status: 0, codigo: 'RED', detail: 'No se pudo completar la solicitud.' });
}

export const apiGet = (ruta, opciones) => api('GET', ruta, opciones);
export const apiPost = (ruta, cuerpo, opciones) => api('POST', ruta, { ...opciones, cuerpo });
export const apiPut = (ruta, cuerpo, opciones) => api('PUT', ruta, { ...opciones, cuerpo });
export const apiPatch = (ruta, cuerpo, opciones) => api('PATCH', ruta, { ...opciones, cuerpo });
export const apiDelete = (ruta, opciones) => api('DELETE', ruta, opciones);

/** Cabeceras de una respuesta XHR con la misma interfaz minima que Headers (para normalizarError). */
function cabecerasXhr(xhr) {
  return { get: (n) => xhr.getResponseHeader(n) };
}

function enviarXhr(url, formulario, csrf, { alProgreso, senal }) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('POST', url);
    xhr.withCredentials = true;
    xhr.setRequestHeader('Accept', 'application/json, application/problem+json');
    xhr.setRequestHeader(CABECERA_CSRF, csrf);
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) alProgreso?.(e.loaded / e.total);
    };
    xhr.onerror = () =>
      reject(
        new ApiError({
          status: 0,
          codigo: 'RED',
          detail: 'No se pudo conectar con el servidor. Revisa tu conexión e inténtalo de nuevo.',
        }),
      );
    xhr.onabort = () => reject(new DOMException('Subida cancelada', 'AbortError'));
    xhr.onload = () => resolve(xhr);
    senal?.addEventListener('abort', () => xhr.abort(), { once: true });
    xhr.send(formulario);
  });
}

/**
 * Subida multipart con progreso real (XMLHttpRequest.upload). No fija Content-Type: lo pone el navegador con el boundary.
 * @param {string} ruta relativa a /api/v1
 * @param {FormData} formulario
 * @param {{ alProgreso?: (fraccion: number) => void, senal?: AbortSignal }} [opciones]
 */
export async function apiSubir(ruta, formulario, opciones = {}) {
  const url = construirUrl(ruta);
  for (let intento = 0; intento < 2; intento += 1) {
    const csrf = (await asegurarCsrf(intento > 0)) ?? '';
    const xhr = await enviarXhr(url, formulario, csrf, opciones);
    config.alActividad?.();
    let datos = null;
    try {
      datos = JSON.parse(xhr.responseText);
    } catch {
      /* cuerpo vacio o no JSON */
    }
    if (xhr.status >= 200 && xhr.status < 300) return datos;
    const error = normalizarError(xhr.status, datos, cabecerasXhr(xhr));
    if (error.codigo === 'CSRF_INVALIDO' && intento === 0) continue;
    avisarNoAutenticado(error, false);
    throw error;
  }
  throw new ApiError({ status: 0, codigo: 'RED', detail: 'No se pudo completar la subida.' });
}

/** Nombre de archivo de un Content-Disposition (filename* UTF-8 o filename). */
export function nombreDeDescarga(disposicion, respaldo = 'descarga') {
  const d = String(disposicion ?? '');
  const utf = /filename\*=UTF-8''([^;]+)/i.exec(d);
  if (utf) {
    try {
      return decodeURIComponent(utf[1].trim());
    } catch {
      /* continua con filename */
    }
  }
  const simple = /filename="?([^";]+)"?/i.exec(d);
  return simple ? simple[1].trim() : respaldo;
}

/**
 * Descarga con fetch + blob (sesion por cookie) y la guarda con un enlace temporal. Nunca se incrusta en iframe.
 * @param {string} ruta relativa a /api/v1
 * @param {string} [respaldo] nombre si el servidor no lo envia
 */
export async function apiDescargar(ruta, respaldo = 'descarga') {
  const respuesta = await enviar(construirUrl(ruta), {
    method: 'GET',
    headers: { Accept: '*/*' },
  });
  config.alActividad?.();
  if (!respuesta.ok) {
    const error = await leerError(respuesta);
    avisarNoAutenticado(error, false);
    throw error;
  }
  const blob = await respuesta.blob();
  const nombre = nombreDeDescarga(respuesta.headers.get('Content-Disposition'), respaldo);
  const enlace = document.createElement('a');
  const direccion = URL.createObjectURL(blob);
  enlace.href = direccion;
  enlace.download = nombre;
  enlace.hidden = true;
  document.body.append(enlace);
  enlace.click();
  enlace.remove();
  setTimeout(() => URL.revokeObjectURL(direccion), 4000);
  return { nombre, bytes: blob.size };
}
