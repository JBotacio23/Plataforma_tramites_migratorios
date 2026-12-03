/** Piezas de interfaz compartidas por las vistas conectadas: vacio ilustrado, esqueletos, error de carga, roles, paginador, cartera y expedientes. */
import { cerrarAlPulsarFondo, hacerHojaArrastrable } from '../components/dialogos.js';
import { mensajeDe } from '../components/errores.js';
import { ESTADOS, chipEstadoSeguro } from '../components/estados.js';
import { ApiError } from '../core/api.js';
import { formatearFecha, iniciales } from '../core/format.js';
import { h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';
import { ROLES } from '../core/sesion.js';
import { iniciarReveal } from '../motion/reveal.js';
import { describirVencimiento, posicionEnCiclo } from './dominio.js';

export function arte(nombreIcono, tono = '') {
  return h`<div class="empty__art ${tono}" aria-hidden="true"><span class="empty__ring"></span><span class="orb orb--lg" style="width: 5.25rem; height: 5.25rem">${icono(nombreIcono, 'i--xl')}</span></div>`;
}

/**
 * Estado vacio ilustrado con accion opcional (boton con atributo, o enlace con href).
 * @param {{ icono: string, titulo: string, texto: string, accion?: { texto: string, atributo?: string, href?: string, icono?: string } }} o
 */
export function vacioIlustrado({ icono: ic, titulo, texto, accion }) {
  let boton = '';
  if (accion?.href) {
    boton = h`<a class="btn btn--secondary" href="${accion.href}" data-link>${accion.icono ? icono(accion.icono) : ''}${accion.texto}</a>`;
  } else if (accion) {
    boton = h`<button class="btn btn--secondary" type="button" ${accion.atributo}>${accion.icono ? icono(accion.icono) : ''}${accion.texto}</button>`;
  }
  return h`<div class="empty" data-testid="estado-vacio">
    ${arte(ic)}
    <h2>${titulo}</h2>
    <p>${texto}</p>
    ${boton}
  </div>`;
}

/** Error de carga con boton Reintentar (`data-reintentar`) y referencia de soporte. */
export function errorDeCarga(err, titulo = 'No pudimos cargar esta información', volver = null) {
  const ref = err instanceof ApiError && err.correlacion ? err.correlacion.slice(0, 8) : '';
  const noExiste = err instanceof ApiError && err.status === 404 && volver;
  const accion = noExiste
    ? h`<a class="btn btn--secondary" href="${volver.href}" data-link>${icono('arrow-left')}${volver.texto}</a>`
    : h`<button class="btn btn--secondary" type="button" data-reintentar>${icono('refresh')}Reintentar</button>`;
  return h`<div class="empty empty--error" data-testid="estado-error" role="alert">
    ${arte('alert')}
    <h2>${noExiste ? 'Ya no está disponible' : titulo}</h2>
    <p>${noExiste ? 'Este registro no existe o no tienes acceso a él.' : mensajeDe(err)}</p>
    ${ref ? h`<p class="text-3" style="font-size: 0.75rem">Referencia de soporte: ${ref}</p>` : ''}
    ${accion}
  </div>`;
}

/** Esqueleto de tabla/tarjetas: mismas dimensiones aproximadas que el contenido real para evitar saltos. */
export function esqueletoLista(filas = 5) {
  return h`<div class="skel-list" aria-busy="true" aria-label="Cargando" data-testid="estado-carga">
    ${Array.from({ length: filas }, () => h`<div class="skel-row"><span class="skel skel--circle"></span><div class="skel-row__txt"><span class="skel" style="width: 46%"></span><span class="skel" style="width: 30%"></span></div><span class="skel skel-row__chip"></span></div>`)}
  </div>`;
}

export function chipRol(rol) {
  const r = ROLES[rol];
  return h`<span class="chip" data-tone="${r?.tono ?? 'neutral'}">${icono(r?.icono ?? 'user', 'i--sm')}<span>${r?.texto ?? rol}</span></span>`;
}

export const chipsRoles = (roles) => h`<span class="chips">${(roles ?? []).map(chipRol)}</span>`;

/** Paginador accesible (anterior/siguiente + "a-b de N"). Los botones llevan data-pag="prev|next". */
export function paginador({ page, size, total }) {
  const desde = total === 0 ? 0 : page * size + 1;
  const hasta = Math.min(total, (page + 1) * size);
  return h`<nav class="pager" aria-label="Paginación">
    <span aria-live="polite">${desde}–${hasta} de ${total}</span>
    <span class="cluster" style="--gap: 0.4rem">
      <button class="btn btn--ghost" type="button" data-pag="prev" ${page === 0 ? h`disabled` : ''}>${icono('chevron-left')}Anterior</button>
      <button class="btn btn--ghost" type="button" data-pag="next" ${hasta >= total ? h`disabled` : ''}>Siguiente${icono('chevron-right')}</button>
    </span>
  </nav>`;
}

/* ------------------------------------------------------------------ */
/* Fases 3-4: piezas compartidas de cartera, expedientes y avisos        */
/* ------------------------------------------------------------------ */

/**
 * Carga con esqueleto, error con "Reintentar" y descarte de respuestas obsoletas (una por contenedor).
 * @param {HTMLElement} contenedor
 * @param {{ esqueleto?: () => import('../core/html.js').Fragmento, titulo?: string }} [o]
 */
export function crearCargador(
  contenedor,
  { esqueleto = () => esqueletoLista(5), titulo, volver } = {},
) {
  let token = 0;
  async function cargar(obtener, pintar) {
    const mia = ++token;
    montar(contenedor, esqueleto());
    try {
      const datos = await obtener();
      if (mia !== token) return null;
      pintar(datos);
      iniciarReveal(contenedor);
      return datos;
    } catch (e) {
      if (mia !== token) return null;
      montar(contenedor, errorDeCarga(e, titulo, volver));
      contenedor
        .querySelector('[data-reintentar]')
        ?.addEventListener('click', () => cargar(obtener, pintar));
      return null;
    }
  }
  return cargar;
}

/** Cabecera estandar de vista: eyebrow, h1, texto y acciones. */
export function cabecera({ eyebrow, titulo, texto, acciones = '' }) {
  return h`<header class="view-head">
    <div class="view-head__txt">
      ${eyebrow ? h`<span class="eyebrow">${eyebrow}</span>` : ''}
      <h1 tabindex="-1" data-testid="titulo-vista">${titulo}</h1>
      ${texto ? h`<p class="text-2">${texto}</p>` : ''}
    </div>
    ${acciones ? h`<div class="view-head__actions">${acciones}</div>` : ''}
  </header>`;
}

/** Migas de pan: [{ texto, href? }] (la ultima es la pagina actual). */
export function migas(items) {
  const ultimo = items.length - 1;
  return h`<nav class="crumbs" aria-label="Migas de pan">
    ${items.map(
      (it, i) =>
        h`${i > 0 ? icono('chevron-right', 'i--sm') : ''}${
          i === ultimo || !it.href
            ? h`<span ${i === ultimo ? h`aria-current="page"` : ''}>${it.texto}</span>`
            : h`<a href="${it.href}" data-link>${it.texto}</a>`
        }`,
    )}
  </nav>`;
}

const ESTADOS_VIVOS = new Set(['EN_REVISION_INTERNA', 'REQUIERE_SUBSANACION', 'VENCIDO']);

/** Badge de estado con entrada animada y anillo vivo en los estados que piden atencion. */
export function badgeEstado(clave, opciones = {}) {
  const viva = ESTADOS_VIVOS.has(clave) || opciones.viva === true;
  return h`<span class="badge-estado" data-viva="${String(viva)}">${chipEstadoSeguro(clave, opciones)}</span>`;
}

/** Chip de vencimiento: el servidor decide `vencido`; los dias son solo ilustrativos. */
export function chipVence(venceEn, vencido) {
  const v = describirVencimiento(venceEn, vencido);
  if (!v) {
    return h`<span class="chip chip--quieto" data-tone="neutral">${icono('calendar', 'i--sm')}<span>Sin plazo</span></span>`;
  }
  return h`<span class="chip" data-tone="${v.tono}" title="${formatearFecha(venceEn)}">${icono(v.icono, 'i--sm')}<span>${v.texto}</span></span>`;
}

const PASOS_CICLO = [
  { texto: 'Borrador', icono: 'pen' },
  { texto: 'En revisión', icono: 'inbox' },
  { texto: 'Listo', icono: 'check-circle' },
  { texto: 'Seguimiento', icono: 'route' },
];

function estadoDelPaso(i, pos) {
  if (i < pos.indice) return 'hecho';
  return i === pos.indice ? 'actual' : 'pendiente';
}

function pasoCiclo(paso, i, pos, seguimiento) {
  const estado = estadoDelPaso(i, pos);
  const alerta = i === 1 && pos.subsanacion;
  let texto = paso.texto;
  if (alerta) texto = 'Subsanación';
  else if (i === 3 && pos.enSeguimiento) texto = ESTADOS[seguimiento]?.texto ?? paso.texto;
  const marca =
    estado === 'hecho' ? icono('check', 'i--sm') : icono(alerta ? 'alert' : paso.icono, 'i--sm');
  return h`<li class="ciclo__paso" data-estado="${estado}" data-alerta="${String(alerta)}" ${estado === 'actual' ? h`aria-current="step"` : ''}>
    <span class="ciclo__nodo">${marca}</span><span class="ciclo__txt">${texto}</span>
  </li>`;
}

/** Stepper Borrador -> En revision -> Listo -> Seguimiento con linea de progreso animada. */
export function cicloExpediente(fase, seguimiento) {
  const pos = posicionEnCiclo(fase, seguimiento);
  return h`<ol class="ciclo" aria-label="Ciclo del expediente" style="--p: ${pos.avance.toFixed(3)}">
    ${PASOS_CICLO.map((p, i) => pasoCiclo(p, i, pos, seguimiento))}
  </ol>`;
}

/**
 * Stepper V2: barra fina de 4 segmentos con etiqueta; integrado en la cabecera del expediente.
 * Marcado: ol.seg-stepper > li[data-estado=hecho|actual|pendiente][data-alerta] > i + span
 */
export function cicloSegmentos(fase, seguimiento) {
  const pos = posicionEnCiclo(fase, seguimiento);
  const paso = (p, i) => {
    const estado = estadoDelPaso(i, pos);
    const alerta = i === 1 && pos.subsanacion;
    let texto = p.texto;
    if (alerta) texto = 'Subsanación';
    else if (i === 3 && pos.enSeguimiento) texto = ESTADOS[seguimiento]?.texto ?? p.texto;
    return h`<li data-estado="${estado}" data-alerta="${String(alerta)}" ${estado === 'actual' ? h`aria-current="step"` : ''}><i aria-hidden="true"></i><span>${texto}</span></li>`;
  };
  return h`<ol class="seg-stepper" aria-label="Ciclo del expediente">${PASOS_CICLO.map(paso)}</ol>`;
}

/** Version compacta para tarjetas: cuatro tramos que se llenan segun el ciclo. */
export function cicloMini(fase, seguimiento) {
  const pos = posicionEnCiclo(fase, seguimiento);
  return h`<span class="ciclo-mini" role="img" aria-label="Paso ${pos.indice + 1} de 4 del ciclo" data-alerta="${String(pos.subsanacion)}">
    ${[0, 1, 2, 3].map((i) => h`<i data-on="${String(i <= pos.indice)}"></i>`)}
  </span>`;
}

export function avatar(nombre, clase = '') {
  return h`<span class="avatar ${clase}" aria-hidden="true">${iniciales(nombre)}</span>`;
}

/**
 * Tarjeta de expediente (enlace completo al detalle). `i` escalona la entrada.
 * @param {any} e fila de EXP-02
 */
export function tarjetaExpediente(e, i = 0) {
  const enSeguimiento = e.seguimiento && e.seguimiento !== 'NO_PRESENTADO';
  return h`<li class="exp-item" data-reveal="soft" style="--i: ${Math.min(i, 8)}">
    <a class="exp-card spot" href="/app/expedientes/${e.id}" data-link data-vt-id="${e.id}" data-testid="exp-${e.codigo}">
      <span class="exp-card__top">
        <span class="exp-card__code mono">${e.codigo}</span>
        ${badgeEstado(e.fase)}
      </span>
      <strong class="exp-card__cliente">${e.clienteNombre}</strong>
      <span class="exp-card__mod">${e.modalidadNombre ?? e.modalidadCodigo}${e.esResidencia === false ? h` <span class="chip chip--sm" data-tone="neutral">No es residencia</span>` : ''}</span>
      ${cicloMini(e.fase, e.seguimiento)}
      <span class="exp-card__foot">
        <span class="exp-card__resp">${avatar(e.responsable?.nombre ?? '?')}<span>${e.responsable?.nombre ?? 'Sin responsable'}</span></span>
        <span class="exp-card__chips">
          ${enSeguimiento ? chipEstadoSeguro(e.seguimiento) : ''}
          ${chipVence(e.venceEn, e.vencido)}
        </span>
      </span>
    </a>
  </li>`;
}

export function esqueletoTarjetas(n = 6) {
  return h`<ul class="exp-grid" aria-busy="true" aria-label="Cargando" data-testid="estado-carga">
    ${Array.from({ length: n }, () => h`<li class="exp-item"><div class="exp-card exp-card--skel"><span class="skel" style="width: 38%"></span><span class="skel skel--title" style="width: 70%"></span><span class="skel" style="width: 52%"></span><span class="skel" style="width: 100%; height: 0.4rem"></span><span class="skel" style="width: 64%"></span></div></li>`)}
  </ul>`;
}

/** Buscador con icono y atajo "/" (lo atiende el shell sobre [data-buscar-vista]). */
export function campoBusqueda({ id, valor = '', etiqueta, placeholder }) {
  return h`<div class="field field--search">
    <label class="sr-only" for="${id}">${etiqueta}</label>
    <div class="input-icon">
      ${icono('search')}
      <input class="input" id="${id}" name="q" type="search" inputmode="search" enterkeyhint="search" autocomplete="off" spellcheck="false" placeholder="${placeholder}" value="${valor}" data-buscar-vista />
      <kbd class="search__kbd" aria-hidden="true">/</kbd>
    </div>
  </div>`;
}

/** Grupo de chips excluyentes (role=group + aria-pressed). opciones: [[valor, texto]] */
export function chipsFiltro({ nombre, etiqueta, opciones, valor }) {
  return h`<div class="chips-row" role="group" aria-label="${etiqueta}" data-chips="${nombre}">
    ${opciones.map(([v, texto]) => h`<button type="button" class="chip-filter" data-valor="${v}" aria-pressed="${String(v === valor)}">${texto}</button>`)}
  </div>`;
}

/** Marca como activo el chip del grupo con ese valor. */
export function marcarChips(grupo, valor) {
  grupo
    .querySelectorAll('[data-valor]')
    .forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.valor === valor)));
}

/**
 * Hoja inferior de filtros (movil): mueve el formulario de filtros a una hoja arrastrable y lo devuelve al cerrar.
 * @param {HTMLElement} origen contenedor donde vive el formulario en escritorio
 * @param {HTMLElement} formulario
 * @param {string} titulo
 */
export function abrirHojaFiltros(origen, formulario, titulo = 'Filtros') {
  const hoja = document.createElement('dialog');
  hoja.className = 'sheet sheet--filtros';
  hoja.setAttribute('aria-label', titulo);
  montar(
    hoja,
    h`<span class="sheet__grab" aria-hidden="true"></span><div class="sheet__body"><div class="sheet__head"><h2>${titulo}</h2><button class="btn btn--primary btn--sm" type="button" data-aplicar>Ver resultados</button></div><div data-destino></div></div>`,
  );
  document.body.append(hoja);
  hoja.querySelector('[data-destino]').append(formulario);
  hacerHojaArrastrable(hoja);
  cerrarAlPulsarFondo(hoja);
  hoja.querySelector('[data-aplicar]').addEventListener('click', () => hoja.close());
  hoja.addEventListener(
    'close',
    () => {
      origen.append(formulario);
      setTimeout(() => hoja.remove(), 400);
    },
    { once: true },
  );
  hoja.showModal();
  return hoja;
}

/** Par etiqueta/valor para fichas. */
export function dato(etiqueta, valor, { mono = false } = {}) {
  const vacio = valor === undefined || valor === null || valor === '';
  return h`<div class="dato"><dt>${etiqueta}</dt><dd class="${mono ? 'mono' : ''}${vacio ? ' dato--vacio' : ''}">${vacio ? 'Sin registrar' : valor}</dd></div>`;
}

/** Bloque de aviso de "dato por validar" (catalogo del proveedor). */
export function avisoValidar(texto) {
  return h`<p class="banner banner--warning" role="note">${icono('alert')}<span>${texto}</span></p>`;
}

/** Selector `<select>` con etiqueta: opciones [[valor, texto]]. */
export function selector({
  id,
  nombre,
  etiqueta,
  opciones,
  valor = '',
  vacio = '',
  requerido = false,
  ayuda = '',
}) {
  return h`<div class="field">
    <label class="field__label" for="${id}">${etiqueta}</label>
    <select class="select" id="${id}" name="${nombre}" ${requerido ? h`required data-validate="requerido"` : ''}>
      ${vacio ? h`<option value="">${vacio}</option>` : ''}
      ${opciones.map(([v, t]) => h`<option value="${v}" ${String(v) === String(valor) ? h`selected` : ''}>${t}</option>`)}
    </select>
    ${ayuda ? h`<p class="field__hint">${ayuda}</p>` : ''}
  </div>`;
}

/** ¿La tecla pulsada es el atajo "/" fuera de un campo de texto? */
export function esAtajoBuscar(e) {
  const t = e.target;
  const escribiendo =
    t instanceof HTMLElement &&
    (t.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName));
  return e.key === '/' && !e.ctrlKey && !e.metaKey && !e.altKey && !escribiendo;
}

/** Actualiza la barra de direcciones con los filtros activos (sin crear historial ni navegar). */
export function sincronizarUrl(parametros) {
  const consulta = new URLSearchParams();
  for (const [k, v] of Object.entries(parametros)) {
    if (v !== undefined && v !== null && v !== '' && v !== false) consulta.set(k, String(v));
  }
  const texto = consulta.toString();
  history.replaceState(null, '', `${globalThis.location.pathname}${texto ? `?${texto}` : ''}`);
}

/** Debounce simple para el buscador. */
export function retardar(fn, ms = 280) {
  let t;
  return (...args) => {
    clearTimeout(t);
    t = setTimeout(() => fn(...args), ms);
  };
}

/**
 * Sustituye el panel de una pestaña por uno limpio (sin los escuchas de la pestaña anterior).
 * Cada pestaña interactiva enlaza sus propios eventos al montarse; esto evita que se acumulen al recargarla.
 * @param {HTMLElement} contenedor
 * @returns {HTMLElement|null}
 */
export function renovarPanel(contenedor) {
  const viejo = contenedor.querySelector('[data-panel]');
  if (!viejo) return null;
  const nuevo = viejo.cloneNode(false);
  viejo.replaceWith(nuevo);
  return nuevo;
}
