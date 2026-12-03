// P12 · Agenda: vencimientos de los casos en lista o calendario (EXP-11) y citas (EXP-08).
import { apiGet } from '../../core/api.js';
import { contar, formatearCita, formatearHoraPanama } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import {
  agruparPorFecha,
  hoyPanama,
  primerDiaDelMes,
  semanasDelMes,
  sumarDias,
  ultimoDiaDelMes,
} from '../dominio.js';
import {
  cabeceraPagina,
  chipMini,
  conmutadorVista,
  marcarVista,
  vencimientoMini,
} from '../lista.js';
import { crearCargador, esqueletoLista, vacioIlustrado } from '../ui.js';

const MESES = [
  'enero',
  'febrero',
  'marzo',
  'abril',
  'mayo',
  'junio',
  'julio',
  'agosto',
  'septiembre',
  'octubre',
  'noviembre',
  'diciembre',
];
const DIAS = ['L', 'M', 'X', 'J', 'V', 'S', 'D'];
const NOMBRE_DIA = ['lunes', 'martes', 'miércoles', 'jueves', 'viernes', 'sábado', 'domingo'];

export function render() {
  return h`<div class="view__inner">
    ${cabeceraPagina({
      eyebrow: 'Plazos y citas',
      titulo: 'Agenda',
      texto:
        'Citas del SNM (hora de Panamá) y vencimientos de tus casos. Un plazo de hoy aún no está vencido.',
      acciones: conmutadorVista({
        etiqueta: 'Tipo de vista',
        atributo: 'data-vista',
        valor: 'calendario',
        opciones: [
          ['calendario', 'Calendario', 'calendar'],
          ['lista', 'Lista', 'list'],
        ],
      }),
    })}
    <div class="ag" data-cuerpo data-modo="calendario">
      <div class="ag__main" data-main></div>
      <aside class="ag__side" data-citas aria-label="Próximas citas"></aside>
    </div>
  </div>`;
}

function partesFecha(fecha) {
  const [a, m, d] = fecha.split('-').map(Number);
  const dia = (new Date(Date.UTC(a, m - 1, d)).getUTCDay() + 6) % 7;
  return { dia: d, mes: MESES[m - 1], diaSemana: NOMBRE_DIA[dia] };
}

function etiquetaEvento(ev) {
  if (ev.tipo === 'CITA') {
    return h`<span class="chip chip--sm" data-tone="violet" title="Hora de Panamá">${icono('calendar', 'i--sm')}<span>Cita · ${formatearHoraPanama(ev.fechaHora)}</span></span>`;
  }
  return ev.vencido ? chipMini('VENCIDO') : vencimientoMini(ev.fecha, false);
}

function eventoHtml(ev) {
  const cita = ev.tipo === 'CITA';
  const p = partesFecha(ev.fecha);
  return h`<li><a class="ag-ev" data-tipo="${ev.tipo ?? 'VENCIMIENTO'}" href="/app/expedientes/${ev.expedienteId}${cita ? '?tab=seguimiento' : ''}" data-link data-vt-id="${ev.expedienteId}">
    <span class="ag-chapa" data-vencido="${String(ev.vencido)}"><b>${p.dia}</b><span>${p.mes.slice(0, 3)}</span></span>
    <span class="ag-ev__txt"><strong>${ev.clienteNombre}</strong><small><span class="mono">${ev.codigo}</span> · ${ev.detalle ?? (cita ? 'Cita ante el SNM' : 'Vencimiento')}</small></span>
    ${etiquetaEvento(ev)}
    ${icono('chevron-right', 'i--sm ag-ev__flecha')}
  </a></li>`;
}

function grupoHtml(fecha, items) {
  const p = partesFecha(fecha);
  return h`<section class="ag-grupo panel" data-reveal="soft" aria-label="${p.diaSemana} ${p.dia} de ${p.mes}">
    <p class="ag-grupo__fecha"><b>${p.dia}</b> de ${p.mes} <span>${p.diaSemana}</span><span class="count">${items.length}</span></p>
    <ul class="ag-lista">${items.map(eventoHtml)}</ul>
  </section>`;
}

function listaHtml(items) {
  if (items.length === 0) {
    return vacioIlustrado({
      icono: 'calendar',
      titulo: 'Nada en la agenda',
      texto: 'Cuando registres el plazo de un expediente o una cita, aparecerá aquí.',
      accion: { texto: 'Ver expedientes', href: '/app/expedientes', icono: 'folder' },
    });
  }
  const vencidos = items.filter((x) => x.vencido);
  const proximos = items.filter((x) => !x.vencido);
  const grupos = [...agruparPorFecha(proximos)];
  return h`<div class="ag-grupos">${
    vencidos.length
      ? h`<section class="ag-grupo ag-grupo--vencidos panel" aria-label="Vencidos"><p class="ag-grupo__fecha">${icono('alert', 'i--sm')} Vencidos <span class="count">${vencidos.length}</span></p><ul class="ag-lista">${vencidos.map(eventoHtml)}</ul></section>`
      : ''
  }${grupos.map(([f, xs]) => grupoHtml(f, xs))}</div>`;
}

/* ------------------------------ calendario ------------------------------ */

/** «Camila Restrepo Ortiz» → «Restrepo»: cabe en la celda y se distingue entre clientes. */
const apellido = (n = '') => n.trim().split(/s+/)[1] ?? n;

function celdaDia(dia, e, porFecha) {
  if (dia === null) return h`<span class="ag-dia" data-vacio="true"></span>`;
  const fecha = `${e.mes.slice(0, 7)}-${String(dia).padStart(2, '0')}`;
  const evs = porFecha.get(fecha) ?? [];
  const venc = evs.some((x) => x.vencido);
  return h`<button class="ag-dia" type="button" data-fecha="${fecha}" data-hoy="${String(fecha === hoyPanama())}" data-sel="${String(fecha === e.sel)}" aria-pressed="${String(fecha === e.sel)}" aria-label="${dia} de ${MESES[Number(fecha.slice(5, 7)) - 1]}${evs.length ? `, ${contar(evs.length, 'evento', 'eventos')}: ${evs.map((x) => x.clienteNombre).join(', ')}` : ''}">
    <span class="ag-dia__n">${dia}</span>
    ${evs.length ? h`<span class="ag-dia__ev" data-vencido="${String(venc)}">${evs.length}</span>` : ''}
    ${evs.length ? h`<span class="ag-dia__lineas" aria-hidden="true">${evs.slice(0, 2).map((x) => h`<span data-vencido="${String(Boolean(x.vencido))}">${apellido(x.clienteNombre)}</span>`)}${evs.length > 2 ? h`<span>+${evs.length - 2}</span>` : ''}</span>` : ''}
  </button>`;
}

function calendarioHtml(e, items) {
  const [anio, mes] = e.mes.split('-').map(Number);
  const porFecha = agruparPorFecha(items);
  const semanas = semanasDelMes(anio, mes - 1);
  return h`<section class="ag-cal panel" aria-label="Calendario de ${MESES[mes - 1]} ${anio}">
    <div class="ag-cal__head">
      <h2>${MESES[mes - 1]} <span>${anio}</span></h2>
      <span class="cluster" style="--gap: 0.35rem">
        <button class="btn-sq ag-nav" type="button" data-mes="-1" aria-label="Mes anterior">${icono('chevron-left')}</button>
        <button class="btn btn--ghost btn--sm" type="button" data-mes-hoy>Hoy</button>
        <button class="btn-sq ag-nav" type="button" data-mes="1" aria-label="Mes siguiente">${icono('chevron-right')}</button>
      </span>
    </div>
    <div class="ag-cal__grid" role="group" aria-label="Días del mes">
      ${DIAS.map((d, i) => h`<span class="ag-dow" aria-label="${NOMBRE_DIA[i]}">${d}</span>`)}
      ${semanas.flat().map((d) => celdaDia(d, e, porFecha))}
    </div>
  </section>`;
}

function detalleDia(e, items) {
  const delDia = items.filter((x) => x.fecha === e.sel);
  const p = partesFecha(e.sel);
  return h`<section class="ag-grupo panel" aria-live="polite" aria-label="Eventos del día">
    <p class="ag-grupo__fecha"><b>${p.dia}</b> de ${p.mes} <span>${p.diaSemana}</span><span class="count">${delDia.length}</span></p>
    ${delDia.length ? h`<ul class="ag-lista">${delDia.map(eventoHtml)}</ul>` : h`<p class="ag-vacio">Sin eventos este día.</p>`}
  </section>`;
}

/* ------------------------------ citas ------------------------------ */

function citasHtml(c) {
  if (c.total === 0) {
    return h`<section class="panel ag-citas">
      <div class="panel__head"><h2>Próximas citas</h2></div>
      <p class="ag-vacio">${icono('info', 'i--sm')}<span>No hay citas futuras. Se anotan en la pestaña Seguimiento SNM de cada expediente.</span></p>
    </section>`;
  }
  return h`<section class="panel ag-citas">
    <div class="panel__head"><h2>Próximas citas</h2><span class="count">${c.total}</span></div>
    <ul class="ag-citas__lista">${c.items.map(
      (
        x,
      ) => h`<li><a class="ag-cita" href="/app/expedientes/${x.expedienteId}?tab=seguimiento" data-link>
        <span class="ag-cita__hora">${formatearHoraPanama(x.fechaHora)}</span>
        <span class="ag-cita__txt"><strong>${x.clienteNombre}</strong><small>${formatearCita(x.fechaHora)} · <span class="mono">${x.codigo}</span></small></span>
      </a></li>`,
    )}</ul>
    <p class="ag-citas__pie">Hora de Panamá</p>
  </section>`;
}

/* ------------------------------ controlador ------------------------------ */

function proximoDia(e, items) {
  const hoy = hoyPanama();
  const futuro = items.find((x) => x.fecha >= hoy && x.fecha.startsWith(e.mes));
  return (futuro ?? items[0])?.fecha ?? `${e.mes}-01`;
}

function rangoMes(mes) {
  const [a, m] = mes.split('-').map(Number);
  return { desde: primerDiaDelMes(a, m - 1), hasta: ultimoDiaDelMes(a, m - 1) };
}

export function iniciar(raiz) {
  const cuerpo = raiz.querySelector('[data-cuerpo]');
  const main = raiz.querySelector('[data-main]');
  const hoy = hoyPanama();
  const e = {
    vista: globalThis.matchMedia('(width >= 1024px)').matches ? 'calendario' : 'lista',
    mes: hoy.slice(0, 7),
    sel: hoy,
  };
  const cargar = crearCargador(main, {
    esqueleto: () => esqueletoLista(4),
    titulo: 'No pudimos cargar la agenda',
  });

  const pedir = () => {
    if (e.vista === 'lista') {
      return apiGet('/agenda', {
        params: { desde: sumarDias(hoy, -90), hasta: sumarDias(hoy, 180), size: 100 },
      });
    }
    return apiGet('/agenda', { params: { ...rangoMes(e.mes), size: 100 } });
  };

  const pintar = (pagina) => {
    cuerpo.dataset.modo = e.vista;
    marcarVista(raiz, e.vista, 'data-vista');
    if (e.vista === 'lista') {
      montar(main, listaHtml(pagina.items));
      return;
    }
    if (!e.elegido) e.sel = proximoDia(e, pagina.items);
    montar(main, h`${calendarioHtml(e, pagina.items)}${detalleDia(e, pagina.items)}`);
    e.items = pagina.items;
  };

  const recargar = () => cargar(pedir, pintar);

  raiz.addEventListener('click', (ev) => {
    const t = ev.target instanceof Element ? ev.target : null;
    const vista = t?.closest('[data-vista]');
    const mes = t?.closest('[data-mes]');
    const dia = t?.closest('[data-fecha]');
    if (vista) {
      e.vista = vista.dataset.vista;
      recargar();
    } else if (t?.closest('[data-mes-hoy]')) {
      e.mes = hoy.slice(0, 7);
      e.sel = hoy;
      e.elegido = true;
      recargar();
    } else if (mes) {
      const [a, m] = e.mes.split('-').map(Number);
      const d = new Date(Date.UTC(a, m - 1 + Number(mes.dataset.mes), 1));
      e.mes = d.toISOString().slice(0, 7);
      e.elegido = false;
      recargar();
    } else if (dia) {
      e.sel = dia.dataset.fecha;
      e.elegido = true;
      pintar({ items: e.items });
    }
  });

  apiGet('/agenda/citas', { params: { size: 6 } })
    .then((c) => {
      const zona = raiz.querySelector('[data-citas]');
      if (zona) montar(zona, citasHtml(c));
    })
    .catch(() => {});
  recargar();
}
