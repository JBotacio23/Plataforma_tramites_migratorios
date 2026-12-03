import { iniciarTabs } from '../../components/tabs.js';
import { toast } from '../../components/toast.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { RUTAS } from '../rutas.js';

const INFO_TABS = {
  P07: [
    'Formulario',
    'Pasos por sección del catálogo, con campos condicionales que recalculan los requeridos.',
  ],
  P08: [
    'Documentos',
    'Un FileDrop por requisito, con estado, límites visibles, versiones y reutilización con validación de vigencia.',
  ],
  P09: [
    'Comprobaciones',
    'Vista previa de los campos mínimos, autorización de consulta vigente y resultado con estado explícito (Coincide, No coincide, Desconocido, Sin conexión, SIMULADO).',
  ],
  P10: [
    'Revisión',
    'Aceptar u observar documentos con motivo y preflight de aprobación con la lista de bloqueos.',
  ],
  P11: [
    'Seguimiento SNM',
    'Línea de actuaciones registradas a mano. Registro manual: no se envía nada al SNM.',
  ],
  P14: [
    'Poderes',
    'Registro de poderes con estados En revisión, Aprobada, Rechazada, Revocada o Vencido. Preparar es posible con poder pendiente; actuar no.',
  ],
};

const PASOS_WIZARD = [
  'Datos comunes',
  'Datos de la modalidad',
  'Documentos',
  'Comprobaciones',
  'Resumen',
];

function arte(nombreIcono) {
  return h`<div class="empty__art" aria-hidden="true"><span class="orb orb--lg" style="width: 5.25rem; height: 5.25rem">${icono(nombreIcono, 'i--xl')}</span></div>`;
}

function vacio(ruta, titulo, texto, cta) {
  return h`<div class="empty" data-testid="estado-vacio">
    ${arte(ruta.icono)}
    <h2>${titulo}</h2>
    <p>${texto}</p>
    ${
      cta
        ? h`<button class="btn btn--secondary" type="button" data-pronto aria-disabled="true">${cta}</button>`
        : ''
    }
  </div>`;
}

function cargando() {
  return h`<div class="stack" style="--stack: 0.9rem" data-testid="estado-carga" aria-busy="true" aria-label="Cargando contenido">
    <span class="skel skel--title"></span>
    ${[0, 1, 2].map(
      () =>
        h`<div class="cluster" style="flex-wrap: nowrap"><span class="skel skel--circle"></span><div style="flex: 1"><span class="skel" style="width: 70%"></span><span class="skel" style="width: 40%; margin-top: 0.5rem"></span></div></div>`,
    )}
  </div>`;
}

function error(ruta) {
  return h`<div class="empty empty--error" data-testid="estado-error" role="alert">
    ${arte('alert')}
    <h2>No pudimos cargar ${ruta.titulo.toLowerCase()}</h2>
    <p>Revisa tu conexión e inténtalo de nuevo. Si el problema continúa, avisa al administrador de tu bufete.</p>
    <button class="btn btn--secondary" type="button" data-reintentar>${icono('refresh')}Reintentar</button>
  </div>`;
}

function migas(ruta) {
  const padre = ruta.padre ? RUTAS.find((r) => r.patron === ruta.padre) : null;
  return h`<nav class="crumbs" aria-label="Migas de pan">
    <a href="/app" data-link>Portal</a>
    ${padre ? h`${icono('chevron-right', 'i--sm')}<a href="${padre.patron}" data-link>${padre.titulo}</a>` : ''}
    ${icono('chevron-right', 'i--sm')}<span aria-current="page">${ruta.titulo}</span>
  </nav>`;
}

/** @param {{ ruta: import('../rutas.js').Ruta, parametros: string[] }} ctx */
export function render({ ruta, parametros }) {
  const tabs = ruta.tabs ?? [];
  return h`<div class="view__inner">
    ${migas(ruta)}
    <header class="view-head">
      <div class="view-head__txt">
        ${ruta.id === '404' ? '' : h`<span class="eyebrow">Pantalla ${ruta.id} · Maqueta</span>`}
        <h1 tabindex="-1" data-testid="titulo-vista">${ruta.titulo}${parametros[0] ? h` <small class="text-3">· ${parametros[0].slice(0, 12)}</small>` : ''}</h1>
        <p class="text-2">${ruta.desc}</p>
      </div>
      ${
        ruta.acciones?.length
          ? h`<div class="view-head__actions">${ruta.acciones.map(
              (a) =>
                h`<button class="btn btn--primary" type="button" data-pronto aria-disabled="true" data-tip="Disponible en ${ruta.fase}">${icono(a.icono)}${a.texto}</button>`,
            )}</div>`
          : ''
      }
    </header>

    <ul class="meta-row" aria-label="Datos de la pantalla">
      <li class="chip" data-tone="neutral">${icono('user', 'i--sm')}<span>${ruta.rol}</span></li>
      <li class="chip" data-tone="neutral">${icono('list', 'i--sm')}<span>${ruta.hu}</span></li>
      <li class="chip" data-tone="info">${icono('stamp', 'i--sm')}<span>Se conecta en ${ruta.fase}</span></li>
    </ul>

    ${
      ruta.wizard
        ? h`<ol class="stepper" aria-label="Pasos del formulario">${PASOS_WIZARD.map(
            (p, i) => h`<li ${i === 0 ? h`aria-current="step"` : ''}><span>${p}</span></li>`,
          )}</ol>`
        : ''
    }

    ${
      tabs.length
        ? h`<div class="tabs tabs--line" role="tablist" aria-label="Secciones de ${ruta.titulo}" data-tabs data-panel-compartido>${tabs.map(
            (t, i) =>
              h`<button type="button" role="tab" id="tab-${t.id}" aria-controls="cuerpo-vista" aria-selected="${String(i === 0)}" ${i === 0 ? '' : h`tabindex="-1"`}>${t.titulo}</button>`,
          )}</div>`
        : ''
    }

    <section class="card view-card" aria-label="Contenido de la pantalla">
      <div class="view-card__bar">
        <span class="text-3" style="font-size: 0.8125rem">Estados de la pantalla (maqueta)</span>
        <div class="segmented" role="group" aria-label="Ver estado de la pantalla">
          <button type="button" data-estado="vacio" aria-pressed="true">Vacío</button>
          <button type="button" data-estado="carga" aria-pressed="false">Cargando</button>
          <button type="button" data-estado="error" aria-pressed="false">Error</button>
        </div>
      </div>
      <div data-cuerpo id="cuerpo-vista" ${tabs.length ? h`role="tabpanel"` : ''} class="view-card__body"></div>
    </section>

    ${
      ruta.wizard
        ? h`<div class="wizard-bar"><button class="btn btn--ghost" type="button" aria-disabled="true" data-pronto>${icono('chevron-left')}Atrás</button><span class="text-3">Borrador sin guardar</span><button class="btn btn--primary" type="button" aria-disabled="true" data-pronto>Siguiente${icono('chevron-right')}</button></div>`
        : ''
    }
  </div>`;
}

/** Fragmento del cuerpo segun el estado simulado de la maqueta. */
function fragmentoDeEstado(ruta, tabs, e) {
  if (e.estado === 'carga') return cargando();
  if (e.estado === 'error') return error(ruta);
  const tab = tabs.find((t) => t.id === e.pestana);
  if (!tab) return vacio(ruta, ruta.vacio.titulo, ruta.vacio.texto, ruta.vacio.cta);
  const extra = tab.pantalla ? INFO_TABS[tab.pantalla] : null;
  return vacio(
    ruta,
    `${extra ? extra[0] : tab.titulo}: sin datos todavía`,
    extra ? extra[1] : `La pestaña «${tab.titulo}» se llena con datos reales en ${ruta.fase}.`,
  );
}

function sincronizarEstado(raiz, estado) {
  raiz
    .querySelectorAll('[data-estado]')
    .forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.estado === estado)));
}

function pintarMaqueta(ctx) {
  const { raiz, ruta, tabs, e } = ctx;
  montar(raiz.querySelector('[data-cuerpo]'), fragmentoDeEstado(ruta, tabs, e));
  raiz.querySelector('[data-reintentar]')?.addEventListener('click', () => {
    cambiarEstado(ctx, 'carga');
    setTimeout(() => cambiarEstado(ctx, 'vacio'), 900);
  });
}

function cambiarEstado(ctx, estado) {
  ctx.e.estado = estado;
  sincronizarEstado(ctx.raiz, estado);
  pintarMaqueta(ctx);
}

/** @param {HTMLElement} raiz @param {{ ruta: import('../rutas.js').Ruta }} ctx */
export function iniciar(raiz, { ruta }) {
  const tabs = ruta.tabs ?? [];
  const ctx = { raiz, ruta, tabs, e: { estado: 'vacio', pestana: tabs[0]?.id ?? null } };

  raiz
    .querySelectorAll('[data-estado]')
    .forEach((b) =>
      b.addEventListener('click', () => cambiarEstado(ctx, b.dataset.estado ?? 'vacio')),
    );
  raiz.addEventListener('click', (ev) => {
    if (!(ev.target instanceof Element) || !ev.target.closest('[data-pronto]')) return;
    toast({
      titulo: 'Disponible más adelante',
      texto: `Esta acción se conecta a la API en ${ruta.fase}.`,
      tono: 'info',
    });
  });

  const lista = raiz.querySelector('[data-tabs]');
  if (lista) {
    iniciarTabs(lista);
    lista.addEventListener('tm:tab', () => {
      ctx.e.pestana = lista.querySelector('[aria-selected="true"]')?.id.replace('tab-', '') ?? null;
      pintarMaqueta(ctx);
    });
  }
  pintarMaqueta(ctx);
}
