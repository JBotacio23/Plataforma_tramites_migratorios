// P02 · Clientes: cartera paginada con busqueda por nombre o RUEX (CLI-02) y cartera administrativa (CLI-14).
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { toast } from '../../components/toast.js';
import { apiGet, apiPost } from '../../core/api.js';
import { contar } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { esAbogado, esAdministracion, sesion } from '../../core/sesion.js';
import { aOpciones, selectorPersonas } from '../datos.js';
import { textoNivel } from '../dominio.js';
import {
  barraHerramientas,
  cabeceraPagina,
  celdaPersona,
  chipMini,
  chipsConConteo,
  filaBarra,
  flechaFila,
  pintarConteos,
  tablaDensa,
} from '../lista.js';
import {
  campoBusqueda,
  crearCargador,
  esqueletoLista,
  marcarChips,
  paginador,
  retardar,
  selector,
  sincronizarUrl,
  vacioIlustrado,
} from '../ui.js';

const TAMANO = 20;
const ESTADOS = [
  ['ACTIVO', 'Activos'],
  ['ARCHIVADO', 'Archivados'],
  ['TODOS', 'Todos'],
];

const puedeCrear = () => esAbogado() || esAdministracion();

export function render({ consulta }) {
  const admin = esAdministracion();
  const estado = consulta.get('estado') ?? (admin ? 'TODOS' : 'ACTIVO');
  return h`<div class="view__inner">
    ${cabeceraPagina({
      eyebrow: admin ? 'Cartera del bufete' : 'Cartera',
      titulo: 'Clientes',
      texto: admin
        ? 'Vista administrativa, sin pasaporte, RUEX ni contacto: desde aquí reasignas al abogado titular.'
        : 'Solo ves a los clientes con los que tienes relación. El cliente no necesita cuenta.',
      acciones: puedeCrear()
        ? h`<a class="btn btn--primary" href="/app/clientes/nuevo" data-link data-testid="nuevo-cliente">${icono('user-plus')}Nuevo cliente</a>`
        : '',
    })}
    <div class="lista-v2">
      ${barraHerramientas(
        filaBarra(
          campoBusqueda({
            id: 'q-clientes',
            valor: consulta.get('q') ?? '',
            etiqueta: 'Buscar clientes',
            placeholder: admin
              ? 'Buscar por nombre o apellido'
              : 'Buscar por nombre, apellido o RUEX',
          }),
          chipsConConteo({
            nombre: 'estado',
            etiqueta: 'Filtrar por estado del cliente',
            opciones: ESTADOS,
            valor: estado,
          }),
        ),
      )}
      <div data-lista aria-live="polite"></div>
    </div>
  </div>`;
}

function parametrosDe(e, yo) {
  const q = e.q.trim();
  const esRuex = !e.admin && /^(?=.*\d)[A-Za-z0-9/-]{3,30}$/.test(q);
  return {
    q: esRuex ? '' : q,
    ruex: esRuex ? q : '',
    estado: e.estado,
    titularId: e.mios ? yo : '',
    page: e.page,
    size: TAMANO,
  };
}

/** Columnas iguales en toda la pagina (mismo titular, relacion o estado) no se repiten fila a fila. */
export function columnasUniformes(items) {
  const una = (f) => items.length > 1 && new Set(items.map(f)).size === 1;
  return {
    titular: una((c) => c.titularNombre),
    nivel: una((c) => c.nivel),
    estado: una((c) => c.estado),
  };
}

function filaCliente(c, oc = {}) {
  const href = `/app/clientes/${c.clienteId}`;
  return h`<tr data-href="${href}">
    <td data-label="Cliente">${celdaPersona({ nombre: c.nombreCompleto, sub: c.nacionalidad ?? 'Nacionalidad sin registrar', href, vtId: c.clienteId })}</td>
    <td data-label="RUEX" class="col-ruex">${c.ruex ? h`<span class="mono cell-codigo">${c.ruex}</span>` : h`<span class="cell-muted">Sin RUEX</span>`}</td>
    ${oc.titular ? '' : h`<td data-label="Titular">${c.titularNombre}</td>`}
    ${oc.nivel ? '' : h`<td data-label="Relación"><span class="chip chip--sm" data-tone="${c.nivel === 'TITULAR' ? 'violet' : 'info'}"><span>${textoNivel(c.nivel)}</span></span></td>`}
    ${oc.estado ? '' : h`<td data-label="Estado">${chipMini(c.estado)}</td>`}
    <td class="cell-fin">${flechaFila()}</td>
  </tr>`;
}

function filaAdmin(c) {
  return h`<tr>
    <td data-label="Cliente">${celdaPersona({ nombre: c.nombreCompleto, sub: `${contar(c.expedientes, 'expediente', 'expedientes')} · ${contar(c.expedientesAbiertos, 'abierto', 'abiertos')}` })}</td>
    <td data-label="Titular">${c.titularNombre}</td>
    <td data-label="Abiertos" class="cell-num">${c.expedientesAbiertos}</td>
    <td data-label="Estado">${chipMini(c.estado)}</td>
    <td data-label="Acciones" class="cell-fin"><button class="btn btn--secondary btn--sm" type="button" data-reasignar="${c.clienteId}" aria-label="Reasignar titular de ${c.nombreCompleto}">${icono('swap', 'i--sm')}Reasignar titular</button></td>
  </tr>`;
}

function tablaClientes(pagina, admin) {
  const oc = admin ? {} : columnasUniformes(pagina.items);
  return tablaDensa({
    caption: 'Clientes de la cartera',
    testid: 'tabla-clientes',
    columnas: admin
      ? [
          { texto: 'Cliente' },
          { texto: 'Titular' },
          { texto: 'Abiertos', clase: 'col-num' },
          { texto: 'Estado' },
          { texto: 'Acciones', oculto: true },
        ]
      : [
          { texto: 'Cliente' },
          { texto: 'RUEX' },
          ...(oc.titular ? [] : [{ texto: 'Titular' }]),
          ...(oc.nivel ? [] : [{ texto: 'Relación' }]),
          ...(oc.estado ? [] : [{ texto: 'Estado' }]),
          { texto: 'Abrir', oculto: true },
        ],
    filas: pagina.items.map((c) => (admin ? filaAdmin(c) : filaCliente(c, oc))),
    pie: pagina.total > TAMANO ? paginador(pagina) : '',
  });
}

function vacioClientes(e) {
  const filtrando = e.q.trim() || e.estado !== 'ACTIVO' || e.mios;
  if (filtrando) {
    return vacioIlustrado({
      icono: 'search',
      titulo: 'Sin clientes con estos criterios',
      texto: 'Revisa la ortografía (los acentos deben coincidir) o prueba con otro estado.',
      accion: { texto: 'Limpiar búsqueda', atributo: 'data-limpiar', icono: 'refresh' },
    });
  }
  return vacioIlustrado({
    icono: 'users',
    titulo: 'Tu cartera está vacía',
    texto:
      'Crea tu primer cliente para empezar a preparar expedientes. El cliente no necesita cuenta.',
    accion: puedeCrear()
      ? { texto: 'Nuevo cliente', href: '/app/clientes/nuevo', icono: 'user-plus' }
      : undefined,
  });
}

async function reasignarTitular(fila, alRecargar) {
  const personas = await selectorPersonas({ rol: 'ABOGADO', idoneos: true });
  const ok = await abrirDialogo({
    titulo: 'Reasignar abogado titular',
    descripcion: `${fila.nombreCompleto} pasa de ${fila.titularNombre} a otro abogado. Los responsables de sus expedientes no cambian.`,
    cuerpo: h`${selector({ id: 'rt-titular', nombre: 'titularId', etiqueta: 'Nuevo titular', opciones: aOpciones(personas.filter((p) => p.id !== fila.titularId)), vacio: 'Elige un abogado', requerido: true, ayuda: 'Solo abogados con idoneidad vigente.' })}
      <div class="field">
        <label class="field__label" for="rt-motivo">Motivo (obligatorio)</label>
        <textarea class="textarea" id="rt-motivo" name="motivo" rows="3" maxlength="500" data-validate="requerido" required placeholder="Queda en la auditoría"></textarea>
      </div>`,
    confirmar: 'Reasignar titular',
    alEnviar: (form) =>
      apiPost(`/clientes/${fila.clienteId}/titular`, {
        titularId: form.elements.namedItem('titularId').value,
        motivo: form.elements.namedItem('motivo').value.trim(),
        revision: fila.revision,
      }),
  });
  if (ok) {
    toast({ titulo: 'Titular reasignado', texto: fila.nombreCompleto, tono: 'success' });
    alRecargar();
  }
}

/** Contadores por estado (solo lectura; si fallan se ocultan). */
function actualizarConteos(k) {
  const { e, admin } = k;
  Promise.all(
    ESTADOS.map(([v]) =>
      apiGet(admin ? '/admin/cartera' : '/clientes', {
        params: { ...parametrosDe({ ...e, estado: v, page: 0 }, k.yo), size: 1 },
      }).then((p) => [v, p.total]),
    ),
  )
    .then((pares) => pintarConteos(k.chips, Object.fromEntries(pares)))
    .catch(() => pintarConteos(k.chips, {}));
}

function recargar(k) {
  const { e, admin } = k;
  return k.cargar(
    () => apiGet(admin ? '/admin/cartera' : '/clientes', { params: parametrosDe(e, k.yo) }),
    (pagina) => {
      sincronizarUrl({
        q: e.q.trim(),
        estado: e.estado === estadoPorDefecto(admin) ? '' : e.estado,
      });
      e.filas = new Map(pagina.items.map((c) => [c.clienteId, c]));
      montar(k.lista, pagina.items.length ? tablaClientes(pagina, admin) : vacioClientes(e));
      actualizarConteos(k);
    },
  );
}

const estadoPorDefecto = (admin) => (admin ? 'TODOS' : 'ACTIVO');

function limpiarBusqueda(k) {
  Object.assign(k.e, { q: '', estado: estadoPorDefecto(k.admin), page: 0 });
  k.entrada.value = '';
  marcarChips(k.chips, k.e.estado);
  recargar(k);
}

function alPulsarLista(k, ev) {
  const t = ev.target instanceof Element ? ev.target : null;
  if (!t) return;
  const pag = t.closest('[data-pag]');
  const reas = t.closest('[data-reasignar]');
  const fila = t.closest('tr[data-href]');
  if (pag) {
    k.e.page += pag.dataset.pag === 'next' ? 1 : -1;
    recargar(k);
  } else if (t.closest('[data-limpiar]')) {
    limpiarBusqueda(k);
  } else if (reas) {
    reasignarTitular(k.e.filas.get(reas.dataset.reasignar), () => recargar(k)).catch((err) =>
      manejarError(err),
    );
  } else if (fila && !t.closest('a, button')) {
    document.dispatchEvent(new CustomEvent('tm:ir', { detail: fila.dataset.href }));
  }
}

function alElegirEstado(k, ev) {
  const b = ev.target instanceof Element ? ev.target.closest('[data-valor]') : null;
  if (!b) return;
  k.e.estado = b.dataset.valor;
  k.e.page = 0;
  marcarChips(k.chips, k.e.estado);
  recargar(k);
}

export function iniciar(raiz, { consulta }) {
  const admin = esAdministracion();
  const lista = raiz.querySelector('[data-lista]');
  const k = {
    admin,
    yo: sesion()?.usuarioId,
    lista,
    entrada: raiz.querySelector('[data-buscar-vista]'),
    chips: raiz.querySelector('[data-chips="estado"]'),
    cargar: crearCargador(lista, {
      esqueleto: () => esqueletoLista(6),
      titulo: 'No pudimos cargar los clientes',
    }),
    e: {
      admin,
      q: consulta.get('q') ?? '',
      estado: consulta.get('estado') ?? estadoPorDefecto(admin),
      mios: false,
      page: 0,
      filas: new Map(),
    },
  };
  k.entrada.addEventListener(
    'input',
    retardar(() => {
      k.e.q = k.entrada.value;
      k.e.page = 0;
      recargar(k);
    }),
  );
  k.entrada.closest('form, .toolbar')?.addEventListener('submit', (ev) => ev.preventDefault());
  k.chips.addEventListener('click', (ev) => alElegirEstado(k, ev));
  lista.addEventListener('click', (ev) => alPulsarLista(k, ev));
  recargar(k);
}
