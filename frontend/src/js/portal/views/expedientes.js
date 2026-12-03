// P05 · Expedientes: tabla densa por defecto + tarjetas, filtros combinables (EXP-02) y vista administrativa para reasignar (EXP-04).
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { toast } from '../../components/toast.js';
import { apiGet, apiPost } from '../../core/api.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { esAbogado, esAdministracion } from '../../core/sesion.js';
import { aOpciones, selectorPersonas } from '../datos.js';
import { FASES, SEGUIMIENTOS, hoyPanama, sumarDias } from '../dominio.js';
import {
  barraHerramientas,
  cabeceraPagina,
  celdaPersona,
  chipMini,
  chipsConConteo,
  conmutadorVista,
  filaBarra,
  finBarra,
  flechaFila,
  interruptor,
  marcarVista,
  pintarConteos,
  selectorBarra,
  separadorBarra,
  tablaDensa,
  vencimientoMini,
} from '../lista.js';
import {
  abrirHojaFiltros,
  avatar,
  campoBusqueda,
  crearCargador,
  esqueletoLista,
  esqueletoTarjetas,
  marcarChips,
  paginador,
  retardar,
  selector,
  sincronizarUrl,
  tarjetaExpediente,
  vacioIlustrado,
} from '../ui.js';

const TAM_TABLA = 20;
const TAM_TARJETAS = 12;
const ORDEN = [
  ['CREADO', 'Más recientes'],
  ['VENCE', 'Vence antes'],
  ['CODIGO', 'Por código'],
];
const VENCE = [
  ['7', 'En 7 días'],
  ['30', 'En 30 días'],
  ['90', 'En 90 días'],
];

const textoFase = (f) =>
  ({
    BORRADOR: 'Borrador',
    EN_REVISION_INTERNA: 'En revisión',
    REQUIERE_SUBSANACION: 'Subsanación',
    LISTO_PARA_PRESENTAR: 'Listo',
  })[f];

const OPCIONES_FASE = [['', 'Todas'], ...FASES.map((f) => [f, textoFase(f)])];

const textoSeguimiento = (s) =>
  s
    .toLowerCase()
    .replaceAll('_', ' ')
    .replace(/^./, (x) => x.toUpperCase());

const esMovil = () => globalThis.matchMedia?.('(width < 640px)').matches ?? false;

function leerVista() {
  try {
    const guardada = globalThis.localStorage.getItem('tm:vista-expedientes');
    if (guardada === 'tarjetas' || guardada === 'tabla') return guardada;
    return esMovil() ? 'tarjetas' : 'tabla';
  } catch {
    return 'tabla';
  }
}

function guardarVista(v) {
  try {
    globalThis.localStorage.setItem('tm:vista-expedientes', v);
  } catch {
    /* sin almacenamiento: la vista no se recuerda */
  }
}

export function render({ consulta }) {
  const admin = esAdministracion();
  const e = estadoInicial(consulta);
  const vista = leerVista();
  return h`<div class="view__inner">
    ${cabeceraPagina({
      eyebrow: admin ? 'Administración de casos' : 'Cartera',
      titulo: 'Expedientes',
      texto: admin
        ? 'Vista minimizada, sin datos personales: úsala para reasignar el responsable de un caso.'
        : 'Preparación y seguimiento ante el SNM, por separado.',
      acciones: esAbogado()
        ? h`<a class="btn btn--primary" href="/app/expedientes/nuevo" data-link data-testid="nuevo-expediente">${icono('plus')}Nuevo expediente</a>`
        : '',
    })}
    <div class="lista-v2">
      ${barraHerramientas(
        filaBarra(
          admin
            ? ''
            : h`<button class="btn btn--secondary listbar__filtros" type="button" data-abrir-filtros aria-haspopup="dialog">${icono('filter', 'i--sm')}<span data-filtros-txt>Filtros</span></button>`,
          campoBusqueda({
            id: 'q-exp',
            valor: e.q,
            etiqueta: 'Buscar expedientes',
            placeholder: 'Buscar por código o cliente',
          }),
          admin
            ? ''
            : finBarra(
                selectorBarra({
                  id: 'f-orden',
                  nombre: 'sort',
                  etiqueta: 'Ordenar por',
                  opciones: ORDEN,
                  valor: e.sort,
                }),
                conmutadorVista({
                  etiqueta: 'Vista de la lista',
                  valor: vista,
                  opciones: [
                    ['tabla', 'Tabla', 'list'],
                    ['tarjetas', 'Tarjetas', 'grid'],
                  ],
                }),
              ),
        ),
        admin
          ? ''
          : h`<div class="listbar__extra" data-filtros-extra>${filaBarra(
              chipsConConteo({
                nombre: 'fase',
                etiqueta: 'Filtrar por fase',
                opciones: OPCIONES_FASE,
                valor: e.fase,
              }),
              separadorBarra(),
              h`<form class="listbar__row" data-filtros novalidate>
                ${selectorBarra({ id: 'f-seg', nombre: 'seguimiento', etiqueta: 'Seguimiento SNM', opciones: SEGUIMIENTOS.map((s) => [s, textoSeguimiento(s)]), valor: e.seguimiento, vacio: 'Seguimiento SNM' })}
                ${selectorBarra({ id: 'f-vence', nombre: 'vence', etiqueta: 'Vencimiento', opciones: VENCE, valor: e.vence, vacio: 'Cualquier plazo' })}
                ${interruptor({ nombre: 'soloMios', texto: 'Solo mis casos', marcado: e.soloMios })}
                <button class="btn btn--ghost btn--sm" type="button" data-limpiar hidden>${icono('x', 'i--sm')}Limpiar</button>
              </form>`,
            )}</div>`,
      )}
      <p class="resumen-lista" data-resumen role="status" aria-live="polite"></p>
      <div data-lista></div>
    </div>
  </div>`;
}

function estadoInicial(c) {
  return {
    q: c.get('q') ?? '',
    fase: c.get('fase') ?? '',
    seguimiento: c.get('seguimiento') ?? '',
    vence: c.get('vence') ?? '',
    sort: c.get('sort') ?? 'CREADO',
    soloMios: c.get('soloMios') === 'true',
    clienteId: c.get('clienteId') ?? '',
    page: 0,
  };
}

const tamano = (k) => (k.admin || k.vista === 'tabla' ? TAM_TABLA : TAM_TARJETAS);

function parametrosDe(k, sinFase = false) {
  const { e } = k;
  return {
    q: e.q.trim(),
    fase: sinFase ? '' : e.fase,
    seguimiento: e.seguimiento,
    venceHasta: e.vence ? sumarDias(hoyPanama(), Number(e.vence)) : '',
    soloMios: e.soloMios ? 'true' : '',
    clienteId: e.clienteId,
    sort: e.sort,
    page: sinFase ? 0 : e.page,
    size: sinFase ? 1 : tamano(k),
  };
}

const hayFiltros = (e) =>
  Boolean(e.q.trim() || e.fase || e.seguimiento || e.vence || e.soloMios || e.clienteId);

function vacioExpedientes(e) {
  if (hayFiltros(e)) {
    return vacioIlustrado({
      icono: 'filter',
      titulo: 'Ningún expediente coincide',
      texto: 'Prueba quitando algún filtro o buscando por el código completo.',
      accion: { texto: 'Limpiar filtros', atributo: 'data-limpiar', icono: 'refresh' },
    });
  }
  return vacioIlustrado({
    icono: 'folder',
    titulo: 'Todavía no hay expedientes',
    texto: 'Los expedientes se abren desde la ficha de un cliente, tras elegir la modalidad.',
    accion: { texto: 'Ir a clientes', href: '/app/clientes', icono: 'users' },
  });
}

/* ------------------------------ tabla ------------------------------ */

/**
 * Columnas que no aportan en esta pagina: el mismo responsable en todas las filas o ningun vencimiento.
 * Se ocultan en lugar de repetir el mismo valor en cada fila.
 */
export function columnasOcultas(items) {
  const responsables = new Set(items.map((x) => x.responsable?.id ?? x.responsable?.nombre ?? ''));
  return {
    resp: items.length > 1 && responsables.size === 1,
    vence: items.length > 0 && items.every((x) => !x.venceEn),
  };
}

function filaExpediente(x, oc = {}) {
  const enSeg = x.seguimiento && x.seguimiento !== 'NO_PRESENTADO';
  return h`<tr data-href="/app/expedientes/${x.id}" data-testid="exp-${x.codigo}">
    <td class="cell-codigo mono" data-label="Código"><a href="/app/expedientes/${x.id}" data-link data-vt-id="${x.id}" class="cell-codigo">${x.codigo}</a></td>
    <td data-label="Cliente y modalidad">${celdaPersona({ nombre: x.clienteNombre, sub: `${x.modalidadNombre ?? x.modalidadCodigo}${x.esResidencia === false ? ' · No es residencia' : ''}` })}</td>
    <td data-label="Fase">${chipMini(x.fase)}</td>
    ${enSeg ? h`<td data-label="Seguimiento SNM">${chipMini(x.seguimiento)}</td>` : h`<td data-label="Seguimiento SNM" data-vacio><span class="cell-muted">—</span></td>`}
    ${oc.resp ? '' : h`<td class="col-resp" data-label="Responsable"><span class="cell-persona" title="${x.responsable?.nombre ?? 'Sin responsable'}">${avatar(x.responsable?.nombre ?? '?')}<span><span class="cell-main cell-main--n">${x.responsable?.nombre ?? 'Sin responsable'}</span></span></span></td>`}
    ${oc.vence ? '' : h`<td data-label="Vence">${vencimientoMini(x.venceEn, x.vencido)}</td>`}
    <td class="cell-fin">${flechaFila()}</td>
  </tr>`;
}

function tablaExpedientes(pagina) {
  const oc = columnasOcultas(pagina.items);
  return tablaDensa({
    caption: 'Expedientes de la cartera',
    testid: 'tabla-expedientes',
    columnas: [
      { texto: 'Código' },
      { texto: 'Cliente y modalidad' },
      { texto: 'Fase' },
      { texto: 'Seguimiento SNM' },
      ...(oc.resp ? [] : [{ texto: 'Responsable', clase: 'col-resp' }]),
      ...(oc.vence ? [] : [{ texto: 'Vence' }]),
      { texto: 'Abrir', oculto: true },
    ],
    filas: pagina.items.map((x) => filaExpediente(x, oc)),
    pie: pagina.total > TAM_TABLA ? paginador(pagina) : '',
  });
}

/* ------------------------------ administracion ------------------------------ */

function filaAdmin(x) {
  return h`<tr>
    <td class="cell-codigo mono">${x.codigo}</td>
    <td>${celdaPersona({ nombre: x.clienteNombre, sub: x.modalidadCodigo })}</td>
    <td>${chipMini(x.fase)}</td>
    <td>${x.responsable?.nombre ?? '—'}</td>
    <td>${vencimientoMini(x.venceEn, x.vencido)}</td>
    <td class="cell-fin"><button class="btn btn--secondary btn--sm" type="button" data-reasignar="${x.id}" aria-label="Reasignar responsable de ${x.codigo}">${icono('swap', 'i--sm')}Reasignar</button></td>
  </tr>`;
}

function tablaAdmin(pagina) {
  return tablaDensa({
    caption: 'Expedientes del bufete',
    columnas: [
      { texto: 'Código' },
      { texto: 'Cliente y modalidad' },
      { texto: 'Fase' },
      { texto: 'Responsable' },
      { texto: 'Vence' },
      { texto: 'Acción', oculto: true },
    ],
    filas: pagina.items.map(filaAdmin),
    pie: pagina.total > TAM_TABLA ? paginador(pagina) : '',
  });
}

async function reasignarResponsable(x, alRecargar) {
  const personas = await selectorPersonas({ rol: 'ABOGADO', idoneos: true });
  const ok = await abrirDialogo({
    titulo: 'Reasignar responsable',
    descripcion: `${x.codigo} · ${x.clienteNombre}. Hoy lo lleva ${x.responsable?.nombre ?? 'nadie'}.`,
    cuerpo: h`${selector({ id: 'rr-resp', nombre: 'responsableId', etiqueta: 'Nuevo responsable', opciones: aOpciones(personas.filter((p) => p.id !== x.responsable?.id)), vacio: 'Elige un abogado', requerido: true })}
      <div class="field"><label class="field__label" for="rr-motivo">Motivo (obligatorio)</label>
      <textarea class="textarea" id="rr-motivo" name="motivo" rows="3" maxlength="500" data-validate="requerido" required placeholder="Queda en la auditoría"></textarea></div>`,
    confirmar: 'Reasignar',
    alEnviar: (form) =>
      apiPost(`/expedientes/${x.id}/responsable`, {
        responsableId: form.elements.namedItem('responsableId').value,
        motivo: form.elements.namedItem('motivo').value.trim(),
        revision: x.revision,
      }),
  });
  if (!ok) return;
  const anterior = x.responsable;
  toast({
    titulo: 'Responsable reasignado',
    texto: x.codigo,
    tono: 'success',
    // deshacer = otra reasignacion al anterior, con su propio motivo en la auditoria
    accion: anterior?.id
      ? {
          texto: 'Deshacer',
          alPulsar: () =>
            apiPost(`/expedientes/${x.id}/responsable`, {
              responsableId: anterior.id,
              motivo: 'Deshacer la reasignación anterior',
              revision: ok.revision ?? x.revision,
            })
              .then(() => {
                toast({ titulo: `Vuelve a ${anterior.nombre}`, texto: x.codigo, tono: 'info' });
                alRecargar();
              })
              .catch((e) => manejarError(e, { titulo: 'No se pudo deshacer' })),
        }
      : undefined,
  });
  alRecargar();
}

/* ------------------------------ controlador ------------------------------ */

function pintarLista(k, pagina) {
  if (pagina.items.length === 0) {
    montar(k.lista, vacioExpedientes(k.e));
    return;
  }
  if (k.admin) montar(k.lista, tablaAdmin(pagina));
  else if (k.vista === 'tabla') montar(k.lista, tablaExpedientes(pagina));
  else {
    montar(
      k.lista,
      h`<ul class="exp-grid">${pagina.items.map(tarjetaExpediente)}</ul>${pagina.total > TAM_TARJETAS ? paginador(pagina) : ''}`,
    );
  }
}

function leerFormulario(k) {
  const { form, e } = k;
  const v = (n) => form.elements.namedItem(n)?.value ?? '';
  e.seguimiento = v('seguimiento');
  e.vence = v('vence');
  e.soloMios = Boolean(form.elements.namedItem('soloMios')?.checked);
}

function volcarFormulario(k) {
  const { form, e } = k;
  if (!form) return;
  const poner = (n, valor) => {
    const campo = form.elements.namedItem(n);
    if (campo) campo.value = valor;
  };
  poner('seguimiento', e.seguimiento);
  poner('vence', e.vence);
  const mios = form.elements.namedItem('soloMios');
  if (mios) mios.checked = e.soloMios;
}

/** Contadores por fase respetando el resto de filtros (solo lectura; si fallan se ocultan). */
function actualizarConteos(k) {
  if (k.admin || !k.chips) return;
  const claves = OPCIONES_FASE.map(([v]) => v);
  Promise.all(
    claves.map((f) =>
      apiGet('/expedientes', { params: { ...parametrosDe(k, true), fase: f } }).then((p) => [
        f,
        p.total,
      ]),
    ),
  )
    .then((pares) => pintarConteos(k.chips, Object.fromEntries(pares)))
    .catch(() => pintarConteos(k.chips, {}));
}

/** «Filtros (n)» en movil: cuantos filtros de la hoja estan activos. */
export const filtrosActivos = (e) =>
  [e.fase, e.seguimiento, e.vence, e.soloMios].filter(Boolean).length;

function pintarBotonFiltros(k) {
  if (!k.botonFiltros) return;
  const n = filtrosActivos(k.e);
  k.botonFiltros.textContent = n ? `Filtros (${n})` : 'Filtros';
}

function recargar(k) {
  const { e } = k;
  pintarBotonFiltros(k);
  return k.cargar(
    () =>
      apiGet(k.admin ? '/admin/expedientes' : '/expedientes', {
        params: k.admin
          ? { q: e.q.trim(), page: e.page, size: TAM_TABLA, clienteId: e.clienteId }
          : parametrosDe(k),
      }),
    (pagina) => {
      sincronizarUrl({
        q: e.q.trim(),
        fase: e.fase,
        seguimiento: e.seguimiento,
        vence: e.vence,
        sort: e.sort === 'CREADO' ? '' : e.sort,
        soloMios: e.soloMios,
        clienteId: e.clienteId,
      });
      k.filas = new Map(pagina.items.map((x) => [x.id, x]));
      montar(
        k.resumen,
        h`<strong>${pagina.total}</strong> ${pagina.total === 1 ? 'expediente' : 'expedientes'}${hayFiltros(e) ? ' con estos filtros' : ''}`,
      );
      const limpiar = k.form?.querySelector('[data-limpiar]');
      if (limpiar) limpiar.hidden = !hayFiltros({ ...e, q: '', fase: '' });
      pintarLista(k, pagina);
      if (!k.admin) actualizarConteos(k);
    },
  );
}

function limpiarTodo(k) {
  Object.assign(k.e, {
    q: '',
    fase: '',
    seguimiento: '',
    vence: '',
    soloMios: false,
    clienteId: '',
    page: 0,
  });
  k.entrada.value = '';
  if (k.chips) marcarChips(k.chips, '');
  volcarFormulario(k);
  recargar(k);
}

function cambiarVista(k, vista) {
  if (vista === k.vista) return;
  k.vista = vista;
  guardarVista(vista);
  k.e.page = 0;
  marcarVista(k.raiz, vista);
  k.cargar = crearCargador(k.lista, {
    esqueleto: vista === 'tabla' ? () => esqueletoLista(6) : () => esqueletoTarjetas(6),
    titulo: 'No pudimos cargar los expedientes',
  });
  recargar(k);
}

function alPulsar(k, ev) {
  const t = ev.target instanceof Element ? ev.target : null;
  if (!t) return;
  const pag = t.closest('[data-pag]');
  const reas = t.closest('[data-reasignar]');
  const vista = t.closest('[data-vista-lista]');
  const fila = t.closest('tr[data-href]');
  if (pag) {
    k.e.page += pag.dataset.pag === 'next' ? 1 : -1;
    recargar(k);
  } else if (t.closest('[data-limpiar]')) limpiarTodo(k);
  else if (t.closest('[data-abrir-filtros]') && k.extra)
    abrirHojaFiltros(k.extra.parentElement, k.extra, 'Filtros');
  else if (vista) cambiarVista(k, vista.dataset.vistaLista);
  else if (reas) {
    reasignarResponsable(k.filas.get(reas.dataset.reasignar), () => recargar(k)).catch((err) =>
      manejarError(err),
    );
  } else if (fila && !t.closest('a, button')) {
    document.dispatchEvent(new CustomEvent('tm:ir', { detail: fila.dataset.href }));
  }
}

function alElegirFase(k, ev) {
  const b = ev.target instanceof Element ? ev.target.closest('[data-valor]') : null;
  if (!b) return;
  k.e.fase = b.dataset.valor;
  k.e.page = 0;
  marcarChips(k.chips, k.e.fase);
  recargar(k);
}

export function iniciar(raiz, { consulta }) {
  const admin = esAdministracion();
  const lista = raiz.querySelector('[data-lista]');
  const vista = admin ? 'tabla' : leerVista();
  const k = {
    raiz,
    admin,
    vista,
    lista,
    e: estadoInicial(consulta),
    filas: new Map(),
    resumen: raiz.querySelector('[data-resumen]'),
    entrada: raiz.querySelector('[data-buscar-vista]'),
    chips: raiz.querySelector('[data-chips="fase"]'),
    form: raiz.querySelector('[data-filtros]'),
    extra: raiz.querySelector('[data-filtros-extra]'),
    botonFiltros: raiz.querySelector('[data-filtros-txt]'),
    cargar: crearCargador(lista, {
      esqueleto: vista === 'tabla' ? () => esqueletoLista(6) : () => esqueletoTarjetas(6),
      titulo: 'No pudimos cargar los expedientes',
    }),
  };
  k.entrada.addEventListener(
    'input',
    retardar(() => {
      k.e.q = k.entrada.value;
      k.e.page = 0;
      recargar(k);
    }),
  );
  k.form?.addEventListener('change', () => {
    leerFormulario(k);
    k.e.page = 0;
    recargar(k);
  });
  raiz.querySelector('[name="sort"]')?.addEventListener('change', (ev) => {
    k.e.sort = ev.target.value || 'CREADO';
    k.e.page = 0;
    recargar(k);
  });
  k.chips?.addEventListener('click', (ev) => alElegirFase(k, ev));
  raiz.addEventListener('click', (ev) => alPulsar(k, ev));
  // dentro de la hoja de filtros (fuera de la vista) los clics no llegan a la raiz
  k.extra?.addEventListener('click', (ev) => {
    if (!raiz.contains(k.extra)) alPulsar(k, ev);
  });
  recargar(k);
}
