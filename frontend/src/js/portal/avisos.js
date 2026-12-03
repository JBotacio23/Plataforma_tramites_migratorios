/**
 * Avisos del portal (NOT-01..04): contador de la campana y de la barra lateral, y el panel lateral de notificaciones.
 * El servidor calcula todo con los permisos del usuario; aqui solo se pinta. El Proveedor no tiene bandeja.
 */
import { apiGet, apiPost } from '../core/api.js';
import { haceCuanto } from '../core/format.js';
import { h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';
import { esProveedor } from '../core/sesion.js';

/** Icono y tono por tipo de aviso (NOT-01). */
export const TIPOS_AVISO = Object.freeze({
  PLAZO_CERCANO: { icono: 'clock', tono: 'warning', texto: 'Plazo cercano' },
  ASIGNACION: { icono: 'user', tono: 'info', texto: 'Asignación' },
  REVISION_SOLICITADA: { icono: 'inbox', tono: 'info', texto: 'Revisión solicitada' },
  DECISION_REVISION: { icono: 'check-circle', tono: 'success', texto: 'Decisión de revisión' },
  PODER_PENDIENTE: { icono: 'id-card', tono: 'warning', texto: 'Poder pendiente' },
  COMPROBACION_CADUCADA: { icono: 'alert', tono: 'warning', texto: 'Comprobación caducada' },
  CUARENTENA: { icono: 'shield', tono: 'danger', texto: 'Archivo en cuarentena' },
  LICENCIA: { icono: 'card', tono: 'warning', texto: 'Licencia' },
  SISTEMA: { icono: 'info', tono: 'info', texto: 'Sistema' },
});

export const infoAviso = (tipo) => TIPOS_AVISO[tipo] ?? TIPOS_AVISO.SISTEMA;

/** Pantalla a la que lleva un aviso (refTipo + refId), o null si no enlaza. */
export function urlDeAviso(n) {
  if (!n.refId) return null;
  if (n.refTipo === 'EXPEDIENTE') return `/app/expedientes/${n.refId}`;
  if (n.refTipo === 'CLIENTE') return `/app/clientes/${n.refId}`;
  return null;
}

let ultimos = { noLeidas: 0, vencidos: 0, enRevision: 0 };

export const contadoresActuales = () => ultimos;

function pintarContadores(c) {
  document.querySelectorAll('[data-contador-campana]').forEach((el) => {
    el.hidden = c.noLeidas === 0;
    el.textContent = c.noLeidas > 99 ? '99+' : String(c.noLeidas);
  });
  document.querySelectorAll('[data-contador-nav]').forEach((el) => {
    el.hidden = c.noLeidas === 0;
    el.textContent = c.noLeidas > 99 ? '99+' : String(c.noLeidas);
  });
  document.querySelectorAll('[data-contador-revision]').forEach((el) => {
    el.hidden = !c.enRevision;
    el.textContent = String(c.enRevision ?? 0);
  });
  const campana = document.querySelector('[data-testid="campana"]');
  if (campana) {
    campana.setAttribute(
      'aria-label',
      c.noLeidas ? `Notificaciones, ${c.noLeidas} sin leer` : 'Notificaciones',
    );
  }
}

/** Vuelve a leer los contadores (NOT-04). Un fallo de red no molesta al usuario: se reintenta en el siguiente ciclo. */
export async function refrescarContadores() {
  if (esProveedor()) return ultimos;
  try {
    ultimos = await apiGet('/notificaciones/contadores');
    pintarContadores(ultimos);
    document.dispatchEvent(new CustomEvent('tm:contadores', { detail: ultimos }));
  } catch {
    /* silencioso */
  }
  return ultimos;
}

function itemAviso(n) {
  const info = infoAviso(n.tipo);
  const destino = urlDeAviso(n);
  const cuerpo = h`<span class="ico-chip" data-tone="${info.tono}">${icono(info.icono, 'i--sm')}</span><span class="aviso-item__txt"><strong>${n.titulo}</strong><small>${info.texto} · ${haceCuanto(n.creadaEn)}</small></span>`;
  return destino
    ? h`<a class="aviso-item" href="${destino}" data-link data-cerrar-drawer data-aviso="${n.id}" data-leida="${String(n.leida)}">${cuerpo}</a>`
    : h`<span class="aviso-item" data-aviso="${n.id}" data-leida="${String(n.leida)}">${cuerpo}</span>`;
}

function avisosVacios() {
  return h`<div class="empty" style="padding: 2.5rem 1rem">
    <span class="orb">${icono('bell')}</span>
    <h3 style="font-size: 1rem">Estás al día</h3>
    <p>Los avisos de plazos y revisiones llegarán aquí.</p>
  </div>`;
}

/** Agrupa en "Sin leer" y "Anteriores" (las leidas quedan abajo, atenuadas). */
function listaAvisos(items) {
  const nuevas = items.filter((n) => !n.leida);
  const leidas = items.filter((n) => n.leida);
  return h`${nuevas.length ? h`<p class="drawer__grupo">Sin leer · ${nuevas.length}</p>${nuevas.map(itemAviso)}` : ''}${leidas.length ? h`<p class="drawer__grupo">Anteriores</p>${leidas.map(itemAviso)}` : ''}`;
}

async function cargarPanel(zona) {
  if (!zona.firstElementChild)
    montar(
      zona,
      h`<div class="skel-list" aria-busy="true" aria-label="Cargando avisos"><span class="skel"></span><span class="skel" style="width: 70%"></span></div>`,
    );
  try {
    const pagina = await apiGet('/notificaciones', { params: { size: 20 } });
    montar(zona, pagina.items.length ? listaAvisos(pagina.items) : avisosVacios());
  } catch {
    montar(
      zona,
      h`<p class="note" style="padding: 0.75rem">${icono('wifi-off', 'i--sm')}<span>No pudimos cargar los avisos.</span></p>`,
    );
  }
}

/** Marca un aviso como leido (NOT-02) y actualiza contadores. */
export async function marcarLeido(id) {
  await apiPost(`/notificaciones/${id}/leer`);
  await refrescarContadores();
}

/** Marca todos como leidos (NOT-03). */
export async function marcarTodos() {
  const r = await apiPost('/notificaciones/leer-todas');
  await refrescarContadores();
  return r?.marcadas ?? 0;
}

/**
 * Conecta la campana: abre el panel lateral y carga la lista, marca como leido al pulsar un aviso y sondea
 * los contadores cada minuto (y al volver a la pestana).
 * @param {HTMLElement} raiz
 */
export function iniciarAvisos(raiz) {
  const panel = raiz.querySelector('#drawer-avisos');
  const zona = raiz.querySelector('[data-notif-lista]');
  raiz.querySelector('[data-abrir-avisos]')?.addEventListener('click', () => {
    panel?.showModal();
    if (zona && !esProveedor()) cargarPanel(zona);
  });
  panel?.addEventListener('mousedown', (e) => {
    if (e.target === panel) panel.close();
  });
  panel?.addEventListener('click', async (e) => {
    const t = e.target instanceof Element ? e.target : null;
    const item = t?.closest('[data-aviso][data-leida="false"]');
    if (item) marcarLeido(item.dataset.aviso).catch(() => {});
    if (t?.closest('[data-cerrar-drawer]')) panel.close();
    if (t?.closest('[data-marcar-todos]')) {
      await marcarTodos().catch(() => {});
      if (zona) cargarPanel(zona);
    }
  });
  if (esProveedor()) return;
  document.addEventListener('tm:avisos', refrescarContadores);
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) refrescarContadores();
  });
  setInterval(() => {
    if (!document.hidden) refrescarContadores();
  }, 60000);
  refrescarContadores();
}
