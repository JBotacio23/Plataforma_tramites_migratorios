/**
 * Popovers anclados del portal V2: ayuda "?" (explicaciones largas fuera de la vista) y menu "⋯" de acciones.
 * Usan la API nativa [popover] (cierre con Esc, clic fuera y foco devuelto). La posicion la calcula `iniciarPopovers()`
 * una sola vez para todo el documento: no hay que enlazar nada por componente.
 *
 *   ayuda('Texto largo', { titulo: 'Qué significa' })            -> boton "?" + popover
 *   menuAcciones([{ texto, icono, attr: { 'data-x': 1 } }, { separador: true }, { texto, href }])
 */
import { escaparHtml, estatico, h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';

let contador = 0;
const siguienteId = (prefijo) => `${prefijo}-${(contador += 1)}`;

/** Atributos data-/aria- como literal seguro: nombres validados, valores escapados. */
function atributos(attr = {}) {
  const partes = Object.entries(attr)
    .filter(([nombre, valor]) => /^(data|aria)-[a-z0-9-]+$/.test(nombre) && valor !== false)
    .map(([nombre, valor]) =>
      valor === true ? nombre : `${nombre}="${escaparHtml(String(valor ?? ''))}"`,
    );
  return estatico(partes.join(' '));
}

/**
 * Boton "?" con popover explicativo.
 * @param {string} texto
 * @param {{ titulo?: string, etiqueta?: string, alinear?: 'start'|'end' }} [o]
 */
export function ayuda(
  texto,
  { titulo = '', etiqueta = 'Más información', alinear = 'start' } = {},
) {
  const id = siguienteId('ayuda');
  return h`<span class="ayuda"><button class="btn-sq btn-sq--ayuda" type="button" popovertarget="${id}" aria-label="${etiqueta}">${icono('help', 'i--sm')}</button><div popover id="${id}" class="popover popover--ayuda" data-anclado data-alinear="${alinear}">${titulo ? h`<strong class="popover__t">${titulo}</strong>` : ''}<div class="popover__c">${texto}</div></div></span>`;
}

/**
 * Menu "⋯". Cada item: { texto, icono?, attr?, href?, tono?: 'danger' } o { separador: true }.
 * Los items con `attr` son botones (los escuchas delegados de cada pestaña siguen funcionando: el popover es descendiente en el DOM).
 */
export function menuAcciones(items, { etiqueta = 'Más acciones', alinear = 'end' } = {}) {
  const validos = items.filter(Boolean);
  if (validos.length === 0) return '';
  const id = siguienteId('menu');
  const filas = validos.map((it) => {
    if (it.separador) return h`<hr />`;
    const contenido = h`${it.icono ? icono(it.icono, 'i--sm') : ''}<span>${it.texto}</span>`;
    const tono = it.tono ? h`data-tono="${it.tono}"` : '';
    return it.href
      ? h`<a href="${it.href}" data-link data-cerrar-pop role="menuitem" ${tono}>${contenido}</a>`
      : h`<button type="button" role="menuitem" data-cerrar-pop ${tono} ${atributos(it.attr)}>${contenido}</button>`;
  });
  return h`<span class="menu-acc"><button class="btn-sq" type="button" popovertarget="${id}" aria-label="${etiqueta}" aria-haspopup="menu">${icono('dots')}</button><div popover id="${id}" class="popover popover--menu" data-anclado data-alinear="${alinear}"><div class="menu" role="menu">${filas}</div></div></span>`;
}

/** Calcula la posicion del popover bajo (o sobre) su boton. */
function colocar(pop, boton) {
  const r = boton.getBoundingClientRect();
  const alto = globalThis.innerHeight;
  const ancho = globalThis.innerWidth;
  const debajo = alto - r.bottom;
  const arriba = r.top;
  const sobre = debajo < 240 && arriba > debajo;
  const alinearFin = pop.dataset.alinear === 'end';
  pop.style.inset = 'auto';
  pop.style.maxHeight = `${Math.max(180, (sobre ? arriba : debajo) - 20)}px`;
  if (sobre) pop.style.bottom = `${Math.round(alto - r.top + 8)}px`;
  else pop.style.top = `${Math.round(r.bottom + 8)}px`;
  if (alinearFin) pop.style.right = `${Math.max(12, Math.round(ancho - r.right))}px`;
  else pop.style.left = `${Math.max(12, Math.min(Math.round(r.left), ancho - 340))}px`;
  pop.style.transformOrigin = `${sobre ? 'bottom' : 'top'} ${alinearFin ? 'right' : 'left'}`;
}

let iniciado = false;

/** Una vez por documento: posiciona los popovers [data-anclado] al abrirse y cierra los menus tras elegir. */
/** Posiciona junto a su boton el popover [data-anclado] que se va a abrir. */
function alAbrirAnclado(e) {
  const pop = e.target;
  if (!(pop instanceof HTMLElement) || !pop.matches('[data-anclado]') || e.newState !== 'open')
    return;
  const boton =
    e.source instanceof Element
      ? e.source
      : document.querySelector(`[popovertarget="${CSS.escape(pop.id)}"]`);
  if (boton) colocar(pop, boton);
}

/** Cierra el menu tras elegir una opcion. */
function alElegirItem(e) {
  const t = e.target instanceof Element ? e.target : null;
  const item = t?.closest('.popover--menu [role="menuitem"]');
  if (item) item.closest('.popover--menu')?.hidePopover?.();
}

/** Patron de menu ARIA: al abrir, foco en el primer item (S6-UI H-18). */
function alAbrirMenu(e) {
  const pop = e.target;
  if (pop instanceof HTMLElement && pop.matches('.popover--menu') && e.newState === 'open')
    pop.querySelector('[role="menuitem"]')?.focus({ preventScroll: true });
}

/** Flechas, Inicio y Fin recorren los items del menu. */
function alTeclaMenu(e) {
  const t = e.target instanceof Element ? e.target : null;
  const menu = t?.closest('[role="menu"]');
  if (!menu) return;
  const items = [...menu.querySelectorAll('[role="menuitem"]:not([disabled])')];
  const i = items.indexOf(/** @type {HTMLElement} */ (t));
  const destino = { ArrowDown: i + 1, ArrowUp: i - 1, Home: 0, End: items.length - 1 }[e.key];
  if (destino === undefined || items.length === 0) return;
  e.preventDefault();
  items[(destino + items.length) % items.length].focus();
}

export function iniciarPopovers() {
  if (iniciado) return;
  iniciado = true;
  // beforetoggle y toggle no burbujean: se escuchan en captura
  document.addEventListener('beforetoggle', alAbrirAnclado, true);
  document.addEventListener('click', alElegirItem);
  document.addEventListener('toggle', alAbrirMenu, true);
  document.addEventListener('keydown', alTeclaMenu);
}

/**
 * Convierte las notas explicativas largas (`.panel > p.note`) en un icono "?" en la cabecera del panel.
 * Las notas con `data-fijo` (avisos de honestidad que deben verse siempre) se dejan donde estan.
 * @param {ParentNode} raiz
 */
export function compactarNotas(raiz) {
  raiz.querySelectorAll('.panel > p.note:not([data-fijo])').forEach((nota) => {
    const cabecera = nota.parentElement?.querySelector(':scope > .panel__head');
    const texto = nota.textContent?.trim();
    if (!cabecera || !texto) return;
    let destino = cabecera.querySelector(':scope > .panel__acc, :scope > .barra-pestana__acc');
    if (!destino) {
      destino = document.createElement('span');
      destino.className = 'panel__acc';
      cabecera.append(destino);
    }
    const envoltorio = document.createElement('span');
    montar(envoltorio, ayuda(texto, { alinear: 'end' }));
    destino.append(...envoltorio.childNodes);
    nota.remove();
  });
}
