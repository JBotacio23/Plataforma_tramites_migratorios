/**
 * Primitivas V2 de listas: cabecera de pagina, barra de herramientas, chips con contador, conmutador de vista,
 * tabla densa, celdas (persona, fecha relativa, estado sm) y estado vacio. API documentada en docs/diseno/COMPONENTES-V2.md.
 */
import { ESTADOS } from '../components/estados.js';
import { formatearFecha, iniciales } from '../core/format.js';
import { h } from '../core/html.js';
import { icono } from '../core/iconos.js';
import { describirVencimiento, diasEntre, hoyPanama } from './dominio.js';

/**
 * Cabecera de pagina uniforme: eyebrow + titulo + descripcion de UNA linea + accion primaria.
 * @param {{ eyebrow?: string, titulo: string, texto?: string, acciones?: any, meta?: any }} o
 */
export function cabeceraPagina({ eyebrow, titulo, texto, acciones = '', meta = '' }) {
  return h`<header class="view-head page-head">
    <div class="view-head__txt">
      ${eyebrow ? h`<span class="eyebrow">${eyebrow}</span>` : ''}
      <h1 tabindex="-1" data-testid="titulo-vista">${titulo}</h1>
      ${texto ? h`<p>${texto}</p>` : ''}
      ${meta ? h`<div class="page-head__meta" data-meta>${meta}</div>` : ''}
    </div>
    ${acciones ? h`<div class="view-head__actions">${acciones}</div>` : ''}
  </header>`;
}

/** Barra de herramientas: filas (fragmentos) apiladas. Usa `fila(...)` para cada una. */
export function barraHerramientas(...filas) {
  return h`<section class="listbar" aria-label="Buscar y filtrar">${filas}</section>`;
}

export const filaBarra = (...hijos) => h`<div class="listbar__row">${hijos}</div>`;
export const separadorBarra = () => h`<span class="listbar__sep" aria-hidden="true"></span>`;
export const finBarra = (...hijos) => h`<div class="listbar__fin">${hijos}</div>`;

/**
 * Chips excluyentes con contador (`.count`, se rellena con `pintarConteos`).
 * @param {{ nombre: string, etiqueta: string, opciones: Array<[string, string]>, valor: string }} o
 */
export function chipsConConteo({ nombre, etiqueta, opciones, valor }) {
  return h`<div class="chips-row" role="group" aria-label="${etiqueta}" data-chips="${nombre}">
    ${opciones.map(([v, texto]) => h`<button type="button" class="chip-filter" data-valor="${v}" aria-pressed="${String(v === valor)}"><span>${texto}</span><span class="count" data-n="${v}"></span></button>`)}
  </div>`;
}

/** Rellena los contadores de un grupo: { valor: n }. Los ausentes se vacian. */
export function pintarConteos(grupo, conteos) {
  grupo?.querySelectorAll('[data-n]').forEach((el) => {
    const n = conteos[el.dataset.n];
    el.textContent = n === undefined ? '' : String(n);
  });
}

/**
 * Conmutador de vista (tabla/tarjetas, lista/calendario). Botones con `data-vista-lista="<valor>"`.
 * @param {{ etiqueta: string, opciones: Array<[string, string, string]>, valor: string, atributo?: string }} o
 */
export function conmutadorVista({ etiqueta, opciones, valor, atributo = 'data-vista-lista' }) {
  return h`<div class="vseg" role="group" aria-label="${etiqueta}">
    ${opciones.map(([v, texto, ic]) => h`<button type="button" ${atributo}="${v}" aria-pressed="${String(v === valor)}">${icono(ic, 'i--sm')}${texto}</button>`)}
  </div>`;
}

/** Marca el boton activo de un conmutador. */
export function marcarVista(raiz, valor, atributo = 'data-vista-lista') {
  raiz
    .querySelectorAll(`[${atributo}]`)
    .forEach((b) => b.setAttribute('aria-pressed', String(b.getAttribute(atributo) === valor)));
}

/** Interruptor tipo chip (casilla oculta + etiqueta). */
export function interruptor({ nombre, texto, marcado }) {
  return h`<label class="tog"><input type="checkbox" name="${nombre}" ${marcado ? h`checked` : ''} /><span>${texto}</span></label>`;
}

/** Selector compacto para la barra (etiqueta accesible oculta). opciones: [[valor, texto]] */
export function selectorBarra({ id, nombre, etiqueta, opciones, valor = '', vacio = '' }) {
  return h`<span class="listbar__sel"><label class="sr-only" for="${id}">${etiqueta}</label>
    <select class="select select--chico" id="${id}" name="${nombre}">
      ${vacio ? h`<option value="">${vacio}</option>` : ''}
      ${opciones.map(([v, t]) => h`<option value="${v}" ${String(v) === String(valor) ? h`selected` : ''}>${t}</option>`)}
    </select></span>`;
}

/**
 * Tabla densa. `columnas`: [{ texto, clase?, oculto? }]; `filas`: fragmentos <tr> ya montados; `pie`: fragmento (paginador).
 * @param {{ caption: string, columnas: Array<{ texto: string, clase?: string, oculto?: boolean }>, filas: any, pie?: any, testid?: string }} o
 */
export function tablaDensa({ caption, columnas, filas, pie = '', testid }) {
  return h`<div class="table-wrap dtable" ${testid ? h`data-testid="${testid}"` : ''}>
    <table class="table">
      <caption class="sr-only">${caption}</caption>
      <thead><tr>${columnas.map((c) => h`<th scope="col" class="${c.clase ?? ''}">${c.oculto ? h`<span class="sr-only">${c.texto}</span>` : c.texto}</th>`)}</tr></thead>
      <tbody>${filas}</tbody>
    </table>
    ${pie}
  </div>`;
}

/** Celda de persona: avatar + nombre + subtitulo. Con `href` es un enlace (navegacion SPA). */
export function celdaPersona({ nombre, sub = '', href = '', vtId = '' }) {
  const cuerpo = h`<span class="avatar" aria-hidden="true">${iniciales(nombre)}</span>
    <span><span class="cell-main">${nombre}</span>${sub ? h`<span class="cell-sub">${sub}</span>` : ''}</span>`;
  return href
    ? h`<a class="cell-persona" href="${href}" data-link ${vtId ? h`data-vt-id="${vtId}"` : ''}>${cuerpo}</a>`
    : h`<span class="cell-persona">${cuerpo}</span>`;
}

/** Flecha de acompanamiento al final de la fila (se ilumina al pasar el raton). */
export const flechaFila = () => icono('arrow-right', 'i--flecha');

/** Chip de estado en tamano sm (para tablas). */
export function chipMini(clave, opciones = {}) {
  const e = ESTADOS[clave];
  if (!e)
    return h`<span class="chip chip--sm" data-tone="neutral"><span>${opciones.textoExtra ?? String(clave ?? '—')}</span></span>`;
  return h`<span class="chip chip--sm" data-tone="${e.tono}" data-estado="${clave}">${icono(e.icono, 'i--sm')}<span>${opciones.textoExtra ?? e.texto}</span></span>`;
}

/** Chip de vencimiento sm: el servidor decide `vencido`. */
export function vencimientoMini(venceEn, vencido) {
  const v = describirVencimiento(venceEn, vencido);
  if (!v) return h`<span class="cell-muted">—</span>`;
  return h`<span class="chip chip--sm" data-tone="${v.tono}" title="${formatearFecha(venceEn)}">${icono(v.icono, 'i--sm')}<span>${v.texto}</span></span>`;
}

/**
 * Fecha relativa ("hoy", "ayer", "hace 3 d", "en 5 d"); mas lejos, fecha corta. El titulo guarda la fecha exacta.
 * @param {string|null|undefined} valor ISO
 */
export function fechaRelativa(valor) {
  if (!valor) return h`<span class="cell-muted">—</span>`;
  const dia = String(valor).slice(0, 10);
  const d = diasEntre(hoyPanama(), dia);
  let texto;
  if (d === null) texto = formatearFecha(dia);
  else if (d === 0) texto = 'Hoy';
  else if (d === -1) texto = 'Ayer';
  else if (d === 1) texto = 'Mañana';
  else if (d < 0 && d >= -30) texto = `Hace ${-d} d`;
  else if (d > 0 && d <= 30) texto = `En ${d} d`;
  else texto = formatearFecha(dia);
  return h`<time datetime="${dia}" title="${formatearFecha(dia)}">${texto}</time>`;
}
