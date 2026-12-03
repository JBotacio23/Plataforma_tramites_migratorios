// P15 · Reportes (MET-02..09, HU-137 a 143): indicadores calculados por el servidor con los casos reales del bufete.
// Regla R-08: si la muestra no alcanza el mínimo se muestra "Sin datos suficientes"; nunca una cifra de ejemplo.
import { iniciarTabs } from '../../components/tabs.js';
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { toast } from '../../components/toast.js';
import { apiDescargar, apiGet, apiPost } from '../../core/api.js';
import { formatearEntero, formatearFecha, formatearFechaHora } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { nivel } from '../../core/sesion.js';
import { hoyPanama, sumarDias } from '../dominio.js';
import { cabeceraPagina, tablaDensa } from '../lista.js';
import { errorDeCarga, esqueletoLista, vacioIlustrado } from '../ui.js';

const TABS = [
  ['preparacion', 'Preparación', 'PREPARACION'],
  ['subsanaciones', 'Subsanaciones', 'SUBSANACIONES'],
  ['reutilizacion', 'Reutilización', 'REUTILIZACION'],
  ['entidades', 'Entidades', 'DISPONIBILIDAD'],
  ['comparacion', 'Línea base', 'COMPARACION'],
];

const RUTAS_API = {
  preparacion: '/reportes/preparacion',
  subsanaciones: '/reportes/subsanaciones',
  reutilizacion: '/reportes/reutilizacion',
  entidades: '/reportes/disponibilidad-entidades',
  comparacion: '/reportes/comparacion',
};

const minutos = (v) => {
  if (v === null || v === undefined) return '—';
  const n = Number(v);
  if (n < 60) return `${formatearEntero(Math.round(n))} min`;
  const horas = Math.floor(n / 60);
  return `${formatearEntero(horas)} h ${Math.round(n % 60)} min`;
};

const numero = (v) => (v === null || v === undefined ? '—' : formatearEntero(Number(v)));

function sinDatos(texto) {
  return h`<span class="chip chip--sm" data-tone="warning" data-testid="sin-datos">${icono('info', 'i--sm')}<span>Sin datos suficientes</span></span>
    <p class="text-2">${texto}</p>`;
}

function tarjeta({ clave, texto, valor, nota = '' }) {
  return h`<li class="kpi" data-testid="met-${clave}">
    <span class="kpi__label">${texto}</span>
    <span class="kpi__value">${valor}</span>
    ${nota ? h`<span class="kpi__note">${nota}</span>` : ''}
  </li>`;
}

function explicacion(texto) {
  return h`<p class="field__hint" data-explicacion>${icono('info', 'i--sm')} ${texto}</p>`;
}

/* ------------------------------ paneles ------------------------------ */

function panelPreparacion(p) {
  const exclusiones = p.excluidos.length
    ? tablaDensa({
        caption: 'Expedientes excluidos del cálculo',
        testid: 'tabla-exclusiones',
        columnas: [{ texto: 'Expediente' }, { texto: 'Motivo de exclusión' }],
        filas: p.excluidos.map(
          (e) =>
            h`<tr><td data-label="Expediente" class="mono">${e.codigo}</td><td data-label="Motivo">${e.motivo}</td></tr>`,
        ),
      })
    : h`<p class="text-2">Ningún expediente del periodo fue excluido.</p>`;
  return h`<div class="stack" style="--stack: 1.25rem; min-width: 0">
    ${
      p.suficiente
        ? h`<ul class="kpis kpis--franja" aria-label="Tiempo de preparación">
          ${tarjeta({ clave: 'mediana', texto: 'Mediana', valor: minutos(p.medianaMin), nota: `Apertura → remisión · ${p.muestra} expedientes` })}
          ${tarjeta({ clave: 'minimo', texto: 'Mínimo', valor: minutos(p.minimoMin) })}
          ${tarjeta({ clave: 'maximo', texto: 'Máximo', valor: minutos(p.maximoMin) })}
        </ul>`
        : sinDatos(
            `Hay ${p.muestra} expedientes medibles; se necesitan al menos ${p.muestraMinima}.`,
          )
    }
    ${p.expedientesDemo ? h`<span class="chip chip--sello" data-tone="warning"><span>DEMO · ${p.expedientesDemo} de demostración incluidos</span></span>` : ''}
    ${explicacion(p.explicacion)}
    <section class="panel" aria-labelledby="h-excl">
      <div class="panel__head"><h2 id="h-excl">Exclusiones</h2><span class="chip chip--sm" data-tone="neutral"><span>${p.excluidos.length}</span></span></div>
      ${exclusiones}
    </section>
  </div>`;
}

function panelSubsanaciones(s) {
  const filas = s.porRequisito.map(
    (r) =>
      h`<tr><td data-label="Requisito">${r.requisito}</td><td data-label="Casos" class="num">${numero(r.casosObservados)}</td><td data-label="Observaciones" class="num">${numero(r.observaciones)}</td></tr>`,
  );
  return h`<div class="stack" style="--stack: 1.25rem; min-width: 0">
    <ul class="kpis kpis--franja" aria-label="Subsanaciones">
      ${tarjeta({ clave: 'revisados', texto: 'Expedientes revisados', valor: numero(s.expedientesRevisados) })}
      ${tarjeta({ clave: 'casos', texto: 'Casos observados', valor: numero(s.casosObservados), nota: 'Expedientes distintos' })}
      ${tarjeta({ clave: 'observaciones', texto: 'Observaciones', valor: numero(s.observacionesTotales), nota: 'Un caso puede tener varias' })}
    </ul>
    ${explicacion(s.explicacion)}
    ${
      filas.length
        ? tablaDensa({
            caption: 'Subsanaciones por requisito',
            testid: 'tabla-subsanaciones',
            columnas: [
              { texto: 'Requisito' },
              { texto: 'Casos', clase: 'num' },
              { texto: 'Observaciones', clase: 'num' },
            ],
            filas,
          })
        : vacioIlustrado({
            icono: 'check-circle',
            titulo: 'Sin observaciones en el periodo',
            texto: 'Ningún revisor observó documentos ni expedientes en estas fechas.',
          })
    }
  </div>`;
}

function panelReutilizacion(r) {
  const filas = r.evidencias.map(
    (e) =>
      h`<tr><td data-label="Expediente" class="mono">${e.expediente}</td><td data-label="Requisito">${e.requisito}</td><td data-label="Fecha">${formatearFechaHora(e.fecha)}</td><td data-label="Documento" class="mono cell-muted" title="${e.documentoId}">${String(e.documentoId).slice(0, 8)}</td></tr>`,
  );
  return h`<div class="stack" style="--stack: 1.25rem; min-width: 0">
    <ul class="kpis kpis--franja" aria-label="Reutilización">
      ${tarjeta({ clave: 'evitadas', texto: 'Cargas evitadas', valor: numero(r.cargasEvitadas) })}
      ${tarjeta({ clave: 'nuevas', texto: 'Cargas nuevas', valor: numero(r.cargasNuevas) })}
    </ul>
    ${explicacion(r.explicacion)}
    ${
      filas.length
        ? tablaDensa({
            caption: 'Evidencias de reutilización',
            testid: 'tabla-reutilizacion',
            columnas: [
              { texto: 'Expediente' },
              { texto: 'Requisito' },
              { texto: 'Fecha' },
              { texto: 'Documento' },
            ],
            filas,
          })
        : vacioIlustrado({
            icono: 'copy',
            titulo: 'Sin reutilizaciones',
            texto: 'Aún no se vinculó un documento ya guardado del cliente en otro expediente.',
          })
    }
  </div>`;
}

function panelEntidades(d) {
  const filas = d.entidades.map(
    (e) => h`<tr data-entidad="${e.entidad}">
      <td data-label="Entidad"><span class="cell-main">${e.nombre}</span><span class="cell-sub mono">${e.entidad}</span></td>
      <td data-label="Consultas" class="num">${numero(e.consultas)}</td>
      <td data-label="Coincide" class="num">${numero(e.coincide)}</td>
      <td data-label="No coincide" class="num">${numero(e.noCoincide)}</td>
      <td data-label="Sin conexión" class="num">${numero(e.sinConexion)}</td>
      <td data-label="Desconocido" class="num">${numero(e.desconocido)}</td>
      <td data-label="Origen"><span class="chips">
        <span class="chip chip--sm" data-tone="success"><span>Reales ${numero(e.reales)}</span></span>
        <span class="chip chip--sm chip--sello" data-tone="warning"><span>SIMULADO ${numero(e.simuladas)}</span></span>
        <span class="chip chip--sm" data-tone="neutral"><span>Manual ${numero(e.manuales)}</span></span>
      </span></td>
    </tr>`,
  );
  return h`<div class="stack" style="--stack: 1.25rem; min-width: 0">
    ${explicacion(d.explicacion)}
    ${tablaDensa({
      caption: 'Disponibilidad por entidad',
      testid: 'tabla-entidades',
      columnas: [
        { texto: 'Entidad' },
        { texto: 'Consultas', clase: 'num' },
        { texto: 'Coincide', clase: 'num' },
        { texto: 'No coincide', clase: 'num' },
        { texto: 'Sin conexión', clase: 'num' },
        { texto: 'Desconocido', clase: 'num' },
        { texto: 'Origen' },
      ],
      filas,
    })}
  </div>`;
}

function bloqueLineaBase(lb) {
  if (!lb) return h`<p class="text-2">Aún no hay línea base registrada.</p>`;
  return h`<dl class="dialog__facts" data-testid="linea-base">
    <div><dt>Periodo</dt><dd>${formatearFecha(lb.periodo.desde)} → ${formatearFecha(lb.periodo.hasta)}</dd></div>
    <div><dt>Muestra</dt><dd>${numero(lb.muestra)} expedientes</dd></div>
    <div><dt>Mediana</dt><dd>${minutos(lb.tiempoMedianoMin)}</dd></div>
    <div><dt>Método</dt><dd>${lb.metodo}</dd></div>
    <div><dt>Registrada</dt><dd>${lb.registradaPor} · ${formatearFechaHora(lb.registradaEn)}</dd></div>
  </dl>`;
}

function panelComparacion(c, puedeRegistrar) {
  const variacion =
    c.variacionPorcentaje === null || c.variacionPorcentaje === undefined
      ? ''
      : ` (${Number(c.variacionPorcentaje) > 0 ? '+' : ''}${c.variacionPorcentaje} %)`;
  return h`<div class="stack" style="--stack: 1.25rem; min-width: 0">
    <div class="aviso" role="note" data-testid="aviso-snm"><div class="aviso__cab"><strong>${icono('info', 'i--sm')} Alcance de la comparación</strong></div><p>${c.aviso}</p></div>
    ${
      c.comparable
        ? h`<ul class="kpis kpis--franja" aria-label="Comparación">
          ${tarjeta({ clave: 'base', texto: 'Línea base', valor: minutos(c.lineaBase.tiempoMedianoMin) })}
          ${tarjeta({ clave: 'actual', texto: 'Periodo actual', valor: minutos(c.actual.medianaMin) })}
          ${tarjeta({ clave: 'diferencia', texto: 'Diferencia', valor: `${minutos(Math.abs(Number(c.diferenciaMin)))}${variacion}`, nota: Number(c.diferenciaMin) <= 0 ? 'Menos tiempo de preparación' : 'Más tiempo de preparación' })}
        </ul>`
        : sinDatos(
            'Se necesita una línea base con tiempo y muestra suficientes, y un periodo actual medible.',
          )
    }
    <section class="panel" aria-labelledby="h-lb">
      <div class="panel__head"><h2 id="h-lb">Línea base</h2>${puedeRegistrar ? h`<button class="btn btn--secondary btn--sm" type="button" data-linea-base>${icono('plus', 'i--sm')}Registrar línea base</button>` : ''}</div>
      ${bloqueLineaBase(c.lineaBase)}
    </section>
  </div>`;
}

/* ------------------------------ vista ------------------------------ */

export function render() {
  const hoy = hoyPanama();
  return h`<div class="view__inner">
    ${cabeceraPagina({
      eyebrow: 'Administración',
      titulo: 'Reportes',
      texto:
        'Indicadores con los casos reales del bufete. Si la muestra no alcanza, el portal lo dice.',
      acciones: h`<button class="btn btn--primary" type="button" data-exportar data-testid="exportar-informe">${icono('download')}Exportar informe</button>`,
    })}
    <form class="listbar" data-periodo novalidate>
      <div class="listbar__row">
        <span class="listbar__sel listbar__fechas">
          <label class="sr-only" for="r-desde">Desde</label><input class="input input--chico" id="r-desde" name="desde" type="date" value="${sumarDias(hoy, -89)}" max="${hoy}" />
          <span aria-hidden="true">→</span>
          <label class="sr-only" for="r-hasta">Hasta</label><input class="input input--chico" id="r-hasta" name="hasta" type="date" value="${hoy}" max="${hoy}" />
        </span>
        <span class="listbar__sel"><label class="sr-only" for="r-formato">Formato</label>
          <select class="input input--chico" id="r-formato" name="formato"><option value="CSV">CSV</option><option value="JSON">JSON</option></select>
        </span>
      </div>
    </form>
    <div class="tabs tabs--line" role="tablist" aria-label="Indicadores" data-tabs data-panel-compartido>
      ${TABS.map(([id, texto], i) => h`<button type="button" role="tab" id="tab-${id}" aria-controls="panel-reportes" aria-selected="${String(i === 0)}" ${i === 0 ? '' : h`tabindex="-1"`}>${texto}</button>`)}
    </div>
    <section id="panel-reportes" role="tabpanel" aria-labelledby="tab-preparacion" class="panel-datos" data-panel></section>
  </div>`;
}

export function iniciar(raiz) {
  const panel = raiz.querySelector('[data-panel]');
  const form = raiz.querySelector('[data-periodo]');
  const puedeRegistrar = nivel('REPORTES') === 'P';
  const estado = { tab: 'preparacion' };
  let carga = 0;

  const periodo = () => ({
    desde: form.elements.namedItem('desde').value,
    hasta: form.elements.namedItem('hasta').value,
  });

  function pintar(datos) {
    switch (estado.tab) {
      case 'subsanaciones':
        return panelSubsanaciones(datos);
      case 'reutilizacion':
        return panelReutilizacion(datos);
      case 'entidades':
        return panelEntidades(datos);
      case 'comparacion':
        return panelComparacion(datos, puedeRegistrar);
      default:
        return panelPreparacion(datos);
    }
  }

  async function cargar() {
    const mia = ++carga;
    montar(panel, esqueletoLista(4));
    try {
      const datos = await apiGet(RUTAS_API[estado.tab], { params: periodo() });
      if (mia !== carga) return;
      montar(panel, pintar(datos));
    } catch (e) {
      if (mia !== carga) return;
      montar(panel, errorDeCarga(e, 'No pudimos calcular el indicador'));
    }
  }

  async function exportar() {
    const tipo = TABS.find(([id]) => id === estado.tab)[2];
    const formato = form.elements.namedItem('formato').value;
    const q = new URLSearchParams({ tipo, formato, ...periodo() });
    try {
      await apiDescargar(
        `/reportes/exportar?${q}`,
        `informe-${tipo.toLowerCase()}.${formato.toLowerCase()}`,
      );
      toast({
        titulo: 'Informe exportado',
        texto: 'La exportación quedó registrada en la auditoría.',
        tono: 'success',
      });
    } catch (e) {
      manejarError(e, { titulo: 'No se pudo exportar el informe' });
    }
  }

  async function registrarLineaBase() {
    const ok = await abrirDialogo({
      titulo: 'Registrar línea base',
      descripcion:
        'Medición del tiempo de preparación antes de usar el portal. Indica cómo se midió.',
      confirmar: 'Registrar',
      cuerpo: h`<div class="grid-2">
          <div class="field"><label class="field__label" for="lb-desde">Desde</label><input class="input" id="lb-desde" name="desde" type="date" required data-validate="requerido" /></div>
          <div class="field"><label class="field__label" for="lb-hasta">Hasta</label><input class="input" id="lb-hasta" name="hasta" type="date" required data-validate="requerido" /></div>
          <div class="field"><label class="field__label" for="lb-muestra">Muestra (expedientes)</label><input class="input" id="lb-muestra" name="muestra" type="number" inputmode="numeric" min="0" required data-validate="requerido" /></div>
          <div class="field"><label class="field__label" for="lb-mediana">Mediana (minutos)</label><input class="input" id="lb-mediana" name="tiempoMedianoMin" type="number" inputmode="decimal" min="0" step="0.01" /><p class="field__hint">Déjalo vacío si no se midió.</p></div>
        </div>
        <div class="field"><label class="field__label" for="lb-metodo">Método de medición</label><textarea class="input" id="lb-metodo" name="metodo" rows="3" minlength="10" maxlength="2000" required data-validate="requerido"></textarea></div>
        <div class="field"><label class="field__label" for="lb-obs">Observaciones</label><textarea class="input" id="lb-obs" name="observaciones" rows="2" maxlength="2000"></textarea></div>`,
      alEnviar: (f) => {
        const v = (n) => f.elements.namedItem(n).value.trim();
        return apiPost('/reportes/linea-base', {
          desde: v('desde'),
          hasta: v('hasta'),
          muestra: Number(v('muestra')),
          tiempoMedianoMin: v('tiempoMedianoMin') === '' ? null : Number(v('tiempoMedianoMin')),
          metodo: v('metodo'),
          observaciones: v('observaciones') || null,
        });
      },
    });
    if (ok) {
      toast({ titulo: 'Línea base registrada', tono: 'success' });
      cargar();
    }
  }

  raiz.addEventListener('click', (e) => {
    const t = e.target instanceof Element ? e.target : null;
    if (!t) return;
    if (t.closest('[data-exportar]')) return void exportar();
    if (t.closest('[data-linea-base]')) return void registrarLineaBase();
    if (t.closest('[data-reintentar]')) cargar();
  });
  form.addEventListener('change', (e) => {
    if (e.target instanceof HTMLInputElement) cargar();
  });
  form.addEventListener('submit', (e) => e.preventDefault());

  const lista = raiz.querySelector('[data-tabs]');
  iniciarTabs(lista);
  lista.addEventListener('tm:tab', () => {
    const id = lista.querySelector('[aria-selected="true"]').id.replace('tab-', '');
    estado.tab = RUTAS_API[id] ? id : 'preparacion';
    panel.setAttribute('aria-labelledby', `tab-${estado.tab}`);
    cargar();
  });
  cargar();
}
