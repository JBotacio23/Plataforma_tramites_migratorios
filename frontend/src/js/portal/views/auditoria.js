// P20 · Auditoría: eventos filtrables y verificación de la cadena de hash (AUD-01..03).
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { apiGet } from '../../core/api.js';
import { formatearFechaHora } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import {
  barraHerramientas,
  cabeceraPagina,
  chipsConConteo,
  filaBarra,
  finBarra,
  selectorBarra,
  separadorBarra,
  tablaDensa,
} from '../lista.js';
import { errorDeCarga, esqueletoLista, paginador, vacioIlustrado } from '../ui.js';

const TAMANO = 20;

/** acción → [texto, tono, icono] */
const ACCIONES = {
  LOGIN_OK: ['Inicio de sesión', 'success', 'check-circle'],
  LOGIN_FALLIDO: ['Intento de ingreso fallido', 'warning', 'alert'],
  LOGIN_BLOQUEADO: ['Ingreso bloqueado', 'danger', 'lock'],
  LOGOUT: ['Cierre de sesión', 'neutral', 'log-out'],
  SESION_CERRADA: ['Sesión cerrada', 'neutral', 'log-out'],
  CLAVE_CAMBIADA: ['Clave cambiada', 'info', 'key'],
  RECUPERACION_SOLICITADA: ['Recuperación solicitada', 'info', 'mail'],
  RECUPERACION_ENLACE_GENERADO: ['Enlace de recuperación generado', 'info', 'link'],
  CLAVE_RESTABLECIDA: ['Clave restablecida', 'info', 'key'],
  ACCESO_DENEGADO: ['Acceso denegado', 'danger', 'x-circle'],
  MIEMBRO_CREADO: ['Integrante creado', 'violet', 'user'],
  MIEMBRO_DESACTIVADO: ['Integrante desactivado', 'warning', 'lock'],
  MIEMBRO_REACTIVADO: ['Integrante reactivado', 'success', 'refresh'],
  ROLES_CAMBIADOS: ['Roles cambiados', 'violet', 'key'],
  IDONEIDAD_ACTUALIZADA: ['Idoneidad actualizada', 'violet', 'scale'],
  INVITACION_CREADA: ['Invitación creada', 'info', 'mail'],
  INVITACION_REVOCADA: ['Invitación revocada', 'neutral', 'x-circle'],
  INVITACION_ACEPTADA: ['Invitación aceptada', 'success', 'check-circle'],
  BUFETE_CREADO: ['Bufete creado', 'violet', 'building'],
  BUFETE_ACTUALIZADO: ['Perfil del bufete actualizado', 'violet', 'building'],
};

const corto = (id) => (id ? String(id).slice(0, 8) : '—');
const textoAccion = (a) => ACCIONES[a]?.[0] ?? a.replaceAll('_', ' ').toLowerCase();

const AMBITOS = [
  ['todos', 'Todos los eventos'],
  ['permisos', 'Permisos y accesos'],
];
const OBJETOS = [
  ['MIEMBRO', 'Integrante'],
  ['INVITACION', 'Invitación'],
  ['BUFETE', 'Bufete'],
  ['SESION', 'Sesión'],
];

export function render() {
  return h`<div class="view__inner">
    ${cabeceraPagina({
      eyebrow: 'Administración',
      titulo: 'Auditoría',
      texto: 'Cada acción relevante queda encadenada por hash; verifica que nada se haya alterado.',
      acciones: h`<button class="btn btn--primary" type="button" data-verificar data-testid="verificar-cadena">${icono('link')}Verificar cadena</button>`,
    })}

    <div data-cadena aria-live="polite"></div>

    <form data-form-filtros novalidate>
      ${barraHerramientas(
        filaBarra(
          chipsConConteo({
            nombre: 'ambito',
            etiqueta: 'Tipo de eventos',
            opciones: AMBITOS,
            valor: 'todos',
          }),
          separadorBarra(),
          selectorBarra({
            id: 'f-accion',
            nombre: 'accion',
            etiqueta: 'Acción',
            vacio: 'Toda acción',
            opciones: Object.keys(ACCIONES).map((a) => [a, textoAccion(a)]),
          }),
          selectorBarra({
            id: 'f-objeto',
            nombre: 'objetoTipo',
            etiqueta: 'Tipo de objeto',
            vacio: 'Todo objeto',
            opciones: OBJETOS,
          }),
          finBarra(
            h`<button class="btn btn--ghost btn--sm" type="button" data-limpiar hidden>${icono('x', 'i--sm')}Limpiar<span class="count" data-n-filtros></span></button>`,
          ),
        ),
        filaBarra(
          h`<span class="listbar__sel"><label class="sr-only" for="f-actor">Actor (identificador)</label><input class="input input--chico" id="f-actor" name="actor" type="text" autocomplete="off" spellcheck="false" autocapitalize="none" placeholder="Actor (UUID)" /></span>`,
          h`<span class="listbar__sel listbar__fechas"><label class="sr-only" for="f-desde">Desde</label><input class="input input--chico" id="f-desde" name="desde" type="date" /><span aria-hidden="true">→</span><label class="sr-only" for="f-hasta">Hasta</label><input class="input input--chico" id="f-hasta" name="hasta" type="date" /></span>`,
        ),
      )}
    </form>

    <section data-lista aria-label="Eventos de auditoría" class="panel-datos"></section>
  </div>`;
}

function filaEvento(e) {
  const a = ACCIONES[e.accion] ?? [textoAccion(e.accion), 'neutral', 'history'];
  return h`<tr data-evento="${e.id}">
    <td data-label="Fecha" class="cell-fecha"><span class="cell-main">${formatearFechaHora(e.ocurridoEn)}</span><span class="cell-sub mono">N.º ${e.id}</span></td>
    <td data-label="Acción"><span class="chip chip--sm" data-tone="${a[1]}">${icono(a[2], 'i--sm')}<span>${a[0]}</span></span></td>
    <td data-label="Actor"><span class="cell-main">${(e.actorTipo ?? '').toLowerCase()}</span><span class="cell-sub mono" title="${e.actorId ?? ''}">${corto(e.actorId)}</span></td>
    <td data-label="Objeto"><span class="cell-main">${(e.objetoTipo ?? '—').toLowerCase()}</span><span class="cell-sub mono" title="${e.objetoId ?? ''}">${corto(e.objetoId)}</span></td>
    <td data-label="IP" class="mono cell-muted">${e.ip ?? '—'}</td>
    <td data-label="" class="cell-fin"><button class="btn-sq" type="button" data-detalle="${e.id}" aria-label="Ver detalle del evento ${e.id}" title="Ver detalle">${icono('eye', 'i--sm')}</button></td>
  </tr>`;
}

function tabla(pagina) {
  return tablaDensa({
    caption: 'Eventos de auditoría',
    testid: 'tabla-auditoria',
    columnas: [
      { texto: 'Fecha' },
      { texto: 'Acción' },
      { texto: 'Actor' },
      { texto: 'Objeto' },
      { texto: 'IP' },
      { texto: 'Detalle', oculto: true },
    ],
    filas: pagina.items.map(filaEvento),
    pie: paginador(pagina),
  });
}

function aPares(valor, prefijo = '') {
  if (valor === null || valor === undefined) return [];
  if (typeof valor !== 'object') return [[prefijo, String(valor)]];
  return Object.entries(valor).flatMap(([k, v]) => {
    const clave = prefijo ? `${prefijo} › ${k}` : k;
    if (Array.isArray(v)) return [[clave, v.join(', ') || '—']];
    return typeof v === 'object' && v !== null ? aPares(v, clave) : [[clave, String(v)]];
  });
}

export function iniciar(raiz) {
  const lista = raiz.querySelector('[data-lista]');
  const cadena = raiz.querySelector('[data-cadena]');
  const form = raiz.querySelector('[data-form-filtros]');
  const estado = { page: 0, ambito: 'todos', items: new Map() };
  let carga = 0;

  function parametros() {
    const v = (n) => form.elements.namedItem(n).value.trim();
    return {
      accion: v('accion'),
      objetoTipo: v('objetoTipo'),
      actor: v('actor'),
      desde: v('desde') ? `${v('desde')}T00:00:00-05:00` : '',
      hasta: v('hasta') ? `${v('hasta')}T23:59:59-05:00` : '',
    };
  }

  function contarFiltros() {
    const n = Object.values(parametros()).filter(Boolean).length;
    const limpiar = raiz.querySelector('[data-limpiar]');
    limpiar.hidden = n === 0;
    limpiar.querySelector('[data-n-filtros]').textContent = String(n);
  }

  async function cargar() {
    const mia = ++carga;
    montar(lista, esqueletoLista(6));
    try {
      const ruta = estado.ambito === 'permisos' ? '/auditoria/permisos' : '/auditoria';
      const params = { ...parametros(), page: estado.page, size: TAMANO };
      if (estado.ambito === 'permisos') {
        delete params.accion;
        delete params.objetoTipo;
        delete params.actor;
      }
      const pagina = await apiGet(ruta, { params });
      if (mia !== carga) return;
      estado.items = new Map(pagina.items.map((e) => [String(e.id), e]));
      if (pagina.items.length === 0) {
        montar(
          lista,
          vacioIlustrado({
            icono: 'history',
            titulo: 'Sin eventos con estos filtros',
            texto: 'Prueba con otro rango de fechas o quita algún filtro.',
            accion: { texto: 'Limpiar filtros', atributo: 'data-limpiar', icono: 'refresh' },
          }),
        );
        return;
      }
      montar(lista, tabla(pagina));
    } catch (e) {
      if (mia !== carga) return;
      montar(lista, errorDeCarga(e, 'No pudimos cargar la auditoría'));
    }
  }

  async function verificar() {
    const boton = raiz.querySelector('[data-verificar]');
    boton.setAttribute('aria-busy', 'true');
    try {
      const r = await apiGet('/auditoria/verificar-cadena');
      montar(
        cadena,
        r.valida
          ? h`<div class="chain-result" data-ok="true" role="status">
            <span class="orb">${icono('shield', 'i--lg')}</span>
            <div><strong>La cadena es íntegra</strong><span>Se comprobaron ${r.eventos} eventos y ninguno fue alterado ni eliminado.</span></div>
          </div>`
          : h`<div class="chain-result" data-ok="false" role="alert">
            <span class="orb">${icono('alert', 'i--lg')}</span>
            <div><strong>Se detectó una ruptura en la cadena</strong><span>Primera ruptura en el evento N.º ${r.primeraRuptura}. Revisa con el equipo de seguridad antes de continuar.</span></div>
          </div>`,
      );
    } catch (e) {
      montar(cadena, h``);
      manejarError(e, { titulo: 'No se pudo verificar la cadena' });
    } finally {
      boton.removeAttribute('aria-busy');
    }
  }

  function detalle(e) {
    const pares = aPares(e.detalle);
    abrirDialogo({
      titulo: textoAccion(e.accion),
      descripcion: formatearFechaHora(e.ocurridoEn),
      confirmar: null,
      cancelar: 'Cerrar',
      cuerpo: h`<dl class="dialog__facts">
        <div><dt>Evento</dt><dd>N.º ${e.id}</dd></div>
        <div><dt>Actor</dt><dd class="mono">${(e.actorTipo ?? '').toLowerCase()} · ${e.actorId ?? '—'}</dd></div>
        <div><dt>Objeto</dt><dd class="mono">${(e.objetoTipo ?? '—').toLowerCase()} · ${e.objetoId ?? '—'}</dd></div>
        <div><dt>IP</dt><dd class="mono">${e.ip ?? '—'}</dd></div>
        <div><dt>Correlación</dt><dd class="mono">${e.correlacion ?? '—'}</dd></div>
        ${pares.map(([k, v]) => h`<div><dt>${k}</dt><dd>${v}</dd></div>`)}
      </dl>`,
    });
  }

  const aplicar = () => {
    estado.page = 0;
    contarFiltros();
    cargar();
  };
  form.addEventListener('submit', (ev) => {
    ev.preventDefault();
    aplicar();
  });
  form.addEventListener('change', (ev) => {
    if (ev.target instanceof HTMLElement && ev.target.closest('.listbar__sel')) aplicar();
  });

  raiz.addEventListener('click', (ev) => {
    const t = ev.target instanceof Element ? ev.target : null;
    if (!t) return;
    if (t.closest('[data-verificar]')) return void verificar();
    if (t.closest('[data-reintentar]')) return void cargar();
    if (t.closest('[data-limpiar]')) {
      form.reset();
      estado.page = 0;
      contarFiltros();
      return void cargar();
    }
    const p = t.closest('[data-pag]');
    if (p) {
      estado.page += p.dataset.pag === 'next' ? 1 : -1;
      cargar();
      return;
    }
    const a = t.closest('[data-chips="ambito"] [data-valor]');
    if (a) {
      estado.ambito = a.dataset.valor;
      estado.page = 0;
      raiz
        .querySelectorAll('[data-chips="ambito"] [data-valor]')
        .forEach((b) => b.setAttribute('aria-pressed', String(b === a)));
      cargar();
      return;
    }
    const fila = t.closest('tr[data-evento]');
    if (fila) {
      const e = estado.items.get(fila.dataset.evento);
      if (e) detalle(e);
    }
  });

  cargar();
}
