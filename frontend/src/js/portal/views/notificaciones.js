// P13 · Notificaciones: bandeja del usuario con marca de leido y contador (NOT-01..04).
import { manejarError } from '../../components/errores.js';
import { toast } from '../../components/toast.js';
import { apiGet } from '../../core/api.js';
import { contar, formatearFecha, formatearFechaHora, haceCuanto } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { infoAviso, marcarLeido, marcarTodos, urlDeAviso } from '../avisos.js';
import {
  cabecera,
  chipsFiltro,
  crearCargador,
  marcarChips,
  paginador,
  vacioIlustrado,
} from '../ui.js';

const TAMANO = 20;
const FILTROS = [
  ['todas', 'Todas'],
  ['noLeidas', 'Sin leer'],
];

export function render() {
  return h`<div class="view__inner">
    ${cabecera({
      eyebrow: 'Avisos',
      titulo: 'Notificaciones',
      texto:
        'Plazos cercanos, asignaciones y decisiones de revisión. Cada aviso se genera una sola vez.',
      acciones: h`<button class="btn btn--secondary" type="button" data-marcar-todas>${icono('check', 'i--sm')}Marcar todas como leídas</button>`,
    })}
    <div class="nt-barra">${chipsFiltro({ nombre: 'filtro', etiqueta: 'Filtrar avisos', opciones: FILTROS, valor: 'todas' })}</div>
    <div class="panel-datos" data-lista aria-live="polite"></div>
  </div>`;
}

const TONO_ICO = {
  warning: 'warning',
  danger: 'danger',
  success: 'success',
  info: 'info',
  violet: 'violet',
};

function itemAviso(n, i) {
  const info = infoAviso(n.tipo);
  const destino = urlDeAviso(n);
  return h`<li class="nt" data-id="${n.id}" data-leida="${String(n.leida)}" data-reveal="soft" style="--i: ${Math.min(i, 8)}">
    <span class="ico-chip" data-tone="${TONO_ICO[info.tono] ?? 'violet'}">${icono(info.icono, 'i--sm')}</span>
    <div class="nt__txt">
      <strong>${n.titulo}</strong>
      <p>${n.cuerpo}</p>
      <span class="nt__tipo">${info.texto}</span>
    </div>
    <time class="nt__t" datetime="${n.creadaEn}" title="${formatearFechaHora(n.creadaEn)}">${haceCuanto(n.creadaEn)}</time>
    <div class="nt__acc">
      ${destino ? h`<a class="btn btn--secondary btn--sm" href="${destino}" data-link data-abrir="${n.id}">Abrir ${icono('arrow-right', 'i--sm')}</a>` : ''}
      ${n.leida ? '' : h`<button class="btn-sq" type="button" data-leer="${n.id}" aria-label="Marcar como leída" title="Marcar como leída">${icono('check', 'i--sm')}</button>`}
    </div>
  </li>`;
}

const DIA = 86_400_000;
function etiquetaDia(iso) {
  const d = new Date(iso);
  const hoy = new Date();
  const diff = Math.round(
    (new Date(hoy.getFullYear(), hoy.getMonth(), hoy.getDate()) -
      new Date(d.getFullYear(), d.getMonth(), d.getDate())) /
      DIA,
  );
  if (diff <= 0) return 'Hoy';
  if (diff === 1) return 'Ayer';
  if (diff < 7) return `Hace ${diff} días`;
  return formatearFecha(iso);
}

/** Agrupa por día conservando el orden (más reciente primero). */
function porDia(items) {
  const grupos = [];
  for (const n of items) {
    const et = etiquetaDia(n.creadaEn);
    const g = grupos.at(-1);
    if (g?.etiqueta === et) g.items.push(n);
    else grupos.push({ etiqueta: et, items: [n] });
  }
  return grupos;
}

function grupoAvisos(g, base) {
  const sinLeer = g.items.filter((n) => !n.leida).length;
  return h`<section class="nt-grupo" aria-label="${g.etiqueta}">
    <header class="nt-grupo__cab"><h2>${g.etiqueta}</h2>${sinLeer ? h`<span class="chip chip--sm" data-tone="violet"><span>${sinLeer} sin leer</span></span>` : ''}</header>
    <ul class="nt-lista">${g.items.map((n, i) => itemAviso(n, base + i))}</ul>
  </section>`;
}

function vacioAvisos(filtro) {
  return vacioIlustrado({
    icono: 'bell',
    titulo: filtro === 'noLeidas' ? 'No tienes avisos sin leer' : 'Estás al día',
    texto: 'Los avisos de plazos, asignaciones y revisiones llegarán aquí.',
  });
}

function recargar(k) {
  const { e } = k;
  return k.cargar(
    () =>
      apiGet('/notificaciones', {
        params: { soloNoLeidas: e.filtro === 'noLeidas' ? 'true' : '', page: e.page, size: TAMANO },
      }),
    (pagina) => {
      if (pagina.items.length === 0) {
        montar(k.lista, vacioAvisos(e.filtro));
        return;
      }
      montar(
        k.lista,
        h`<div class="nt-wrap panel">${porDia(pagina.items).map((g, i) => grupoAvisos(g, i * 3))}</div>${pagina.total > TAMANO ? paginador(pagina) : ''}`,
      );
    },
  );
}

async function leer(k, id) {
  await marcarLeido(id);
  const tarjeta = k.lista.querySelector(`.nt[data-id="${CSS.escape(id)}"]`);
  if (!tarjeta) return;
  if (k.e.filtro === 'noLeidas') {
    recargar(k);
    return;
  }
  tarjeta.dataset.leida = 'true';
  tarjeta.querySelector('[data-leer]')?.remove();
}

async function leerTodas(k) {
  const n = await marcarTodos();
  toast({
    titulo: n
      ? contar(n, 'aviso marcado como leído', 'avisos marcados como leídos')
      : 'No había avisos sin leer',
    tono: 'success',
  });
  recargar(k);
}

async function alPulsar(k, ev) {
  const t = ev.target instanceof Element ? ev.target : null;
  if (!t) return;
  try {
    const uno = t.closest('[data-leer]');
    const abrir = t.closest('[data-abrir]');
    const pag = t.closest('[data-pag]');
    if (uno) await leer(k, uno.dataset.leer);
    else if (abrir) marcarLeido(abrir.dataset.abrir).catch(() => {});
    else if (pag) {
      k.e.page += pag.dataset.pag === 'next' ? 1 : -1;
      recargar(k);
    } else if (t.closest('[data-marcar-todas]')) await leerTodas(k);
  } catch (err) {
    manejarError(err);
  }
}

export function iniciar(raiz) {
  const lista = raiz.querySelector('[data-lista]');
  const k = {
    lista,
    chips: raiz.querySelector('[data-chips="filtro"]'),
    e: { filtro: 'todas', page: 0 },
    cargar: crearCargador(lista, { titulo: 'No pudimos cargar tus avisos' }),
  };
  k.chips.addEventListener('click', (ev) => {
    const b = ev.target instanceof Element ? ev.target.closest('[data-valor]') : null;
    if (!b) return;
    k.e.filtro = b.dataset.valor;
    k.e.page = 0;
    marcarChips(k.chips, k.e.filtro);
    recargar(k);
  });
  raiz.addEventListener('click', (ev) => alPulsar(k, ev));
  recargar(k);
}
