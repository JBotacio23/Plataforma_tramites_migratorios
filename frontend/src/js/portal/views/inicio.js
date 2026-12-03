// P01 · Inicio V2: saludo, 4 KPIs, "Tu trabajo de hoy" derivado de los datos y lateral con plazos, actividad y fases.
// Todo con datos reales de la API: si un dato no existe no se muestra ni se inventa.
import { apiGet } from '../../core/api.js';
import { contar, formatearEntero, haceCuanto } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import {
  esAbogado,
  esAdministracion,
  nivel,
  sesion,
  tieneRol,
  veCartera,
} from '../../core/sesion.js';
import { infoAviso, urlDeAviso } from '../avisos.js';
import { fechaLarga, modalidades, totalDe } from '../datos.js';
import { FASES, hoyPanama, sumarDias } from '../dominio.js';
import { ICONOS_MODALIDAD } from './catalogo.js';
import { crearCargador, esqueletoLista } from '../ui.js';

const primerNombre = () => (sesion()?.nombre ?? '').split(' ')[0] || 'bienvenido';
const DIAS_PLAZO = 14;

const SEGMENTOS = {
  BORRADOR: { texto: 'Borrador', color: 'var(--c-violet)' },
  EN_REVISION_INTERNA: { texto: 'En revisión', color: 'var(--c-warning)' },
  REQUIERE_SUBSANACION: { texto: 'Requiere subsanación', color: 'var(--c-danger)' },
  LISTO_PARA_PRESENTAR: { texto: 'Listo para presentar', color: 'var(--c-success)' },
};

function saludo() {
  const hora = Number(
    new Intl.DateTimeFormat('es-PA', {
      hour: 'numeric',
      hour12: false,
      timeZone: 'America/Panama',
    }).format(new Date()),
  );
  if (hora < 12) return 'Buenos días';
  return hora < 19 ? 'Buenas tardes' : 'Buenas noches';
}

export function render() {
  const nuevo = veCartera() && esAbogado();
  return h`<div class="view__inner" data-inicio>
    <section class="inicio-head" data-testid="saludo">
      <div class="inicio-head__txt">
        <span class="eyebrow">${fechaLarga()}</span>
        <h1 tabindex="-1" data-testid="titulo-vista">${saludo()}, ${primerNombre()}</h1>
        <p data-resumen data-testid="resumen-inicio">Preparando tu tablero…</p>
      </div>
      ${nuevo ? h`<a class="btn btn--primary" href="/app/expedientes/nuevo" data-link>${icono('plus')}Nuevo expediente</a>` : ''}
    </section>
    <div class="stack" style="--stack: 1.5rem" data-cuerpo></div>
  </div>`;
}

/* ------------------------------ piezas ------------------------------ */

function kpi({ clave, texto, icono: ic, valor, nota, href, tono = '' }) {
  return h`<li class="kpi" data-testid="kpi-${clave}" ${tono ? h`data-tono="${tono}"` : ''} data-reveal="soft">
    <a class="kpi__link" href="${href}" data-link><span class="kpi__label">${icono(ic, 'i--sm')}${texto}</span></a>
    <span class="kpi__value" data-cuenta="${valor ?? 0}" aria-label="${valor === null ? 'Sin datos' : valor}">${valor === null ? '—' : formatearEntero(valor)}</span>
    <span class="kpi__note">${nota}</span>
  </li>`;
}

function distribucion(porFase) {
  const total = FASES.reduce((s, f) => s + (porFase[f] ?? 0), 0);
  if (total === 0) {
    return h`<p class="text-2">Cuando abras expedientes verás aquí cómo se reparten por fase.</p>`;
  }
  return h`<div class="dist" role="img" aria-label="Reparto de ${total} expedientes por fase">
      ${FASES.filter((f) => porFase[f] > 0).map((f) => h`<i style="flex: ${porFase[f]}; --seg: ${SEGMENTOS[f].color}"></i>`)}
    </div>
    <div class="dist-leyenda dist-leyenda--v2">
      ${FASES.map((f) => h`<a href="/app/expedientes?fase=${f}" data-link style="--seg: ${SEGMENTOS[f].color}"><i></i><span>${SEGMENTOS[f].texto}</span><b>${formatearEntero(porFase[f] ?? 0)}</b></a>`)}
    </div>`;
}

function partes(fecha) {
  const [, m, d] = fecha.split('-').map(Number);
  const mes = ['ene', 'feb', 'mar', 'abr', 'may', 'jun', 'jul', 'ago', 'sep', 'oct', 'nov', 'dic'][
    m - 1
  ];
  return { d, mes };
}

function plazoItem(ev) {
  const p = partes(ev.fecha);
  return h`<li><a href="/app/expedientes/${ev.expedienteId}" data-link data-vt-id="${ev.expedienteId}">
    <span class="fecha-chapa" data-vencido="${String(ev.vencido)}"><b>${p.d}</b><span>${p.mes}</span></span>
    <span class="lista-plazos__txt"><strong>${ev.clienteNombre}</strong><small><span class="mono">${ev.codigo}</span> · ${ev.detalle ?? 'Vencimiento'}</small></span>
    ${icono('chevron-right', 'i--sm')}
  </a></li>`;
}

function seccionPlazos(items, total) {
  return h`<section class="panel" aria-labelledby="h-plazos">
    <div class="panel__head"><h2 id="h-plazos">Próximos plazos</h2><a class="link-arrow" href="/app/agenda" data-link>Agenda ${icono('arrow-right', 'i--sm')}</a></div>
    ${
      items.length
        ? h`<ul class="lista-plazos">${items.map(plazoItem)}</ul>${total > items.length ? h`<p class="note">${icono('info', 'i--sm')}<span>Hay ${total - items.length} más en los próximos ${DIAS_PLAZO} días.</span></p>` : ''}`
        : h`<p class="text-2">No hay plazos en los próximos ${DIAS_PLAZO} días.</p>`
    }
  </section>`;
}

function filaActividad(n) {
  const info = infoAviso(n.tipo);
  const destino = urlDeAviso(n);
  const cuerpo = h`<span class="ico-chip ico-chip--sm" data-tone="${info.tono}">${icono(info.icono, 'i--sm')}</span><span class="actividad__txt"><strong>${n.titulo}</strong><small>${info.texto} · ${haceCuanto(n.creadaEn)}</small></span>`;
  return destino
    ? h`<li><a href="${destino}" data-link>${cuerpo}</a></li>`
    : h`<li><span class="actividad__fila">${cuerpo}</span></li>`;
}

function seccionActividad(items) {
  if (items.length === 0) return '';
  return h`<section class="panel" aria-labelledby="h-act">
    <div class="panel__head"><h2 id="h-act">Actividad reciente</h2><a class="link-arrow" href="/app/notificaciones" data-link>Ver todo ${icono('arrow-right', 'i--sm')}</a></div>
    <ul class="actividad">${items.map(filaActividad)}</ul>
  </section>`;
}

function tiles(mods) {
  const creables = mods.filter((m) => m.creable);
  if (creables.length === 0) return '';
  return h`<section class="view-section" aria-labelledby="h-tramites">
    <div class="view-section__head"><h2 id="h-tramites">Abrir un trámite</h2><span class="view-section__nota">Requisitos a validar contra la ficha oficial</span><a class="link-arrow" href="/app/catalogo" data-link>Ver el catálogo ${icono('arrow-right', 'i--sm')}</a></div>
    <div class="accesos-tramite">${creables.map(
      (
        m,
      ) => h`<a class="acceso-tramite spot" href="/app/expedientes/nuevo?modalidad=${m.codigo}" data-link data-reveal="soft" data-testid="modalidad-${m.codigo}">
        <span class="ico-chip">${icono(ICONOS_MODALIDAD[m.codigo] ?? 'doc')}</span>
        <span><strong>${m.nombre}</strong><small>${m.esResidencia === false ? 'No es residencia' : 'Residencia'}</small></span>
      </a>`,
    )}</div>
  </section>`;
}

/* ------------------------------ "Tu trabajo de hoy" ------------------------------ */

/**
 * Tareas accionables ordenadas por urgencia. Cada una: { tono, icono, titulo, meta, boton, href, chip? }.
 * @param {any} d datos de la cartera
 */
function tareasDeHoy(d) {
  const tareas = [];
  for (const e of d.vencidosLista) {
    tareas.push({
      tono: 'danger',
      icono: 'clock',
      titulo: `Plazo vencido: ${e.clienteNombre}`,
      meta: `${e.codigo} · ${e.modalidadNombre ?? e.modalidadCodigo}`,
      boton: 'Atender',
      href: `/app/expedientes/${e.id}`,
    });
  }
  for (const e of d.observados) {
    tareas.push({
      tono: 'danger',
      icono: 'alert',
      titulo: `Corregir observaciones: ${e.clienteNombre}`,
      meta: `${e.codigo} · el revisor pidió subsanar`,
      boton: 'Subsanar',
      href: `/app/expedientes/${e.id}?tab=revision`,
    });
  }
  for (const n of d.cuarentena) {
    tareas.push({
      tono: 'warning',
      icono: 'shield',
      titulo: n.titulo,
      meta: 'Archivo en cuarentena · reemplázalo por una copia válida',
      boton: 'Reemplazar',
      href: urlDeAviso(n) ?? '/app/documentos',
    });
  }
  for (const b of d.bandeja) {
    tareas.push({
      tono: 'info',
      icono: 'inbox',
      titulo: `Revisión esperando: ${b.clienteNombre}`,
      meta: `${b.codigo} · versión ${b.versionNumero}${b.documentosPendientes ? ` · ${contar(b.documentosPendientes, 'documento', 'documentos')} por decidir` : ''}`,
      boton: 'Revisar',
      href: `/app/expedientes/${b.expedienteId}?tab=revision`,
    });
  }
  for (const ev of d.agenda.items.filter((x) => !x.vencido)) {
    const p = partes(ev.fecha);
    tareas.push({
      tono: 'warning',
      icono: 'calendar',
      titulo: `Vence el ${p.d} ${p.mes}: ${ev.clienteNombre}`,
      meta: `${ev.codigo} · ${ev.detalle ?? 'Vencimiento'}`,
      boton: 'Preparar',
      href: `/app/expedientes/${ev.expedienteId}`,
    });
  }
  return tareas;
}

function filaTarea(t, i) {
  return h`<li data-reveal="soft" style="--i: ${Math.min(i, 6)}"><a class="tarea" data-tono="${t.tono}" href="${t.href}" data-link>
    <span class="ico-chip" data-tone="${t.tono}">${icono(t.icono, 'i--sm')}</span>
    <span class="tarea__txt"><strong>${t.titulo}</strong><small>${t.meta}</small></span>
    <span class="tarea__verbo" aria-hidden="true">${t.boton}${icono('arrow-right', 'i--sm')}</span>
  </a></li>`;
}

function seccionTrabajo(tareas) {
  const mostradas = tareas.slice(0, 8);
  return h`<section class="panel trabajo" aria-labelledby="h-trabajo" data-testid="trabajo-hoy">
    <div class="panel__head"><h2 id="h-trabajo">Tu trabajo de hoy</h2>${tareas.length ? h`<span class="count" title="Tareas pendientes">${tareas.length}</span>` : ''}</div>
    ${
      mostradas.length
        ? h`<ul class="tareas">${mostradas.map(filaTarea)}</ul>${tareas.length > mostradas.length ? h`<p class="note">${icono('info', 'i--sm')}<span>Hay ${tareas.length - mostradas.length} tareas más. <a class="link-arrow" href="/app/expedientes" data-link>Ver expedientes ${icono('arrow-right', 'i--sm')}</a></span></p>` : ''}`
        : h`<div class="trabajo__ok">${icono('check-circle', 'i--lg')}<div><strong>Todo al día</strong><p>No hay plazos vencidos, observaciones ni revisiones esperando.</p></div></div>`
    }
  </section>`;
}

/* ------------------------------ cartera ordinaria ------------------------------ */

async function datosCartera() {
  const hoy = hoyPanama();
  const revisor = nivel('REVISAR_APROBAR') !== 'N';
  const [tablero, vencidosLista, observados, agenda, mods, bandeja, avisos] = await Promise.all([
    // MET-01 (HU-130): un solo conteo de la cartera autorizada, calculado por el servidor.
    apiGet('/reportes/tablero'),
    apiGet('/expedientes/vencidos', { params: { size: 4 } }).catch(() => ({ items: [] })),
    apiGet('/expedientes', { params: { fase: 'REQUIERE_SUBSANACION', size: 4 } }).catch(() => ({
      items: [],
    })),
    apiGet('/agenda', { params: { desde: hoy, hasta: sumarDias(hoy, DIAS_PLAZO), size: 5 } }),
    modalidades().catch(() => []),
    revisor
      ? apiGet('/revision/bandeja', { params: { size: 4 } }).catch(() => ({ items: [] }))
      : Promise.resolve({ items: [] }),
    apiGet('/notificaciones', { params: { size: 20 } }).catch(() => ({ items: [] })),
  ]);
  const porFase = {
    BORRADOR: tablero.borradores,
    EN_REVISION_INTERNA: tablero.enRevision,
    REQUIERE_SUBSANACION: tablero.requierenSubsanacion,
    LISTO_PARA_PRESENTAR: tablero.listosParaPresentar,
  };
  return {
    porFase,
    total: FASES.reduce((s, f) => s + (porFase[f] ?? 0), 0),
    vencidos: tablero.vencidos,
    plazoCercano: tablero.plazoCercano,
    umbralDias: tablero.umbralDias,
    revisionesAsignadas: tablero.revisionesAsignadas,
    clientes: tablero.clientesActivos,
    vencidosLista: vencidosLista.items,
    observados: observados.items,
    agenda,
    mods,
    bandeja: bandeja.items,
    avisos: avisos.items,
    cuarentena: avisos.items.filter((n) => n.tipo === 'CUARENTENA' && !n.leida).slice(0, 3),
  };
}

function resumenCartera(d, tareas) {
  if (d.total === 0) return 'Aún no hay expedientes. Crea un cliente y abre el primero.';
  if (tareas.length === 0)
    return 'Sin pendientes urgentes. Buen momento para adelantar borradores.';
  const urgentes = d.vencidos + d.porFase.REQUIERE_SUBSANACION;
  if (urgentes > 0)
    return `Tienes ${contar(tareas.length, 'pendiente', 'pendientes')} hoy, ${urgentes} ${urgentes === 1 ? 'urgente' : 'urgentes'}.`;
  return `Tienes ${contar(tareas.length, 'pendiente', 'pendientes')} hoy.`;
}

function pintarCartera(cuerpo, d, raiz) {
  const tareas = tareasDeHoy(d);
  raiz.querySelector('[data-resumen]').textContent = resumenCartera(d, tareas);
  const kpis = [
    {
      clave: 'expedientes',
      texto: 'Expedientes',
      icono: 'folder',
      valor: d.total,
      nota: contar(d.clientes, 'cliente activo', 'clientes activos'),
      href: '/app/expedientes',
    },
    {
      clave: 'revision',
      texto: 'En revisión',
      icono: 'inbox',
      valor: d.porFase.EN_REVISION_INTERNA,
      nota: d.revisionesAsignadas
        ? contar(d.revisionesAsignadas, 'asignada a ti', 'asignadas a ti')
        : 'Esperando al revisor',
      href: '/app/expedientes?fase=EN_REVISION_INTERNA',
    },
    {
      clave: 'observados',
      texto: 'Subsanación',
      icono: 'alert',
      valor: d.porFase.REQUIERE_SUBSANACION,
      nota: 'Requieren correcciones',
      href: '/app/expedientes?fase=REQUIERE_SUBSANACION',
      tono: d.porFase.REQUIERE_SUBSANACION ? 'danger' : '',
    },
    {
      clave: 'vencidos',
      texto: 'Plazos vencidos',
      icono: 'clock',
      valor: d.vencidos,
      nota: d.plazoCercano
        ? `${d.plazoCercano} por vencer en ${d.umbralDias} días`
        : 'Ninguno próximo',
      href: '/app/agenda',
      tono: d.vencidos ? 'danger' : '',
    },
  ];
  montar(
    cuerpo,
    h`<div class="stack" style="--stack: 1.5rem">
      <div class="inicio-grid">
        <div class="stack" style="--stack: 1.5rem">
          ${seccionTrabajo(tareas)}
          <ul class="kpis kpis--franja" aria-label="Indicadores de la cartera">${kpis.map(kpi)}</ul>
          ${esAbogado() ? tiles(d.mods) : ''}
        </div>
        <div class="stack" style="--stack: 1.25rem">
          ${seccionPlazos(d.agenda.items, d.agenda.total)}
          <section class="panel" aria-labelledby="h-fases">
            <div class="panel__head"><h2 id="h-fases">Por fase</h2><span class="chip" data-tone="neutral"><span>${formatearEntero(d.total)} en total</span></span></div>
            ${distribucion(d.porFase)}
          </section>
          ${seccionActividad(d.avisos.slice(0, 5))}
        </div>
      </div>
    </div>`,
  );
}

/* ------------------------------ administracion ------------------------------ */

async function datosAdmin() {
  const [cartera, expedientes, clientesTotal] = await Promise.all([
    apiGet('/admin/cartera', { params: { estado: 'ACTIVO', size: 100 } }),
    apiGet('/admin/expedientes', { params: { size: 100 } }),
    totalDe('/admin/cartera', { estado: 'TODOS' }),
  ]);
  return { cartera, expedientes, clientesTotal };
}

function cargaPorAbogado(items) {
  const mapa = new Map();
  for (const c of items)
    mapa.set(c.titularNombre, (mapa.get(c.titularNombre) ?? 0) + (c.expedientesAbiertos ?? 0));
  const orden = [...mapa].sort((a, b) => b[1] - a[1]);
  const max = Math.max(1, ...orden.map((x) => x[1]));
  return h`<ul class="carga">${orden.map(([n, v]) => h`<li><span class="carga__n">${n}</span><span class="carga__v">${contar(v, 'abierto', 'abiertos')}</span><div class="progress" aria-hidden="true"><i style="--v: ${(v / max).toFixed(2)}"></i></div></li>`)}</ul>`;
}

function pintarAdmin(cuerpo, d, raiz) {
  const abiertos = d.cartera.items.reduce((s, c) => s + (c.expedientesAbiertos ?? 0), 0);
  raiz.querySelector('[data-resumen]').textContent =
    'Vista de administración: cartera minimizada, sin datos personales de los clientes.';
  const porFase = Object.fromEntries(
    FASES.map((f) => [f, d.expedientes.items.filter((x) => x.fase === f).length]),
  );
  const kpis = [
    {
      clave: 'clientes',
      texto: 'Clientes activos',
      icono: 'users',
      valor: d.cartera.total,
      nota: `${d.clientesTotal} en total`,
      href: '/app/clientes',
    },
    {
      clave: 'expedientes',
      texto: 'Expedientes',
      icono: 'folder',
      valor: d.expedientes.total,
      nota: 'En todo el bufete',
      href: '/app/expedientes',
    },
    {
      clave: 'abiertos',
      texto: 'Casos abiertos',
      icono: 'route',
      valor: abiertos,
      nota: 'Sin resolver ni cerrar',
      href: '/app/expedientes',
    },
  ];
  montar(
    cuerpo,
    h`<div class="stack" style="--stack: 1.5rem">
      <ul class="kpis kpis--3" aria-label="Indicadores del bufete">${kpis.map(kpi)}</ul>
      <div class="inicio-grid">
        <section class="panel" aria-labelledby="h-carga"><div class="panel__head"><h2 id="h-carga">Carga por abogado titular</h2></div>${d.cartera.items.length ? cargaPorAbogado(d.cartera.items) : h`<p class="text-2">Aún no hay clientes en la cartera.</p>`}</section>
        <div class="stack" style="--stack: 1.25rem">
          <section class="panel" aria-labelledby="h-fases"><div class="panel__head"><h2 id="h-fases">Por fase</h2></div>${distribucion(porFase)}
            ${d.expedientes.total > d.expedientes.items.length ? h`<p class="note">${icono('info', 'i--sm')}<span>Calculado sobre los primeros ${d.expedientes.items.length} de ${d.expedientes.total}.</span></p>` : ''}</section>
          <section class="panel" aria-labelledby="h-gest"><div class="panel__head"><h2 id="h-gest">Gestión del bufete</h2></div>
            <div class="atajos">
              <a class="atajo" href="/app/equipo" data-link><span class="ico-chip">${icono('users', 'i--sm')}</span><span>Equipo</span>${icono('chevron-right', 'i--sm')}</a>
              <a class="atajo" href="/app/bufete" data-link><span class="ico-chip">${icono('building', 'i--sm')}</span><span>Perfil del bufete</span>${icono('chevron-right', 'i--sm')}</a>
              <a class="atajo" href="/app/auditoria" data-link><span class="ico-chip">${icono('history', 'i--sm')}</span><span>Auditoría</span>${icono('chevron-right', 'i--sm')}</a>
            </div>
          </section>
        </div>
      </div>
    </div>`,
  );
}

function pintarSinCartera(cuerpo, raiz) {
  const auditor = tieneRol('AUDITOR');
  raiz.querySelector('[data-resumen]').textContent = auditor
    ? 'Tu rol consulta la auditoría y los indicadores del bufete.'
    : 'Usa el menú para acceder a las secciones de tu rol.';
  montar(
    cuerpo,
    h`<div class="panel" data-testid="inicio-sin-cartera">
      <div class="panel__head"><h2>${auditor ? 'Panel del auditor' : 'Tu rol no consulta la cartera'}</h2></div>
      <p class="text-2">${auditor ? 'No abres clientes ni expedientes; revisa la cadena de auditoría y el catálogo.' : 'Esta cuenta no tiene acceso a la cartera del bufete.'}</p>
      <div class="cluster">
        <a class="btn btn--secondary" href="/app/auditoria" data-link>${icono('history')}Auditoría</a>
        <a class="btn btn--secondary" href="/app/catalogo" data-link>${icono('layers')}Catálogo</a>
      </div>
    </div>`,
  );
}

/* ------------------------------ controlador ------------------------------ */

export function iniciar(raiz) {
  const cuerpo = raiz.querySelector('[data-cuerpo]');
  const cargar = crearCargador(cuerpo, {
    esqueleto: () => esqueletoLista(4),
    titulo: 'No pudimos cargar tu tablero',
  });
  let obtener;
  let pintar;
  if (veCartera()) [obtener, pintar] = [datosCartera, pintarCartera];
  else if (esAdministracion()) [obtener, pintar] = [datosAdmin, pintarAdmin];
  else {
    pintarSinCartera(cuerpo, raiz);
    return;
  }
  cargar(obtener, (d) => pintar(cuerpo, d, raiz));
}
