// P10 · Revisión V2: bandeja tipo inbox. Lista a la izquierda (casos remitidos, poderes, historial) y panel de decisión a la derecha
// con el preflight como checklist compacto y contador de bloqueos. Decidir un caso sigue ocurriendo en la pestaña Revisión del expediente.
import { chipEstadoSeguro } from '../../components/estados.js';
import { ApiError, apiGet } from '../../core/api.js';
import { formatearFecha, formatearFechaHora, haceCuanto, iniciales } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { tieneRol, veCartera } from '../../core/sesion.js';
import { enlazarPoderes, listaPoderes } from '../pestanas/poderes.js';
import { ETIQUETA_BLOQUEO, elementosChecklist, pestanaDe } from '../pestanas/revision-caso.js';
import { cabecera, crearCargador, errorDeCarga, vacioIlustrado } from '../ui.js';

export function render() {
  return h`<div class="view__inner">
    ${cabecera({
      eyebrow: 'Revisión independiente',
      titulo: 'Revisión',
      texto: 'Quien prepara un caso o registra un poder nunca lo decide.',
    })}
    <div data-revision aria-live="polite"></div>
  </div>`;
}

/* ------------------------------ lista (izquierda) ------------------------------ */

const VISTAS = {
  casos: { texto: 'Casos', icono: 'inbox' },
  poderes: { texto: 'Poderes', icono: 'scale' },
  remitidos: { texto: 'Remitidos', icono: 'history' },
};

function itemCaso(b, sel) {
  const pend = b.documentosPendientes;
  return h`<li><button type="button" class="rev-item" data-sel="${b.expedienteId}" aria-current="${String(sel)}" data-testid="bandeja-${b.codigo}">
    <span class="avatar" aria-hidden="true">${iniciales(b.clienteNombre)}</span>
    <span class="rev-item__txt"><strong>${b.clienteNombre}</strong><small><span class="mono">${b.codigo}</span> · ${b.modalidadNombre}</small>
      <span class="rev-item__chips">
        ${b.esSubsanacion ? h`<span class="chip chip--sm" data-tone="violet"><span>Subsanación</span></span>` : ''}
        <span class="chip chip--sm" data-tone="${pend || !b.documentosTotal ? 'warning' : 'success'}"><span>${b.documentosTotal ? `${pend} de ${b.documentosTotal} por decidir` : 'Sin documentos aportados'}</span></span>
        ${b.vencido ? chipEstadoSeguro('VENCIDO') : ''}
      </span></span>
    <time class="rev-item__t" datetime="${b.remitidaEn}" title="${formatearFechaHora(b.remitidaEn)}">${haceCuanto(b.remitidaEn)}</time>
  </button></li>`;
}

function itemPoder(p, sel) {
  return h`<li><button type="button" class="rev-item" data-sel="${p.id}" aria-current="${String(sel)}">
    <span class="avatar" aria-hidden="true">${iniciales(p.clienteNombre)}</span>
    <span class="rev-item__txt"><strong>${p.clienteNombre}</strong><small>${p.alcance}</small>
      <span class="rev-item__chips"><span class="chip chip--sm" data-tone="neutral"><span>Representante: ${p.abogadoNombre}</span></span></span></span>
    <time class="rev-item__t" datetime="${p.registradaEn}" title="${formatearFechaHora(p.registradaEn)}">${haceCuanto(p.registradaEn)}</time>
  </button></li>`;
}

function itemRemitido(e, sel) {
  return h`<li><button type="button" class="rev-item" data-sel="${e.id}" aria-current="${String(sel)}">
    <span class="avatar" aria-hidden="true">${iniciales(e.clienteNombre)}</span>
    <span class="rev-item__txt"><strong>${e.clienteNombre}</strong><small><span class="mono">${e.codigo}</span> · ${e.modalidadNombre ?? e.modalidadCodigo}</small>
      <span class="rev-item__chips">${chipEstadoSeguro(e.fase)}</span></span>
    <time class="rev-item__t" datetime="${e.remitidaEn}" title="${formatearFechaHora(e.remitidaEn)}">${haceCuanto(e.remitidaEn)}</time>
  </button></li>`;
}

const ITEM = { casos: itemCaso, poderes: itemPoder, remitidos: itemRemitido };
const VACIO = {
  casos: ['inbox', 'Bandeja vacía', 'Cuando un abogado te remita un caso, lo verás aquí.'],
  poderes: [
    'scale',
    'Sin poderes pendientes',
    'Los poderes registrados llegan aquí para decidirlos.',
  ],
  remitidos: ['history', 'Aún no remitiste ningún caso', 'Los casos que remitas quedarán aquí.'],
};

function listaVista(k) {
  const v = k.e.vista;
  const filas = k.items(v);
  const [ic, titulo, texto] = VACIO[v];
  return filas.length
    ? h`<ul class="rev-ul" role="list">${filas.map((f) => ITEM[v](f, k.idDe(v, f) === k.e.sel))}</ul>`
    : vacioIlustrado({ icono: ic, titulo, texto });
}

function columnaLista(k) {
  return h`<section class="rev-lista panel" aria-label="Bandeja">
    <div class="rev-tabs" role="group" aria-label="Qué revisar">
      ${k.vistas.map((v) => h`<button type="button" class="rev-tab" data-vista="${v}" aria-pressed="${String(v === k.e.vista)}"><span>${VISTAS[v].texto}</span><b class="count">${k.items(v).length}</b></button>`)}
    </div>
    <div class="rev-scroll" data-lista>${listaVista(k)}</div>
  </section>`;
}

/* ------------------------------ panel de decisión (derecha) ------------------------------ */

const plural = (n, uno, varios) => `${n} ${n === 1 ? uno : varios}`;

function filaPreflight({ r, tipo, b }, expedienteId) {
  const ic = { ok: 'check-circle', bloqueo: 'x-circle', aviso: 'alert' }[tipo];
  const pest = b ? pestanaDe(b.codigo) : r.tipo === 'DOCUMENTO' ? 'documentos' : 'comprobaciones';
  return h`<li class="pf-fila" data-tipo="${tipo}">
    <span class="pf-fila__marca">${icono(ic, 'i--sm')}</span>
    <span class="pf-fila__txt"><strong>${r.nombre}</strong>${b ? h`<small>${b.mensaje}</small>` : ''}</span>
    ${b ? h`<span class="chip chip--sm" data-tone="${tipo === 'bloqueo' ? 'danger' : 'warning'}"><span>${ETIQUETA_BLOQUEO[b.codigo] ?? b.codigo}</span></span>` : h`<span class="pf-fila__ok">En regla</span>`}
    ${tipo === 'ok' ? '' : h`<a class="btn btn--ghost btn--sm" href="/app/expedientes/${expedienteId}?tab=${pest}" data-link>Ir${icono('arrow-right', 'i--sm')}</a>`}
  </li>`;
}

function filaIndependencia(ind) {
  return h`<li class="pf-fila" data-tipo="${ind.cumple ? 'ok' : 'bloqueo'}"><span class="pf-fila__marca">${icono(ind.cumple ? 'check-circle' : 'x-circle', 'i--sm')}</span><span class="pf-fila__txt"><strong>Independencia del revisor</strong>${ind.cumple ? '' : h`<small>${ind.motivo ?? 'No cumples la regla de independencia.'}</small>`}</span>${ind.cumple ? h`<span class="pf-fila__ok">Cumple</span>` : h`<span class="chip chip--sm" data-tone="danger"><span>No cumple</span></span>`}</li>`;
}

function seccionPreflight(x, pf) {
  if (!pf) {
    return h`<p class="note">${icono('info', 'i--sm')}<span>No se pudo calcular el preflight. Ábrelo en el expediente.</span></p>`;
  }
  const { filas, sueltos } = elementosChecklist({ x }, pf);
  return h`<ul class="pf-lista" aria-label="Preflight de aprobación">
    ${pf.independencia ? filaIndependencia(pf.independencia) : ''}
    ${filas.map((f) => filaPreflight(f, x.id))}
    ${sueltos.map((b) => h`<li class="pf-fila" data-tipo="bloqueo"><span class="pf-fila__marca">${icono('x-circle', 'i--sm')}</span><span class="pf-fila__txt"><strong>${b.requisito ?? 'Expediente'}</strong><small>${b.mensaje}</small></span></li>`)}
  </ul>`;
}

function veredicto(pf) {
  const bloqueos = pf?.bloqueos.length ?? 0;
  const avisos = pf?.advertencias.length ?? 0;
  const listo = Boolean(pf?.puedeAprobar);
  let titulo = 'Sin datos';
  if (pf) titulo = listo ? 'Listo para aprobar' : plural(bloqueos, 'bloqueo', 'bloqueos').slice(2);
  return h`<div class="rev-veredicto" data-listo="${String(listo)}" role="status">
    <span class="rev-veredicto__n">${pf ? (listo ? '✓' : bloqueos) : '–'}</span>
    <span class="rev-veredicto__t"><strong>${titulo}</strong><small>${avisos ? plural(avisos, 'advertencia', 'advertencias') : 'sin advertencias'}</small></span>
  </div>`;
}

function panelCaso(item, x, pf) {
  const listo = Boolean(pf?.puedeAprobar);
  const v = x.versionActual;
  return h`<article class="rev-detalle panel surface-3" aria-labelledby="h-rev-caso" data-testid="panel-decision">
    <header class="rev-cab">
      <div class="rev-cab__id">
        <span class="eyebrow">Versión ${v?.numero ?? item.versionNumero}${item.esSubsanacion ? ' · Subsanación' : ''} · remitida ${haceCuanto(item.remitidaEn)}</span>
        <h2 id="h-rev-caso">${x.clienteNombre}</h2>
        <p><span class="mono">${x.codigo}</span> · ${x.modalidadNombre}</p>
      </div>
      ${veredicto(pf)}
    </header>
    <dl class="rev-meta">
      <div><dt>Responsable</dt><dd>${x.responsable?.nombre ?? '—'}</dd></div>
      <div><dt>Documentos</dt><dd>${item.documentosTotal ? `${item.documentosTotal - item.documentosPendientes} de ${item.documentosTotal} decididos` : 'Ninguno aportado'}</dd></div>
      <div><dt>Fase</dt><dd>${chipEstadoSeguro(x.fase)}</dd></div>
      <div><dt>Plazo</dt><dd>${x.venceEn ? formatearFecha(x.venceEn) : 'Sin plazo'}</dd></div>
    </dl>
    <section class="rev-pf" aria-labelledby="h-rev-pf">
      <div class="rev-pf__cab"><h3 id="h-rev-pf">Checklist de aprobación</h3></div>
      ${seccionPreflight(x, pf)}
    </section>
    <footer class="rev-acc">
      <p class="rev-acc__nota">${icono('lock', 'i--sm')}<span>${listo ? 'Sin bloqueos: ya puedes decidir.' : 'Aprobar se habilita al resolver los bloqueos.'} La decisión queda con la huella del contenido congelado.</span></p>
      <div class="acciones">
        <a class="btn btn--secondary" href="/app/expedientes/${x.id}" data-link>Ver expediente</a>
        <a class="btn btn--primary" href="/app/expedientes/${x.id}?tab=revision" data-link data-testid="abrir-decision">${icono('file-check', 'i--sm')}Revisar y decidir</a>
      </div>
    </footer>
  </article>`;
}

function panelRemitido(e) {
  return h`<article class="rev-detalle panel surface-3" aria-labelledby="h-rev-caso">
    <header class="rev-cab"><div class="rev-cab__id"><span class="eyebrow">Remitido ${formatearFechaHora(e.remitidaEn)}</span><h2 id="h-rev-caso">${e.clienteNombre}</h2><p><span class="mono">${e.codigo}</span> · ${e.modalidadNombre ?? e.modalidadCodigo}</p></div></header>
    <dl class="rev-meta"><div><dt>Fase</dt><dd>${chipEstadoSeguro(e.fase)}</dd></div><div><dt>Seguimiento SNM</dt><dd>${chipEstadoSeguro(e.seguimiento)}</dd></div></dl>
    <footer class="rev-acc"><div class="acciones"><a class="btn btn--primary" href="/app/expedientes/${e.id}?tab=revision" data-link>Abrir revisión${icono('arrow-right', 'i--sm')}</a></div></footer>
  </article>`;
}

const panelPoder = (p) =>
  h`<div class="rev-detalle rev-detalle--poder" data-testid="panel-decision-poder">${listaPoderes([p], { mostrarCliente: true })}</div>`;

const esqueletoPanel = () =>
  h`<div class="rev-detalle panel" aria-busy="true"><span class="skel" style="width: 30%"></span><span class="skel skel--title"></span><span class="skel skel--block"></span><span class="skel skel--block"></span></div>`;

const sinSeleccion = () =>
  h`<div class="rev-detalle panel rev-vacio">${icono('inbox', 'i--xl')}<p>Elige un elemento de la lista para ver su detalle.</p></div>`;

/* ------------------------------ carga ------------------------------ */

const o403 = (p) =>
  p.catch((e) => {
    if (e instanceof ApiError && (e.status === 403 || e.status === 404)) return null;
    throw e;
  });

async function obtener() {
  const [bandeja, poderes, remitidos] = await Promise.all([
    o403(apiGet('/revision/bandeja', { params: { size: 50 } })),
    o403(apiGet('/poderes/pendientes')),
    veCartera()
      ? o403(apiGet('/expedientes', { params: { remitidos: 'true', sort: 'REMISION', size: 20 } }))
      : Promise.resolve(null),
  ]);
  return { bandeja, poderes, remitidos };
}

function sinAcceso() {
  const texto = tieneRol('ADMINISTRADOR')
    ? 'El administrador gestiona al equipo, pero la decisión sobre un caso o un poder es independiente.'
    : 'Tu rol no incluye la revisión independiente.';
  return vacioIlustrado({
    icono: 'lock',
    titulo: 'Solo el rol Revisor decide casos y poderes',
    texto,
  });
}

export function iniciar(raiz) {
  const cont = raiz.querySelector('[data-revision]');
  const cargar = crearCargador(cont, { titulo: 'No pudimos cargar la revisión' });
  const cache = new Map();
  const k = { d: null, e: { vista: 'casos', sel: null }, vistas: [] };
  k.items = (v) =>
    ({ casos: k.d.bandeja?.items, poderes: k.d.poderes, remitidos: k.d.remitidos?.items })[v] ?? [];
  k.idDe = (v, f) => (v === 'casos' ? f.expedienteId : f.id);
  const primero = (v) => {
    const f = k.items(v)[0];
    return f ? k.idDe(v, f) : null;
  };

  async function seleccionar(id) {
    const caja = cont.querySelector('[data-detalle]');
    if (!caja) return;
    k.e.sel = id;
    cont
      .querySelectorAll('.rev-item')
      .forEach((b) => b.setAttribute('aria-current', String(b.dataset.sel === id)));
    const v = k.e.vista;
    const item = k.items(v).find((f) => k.idDe(v, f) === id);
    if (!item) return void montar(caja, sinSeleccion());
    if (v === 'poderes') return void montar(caja, panelPoder(item));
    if (v === 'remitidos') return void montar(caja, panelRemitido(item));
    montar(caja, esqueletoPanel());
    try {
      if (!cache.has(id)) {
        cache.set(
          id,
          Promise.all([
            apiGet(`/expedientes/${id}`),
            apiGet(`/expedientes/${id}/preflight-aprobacion`).catch(() => null),
          ]),
        );
      }
      const [x, pf] = await cache.get(id);
      if (k.e.sel === id && k.e.vista === v) montar(caja, panelCaso(item, x, pf));
    } catch (e) {
      cache.delete(id);
      if (k.e.sel === id) montar(caja, errorDeCarga(e, 'No pudimos cargar este caso'));
    }
    return undefined;
  }

  const recargar = () =>
    cargar(obtener, (d) => {
      k.d = d;
      const datos = { casos: d.bandeja, poderes: d.poderes, remitidos: d.remitidos };
      k.vistas = Object.keys(datos).filter((v) => datos[v]);
      if (k.vistas.length === 0) return montar(cont, sinAcceso());
      if (!k.vistas.includes(k.e.vista)) k.e.vista = k.vistas[0];
      cache.clear();
      const sigue = k.items(k.e.vista).some((f) => k.idDe(k.e.vista, f) === k.e.sel);
      montar(
        cont,
        h`<div class="rev">${columnaLista(k)}<div class="rev-der" data-detalle></div></div>`,
      );
      return seleccionar(sigue ? k.e.sel : primero(k.e.vista));
    });

  function cambiarVista(v) {
    k.e.vista = v;
    k.e.sel = null;
    cont
      .querySelectorAll('.rev-tab')
      .forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.vista === v)));
    montar(cont.querySelector('[data-lista]'), listaVista(k));
    seleccionar(primero(v));
  }

  cont.addEventListener('click', (ev) => {
    const t = ev.target instanceof Element ? ev.target : null;
    const vista = t?.closest('[data-vista]');
    if (vista) return cambiarVista(vista.dataset.vista);
    const sel = t?.closest('[data-sel]');
    if (sel) seleccionar(sel.dataset.sel);
    return undefined;
  });
  cont.addEventListener('keydown', (ev) => {
    if (!['ArrowDown', 'ArrowUp'].includes(ev.key)) return;
    const b = ev.target instanceof Element ? ev.target.closest('.rev-item') : null;
    if (!b) return;
    const li =
      ev.key === 'ArrowDown'
        ? b.parentElement.nextElementSibling
        : b.parentElement.previousElementSibling;
    const sig = li?.querySelector('.rev-item');
    if (sig) {
      ev.preventDefault();
      sig.focus();
      seleccionar(sig.dataset.sel);
    }
  });
  enlazarPoderes(cont, { poderes: () => k.d?.poderes ?? [], alCambiar: recargar });
  recargar();
}
