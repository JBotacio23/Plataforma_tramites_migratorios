import { ApiError, textoEspera } from '../core/api.js';
import { h, montar } from '../core/html.js';
import { limpiarErrores, pintarError } from './formulario.js';
import { toast } from './toast.js';

const TITULOS = {
  403: 'No tienes permiso para esta acción',
  404: 'Ya no está disponible',
  409: 'No se pudo aplicar el cambio',
  422: 'Revisa los datos',
  429: 'Demasiadas solicitudes',
  0: 'Sin conexión',
};

function referencia(e) {
  return e.correlacion ? ` Referencia de soporte: ${e.correlacion.slice(0, 8)}.` : '';
}

/**
 * Texto legible de un error para mostrar al usuario (detail del ProblemDetail, o uno generico).
 * @param {unknown} e
 */
export function mensajeDe(e) {
  if (!(e instanceof ApiError)) return 'Ocurrió un error inesperado. Inténtalo de nuevo.';
  if (e.status === 429 && e.retryAfter) {
    return `${e.detail || 'Demasiadas solicitudes.'} Vuelve a intentarlo en ${textoEspera(e.retryAfter)}.`;
  }
  if (e.status >= 500) {
    return `Algo salió mal de nuestro lado. Inténtalo de nuevo en un momento.${referencia(e)}`;
  }
  return e.detail || 'No se pudo completar la acción.';
}

/** Pinta cada error de campo junto a su input; devuelve { primero, sin } (sin = mensajes sin campo propio). */
function pintarCampos(form, campos) {
  limpiarErrores(form);
  let primero = null;
  const sin = [];
  for (const { campo, mensaje } of campos) {
    const input = form.elements.namedItem(campo);
    if (input instanceof HTMLElement && input.closest('.field')) {
      pintarError(input, mensaje);
      primero ??= input;
    } else {
      sin.push(mensaje);
    }
  }
  return { primero, sin };
}

function mostrarResumen(form, e, sin) {
  const resumen = form.querySelector('[data-resumen]');
  if (!resumen) return null;
  montar(
    resumen,
    h`<strong>${e.detail || 'Revisa los datos.'}</strong>${sin.length ? h`<ul>${sin.map((m) => h`<li>${m}</li>`)}</ul>` : ''}`,
  );
  resumen.hidden = false;
  return resumen;
}

/** true si todo el error quedo atribuido a campos del formulario. */
function atribuirACampos(e, form) {
  const { primero, sin } = pintarCampos(form, e.campos);
  const resumen = mostrarResumen(form, e, sin);
  (primero ?? resumen)?.focus();
  return sin.length === 0;
}

function avisarError(e, titulo) {
  toast({
    titulo: titulo ?? TITULOS[e.status] ?? 'No se pudo completar la acción',
    texto: mensajeDe(e),
    tono: e.status === 409 || e.status === 429 ? 'warning' : 'danger',
    duracion: e.status === 429 ? 8000 : 6200,
  });
}

/**
 * Manejo uniforme de ApiError: errores de campo junto a cada input (name = campo del API) y resumen;
 * el resto, en toast. Devuelve true si todo el error quedo atribuido a campos.
 * @param {unknown} e
 * @param {{ form?: HTMLFormElement|null, titulo?: string, silencioso?: boolean }} [opciones]
 */
export function manejarError(e, { form = null, titulo, silencioso = false } = {}) {
  if (e instanceof DOMException && e.name === 'AbortError') return false;
  if (!(e instanceof ApiError)) {
    toast({ titulo: titulo ?? 'Ocurrió un error', texto: mensajeDe(e), tono: 'danger' });
    return false;
  }
  if (form && e.campos.length && atribuirACampos(e, form)) return true;
  if (!silencioso) avisarError(e, titulo);
  return false;
}
