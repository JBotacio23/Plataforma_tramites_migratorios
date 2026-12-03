// Nuevo expediente (EXP-01): modalidad del catalogo -> cliente -> confirmar. El expediente nace como borrador.
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { toast } from '../../components/toast.js';
import { apiGet, apiPost } from '../../core/api.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { esAbogado } from '../../core/sesion.js';
import { modalidades } from '../datos.js';
import { cabeceraPagina } from '../lista.js';
import {
  avatar,
  avisoValidar,
  crearCargador,
  errorDeCarga,
  esqueletoLista,
  retardar,
  vacioIlustrado,
} from '../ui.js';
import { ICONOS_MODALIDAD } from './catalogo.js';

export function render() {
  if (!esAbogado()) {
    return h`<div class="view__inner">
      ${cabeceraPagina({ eyebrow: 'Expedientes', titulo: 'Nuevo expediente' })}
      ${vacioIlustrado({ icono: 'lock', titulo: 'Solo el abogado titular abre expedientes', texto: 'Pide al abogado titular del cliente que lo abra. Podrás trabajarlo si te asigna o te delega el caso.', accion: { texto: 'Volver a expedientes', href: '/app/expedientes', icono: 'folder' } })}
    </div>`;
  }
  return h`<div class="view__inner view__inner--flujo">
    ${cabeceraPagina({
      eyebrow: 'Nuevo expediente',
      titulo: 'Abrir un expediente',
      texto: 'Elige la modalidad y el cliente. No se crea nada hasta que confirmes.',
    })}
    <div class="flujo">
      <div class="flujo__main">
        <ol class="pasos" aria-label="Pasos para abrir el expediente" data-pasos>
          <li aria-current="step" data-paso="0"><i>1</i><span>Modalidad</span></li>
          <li data-paso="1"><i>2</i><span>Cliente</span></li>
          <li data-paso="2"><i>3</i><span>Confirmar</span></li>
        </ol>
        <section class="fsec fsec--sin-n" aria-labelledby="h-mod">
          <header class="fsec__head"><span class="fsec__n" aria-hidden="true">1</span><div><h2 id="h-mod">Modalidad</h2><p>El trámite que vas a preparar. Fija la versión del formulario. Los requisitos están a validar contra la ficha oficial del SNM.</p></div></header>
          <div class="fsec__body" data-modalidades></div>
        </section>
        <section class="fsec fsec--sin-n" aria-labelledby="h-cli" data-seccion-cliente data-bloqueada="true">
          <header class="fsec__head"><span class="fsec__n" aria-hidden="true">2</span><div><h2 id="h-cli">Cliente</h2><p>Entre los clientes donde eres titular.</p></div></header>
          <div class="fsec__body" data-cliente></div>
        </section>
      </div>
      <aside class="flujo__side" aria-label="Resumen del expediente">
        <section class="panel surface-3 flujo__guia" data-confirmar></section>
      </aside>
    </div>
  </div>`;
}

function tarjetaModalidad(m, elegida) {
  const bloqueada = !m.creable;
  return h`<button class="mod-card spot" type="button" data-modalidad="${m.id}" aria-pressed="${String(elegida === m.id)}" ${bloqueada ? h`disabled` : ''} data-testid="mod-${m.codigo}">
    <span class="mod-card__check" aria-hidden="true">${icono('check', 'i--sm')}</span>
    <span class="mod-card__top"><span class="ico-chip">${icono(ICONOS_MODALIDAD[m.codigo] ?? 'doc')}</span>
      <span class="mod-card__tags">${(m.insignias ?? []).filter((i) => i !== 'A_VALIDAR').map((i) => chipEstadoSeguro(i))}</span></span>
    <strong>${m.nombre}</strong>
    <p>${bloqueada ? 'Ampliación: se muestra, pero todavía no se puede abrir.' : m.descripcion}</p>
    ${m.esResidencia === false ? h`<span class="chip chip--sm" data-tone="neutral"><span>No es residencia</span></span>` : ''}
  </button>`;
}

function filaCliente(c, elegido) {
  return h`<button class="cliente-opcion" type="button" data-cliente="${c.clienteId}" aria-pressed="${String(elegido === c.clienteId)}">
    ${avatar(c.nombreCompleto)}
    <span class="persona-linea"><span><strong>${c.nombreCompleto}</strong><small>${c.nacionalidad ?? ''}${c.ruex ? ` · ${c.ruex}` : ''}</small></span></span>
    <span class="cliente-opcion__check" aria-hidden="true">${icono('check', 'i--sm')}</span>
  </button>`;
}

function marcarPaso(raiz, paso) {
  raiz.querySelectorAll('[data-pasos] li').forEach((li, i) => {
    li.removeAttribute('aria-current');
    li.dataset.done = String(i < paso);
    if (i === paso) li.setAttribute('aria-current', 'step');
  });
}

/** Panel lateral: resume lo elegido y habilita "Abrir expediente" solo con modalidad y cliente. */
function pintarResumen(k) {
  const { mod, cliente } = k;
  const listo = Boolean(mod && cliente);
  const fila = (etiqueta, valor, vacio) =>
    h`<div class="flujo__fila" data-vacio="${String(!valor)}"><dt>${etiqueta}</dt><dd>${valor ?? vacio}</dd></div>`;
  montar(
    k.zonaConf,
    h`<span class="eyebrow">Resumen</span>
    <dl class="flujo__resumen">
      ${fila('Modalidad', mod?.nombre, 'Sin elegir')}
      ${fila('Cliente', cliente?.nombreCompleto, 'Sin elegir')}
      ${fila('Responsable', 'Tú (titular del cliente)', '')}
      ${fila('Versión del formulario', mod ? `N.º ${mod.versionPublicadaNumero ?? '—'} (queda fijada)` : null, '—')}
    </dl>
    ${mod?.aValidar ? avisoValidar('Los requisitos de esta modalidad están «A validar»: valídalos contra la ficha oficial vigente del SNM antes de presentar.') : ''}
    <button class="btn btn--primary" type="button" data-crear data-testid="crear-expediente-confirmar" ${listo ? '' : h`disabled`}>${icono('check')}Abrir expediente</button>
    <p class="flujo__nota">${listo ? 'Nace como borrador. Podrás completarlo después.' : 'Elige modalidad y cliente para continuar.'}</p>`,
  );
  marcarPaso(k.raiz, listo ? 2 : mod ? 1 : 0);
}

function pintarMods(k) {
  montar(
    k.zonaMod,
    h`<div class="mod-grid">${k.mods.map((m) => tarjetaModalidad(m, k.mod?.id))}</div>`,
  );
}

function opcionesClientes(k) {
  const propios = k.clientes.filter((c) => c.nivel === 'TITULAR');
  if (propios.length) return h`${propios.map((c) => filaCliente(c, k.cliente?.clienteId))}`;
  return h`<p class="note">${icono('info', 'i--sm')}<span>No hay clientes titulares con ese criterio. <a class="link-arrow" href="/app/clientes/nuevo" data-link>Crear cliente ${icono('arrow-right', 'i--sm')}</a></span></p>`;
}

function pintarClientes(k) {
  montar(
    k.zonaCli,
    h`<div class="field field--search"><label class="sr-only" for="q-nuevo">Buscar cliente</label><div class="input-icon">${icono('search')}<input class="input" id="q-nuevo" type="search" autocomplete="off" placeholder="Busca entre tus clientes por nombre o apellido" data-buscar-vista /></div></div>
    <div class="busca-lista" data-lista-clientes>${opcionesClientes(k)}</div>`,
  );
  const q = k.zonaCli.querySelector('#q-nuevo');
  q.addEventListener(
    'input',
    retardar(() => buscarClientes(k, q.value)),
  );
}

async function buscarClientes(k, q = '') {
  try {
    k.clientes = (
      await apiGet('/clientes', { params: { q: q.trim(), estado: 'ACTIVO', size: 8 } })
    ).items;
    const lista = k.zonaCli.querySelector('[data-lista-clientes]');
    if (lista) montar(lista, opcionesClientes(k));
    else pintarClientes(k);
  } catch (e) {
    montar(k.zonaCli, errorDeCarga(e, 'No pudimos buscar clientes'));
  }
}

function pasoCliente(k) {
  k.secCli.dataset.bloqueada = 'false';
  if (!k.zonaCli.firstElementChild) {
    if (k.cliente) pintarClientes(k);
    else buscarClientes(k);
  }
}

function elegirModalidad(k, ev) {
  const b = ev.target instanceof Element ? ev.target.closest('[data-modalidad]') : null;
  if (!b) return;
  k.mod = k.mods.find((m) => String(m.id) === b.dataset.modalidad);
  pintarMods(k);
  pasoCliente(k);
  pintarResumen(k);
}

function elegirCliente(k, ev) {
  const b = ev.target instanceof Element ? ev.target.closest('[data-cliente]') : null;
  if (!b) return;
  k.cliente = k.clientes.find((c) => c.clienteId === b.dataset.cliente);
  k.zonaCli
    .querySelectorAll('[data-cliente]')
    .forEach((x) => x.setAttribute('aria-pressed', String(x === b)));
  pintarResumen(k);
}

async function crearExpediente(k, ev) {
  const b = ev.target instanceof Element ? ev.target.closest('[data-crear]') : null;
  if (!b) return;
  b.setAttribute('aria-busy', 'true');
  try {
    const x = await apiPost('/expedientes', {
      clienteId: k.cliente.clienteId,
      modalidadId: k.mod.id,
    });
    toast({ titulo: 'Expediente abierto', texto: x.codigo, tono: 'success' });
    document.dispatchEvent(new CustomEvent('tm:ir', { detail: `/app/expedientes/${x.id}` }));
  } catch (e) {
    manejarError(e);
    b.removeAttribute('aria-busy');
  }
}

/** Cliente pedido por la URL (?cliente=): se precarga si es accesible. */
async function precargarCliente(k, id) {
  if (!id) return;
  try {
    k.cliente = { ...(await apiGet(`/clientes/${id}`)) };
    k.clientes = [k.cliente];
  } catch {
    k.cliente = null;
  }
}

async function alCargarCatalogo(k, lista, consulta) {
  k.mods = lista;
  const pedida = consulta.get('modalidad');
  k.mod = lista.find((m) => m.creable && (m.codigo === pedida || String(m.id) === pedida)) ?? null;
  pintarMods(k);
  await precargarCliente(k, consulta.get('cliente'));
  if (k.mod || k.cliente) pasoCliente(k);
  if (k.cliente) pintarClientes(k);
  pintarResumen(k);
}

export function iniciar(raiz, ctx) {
  if (!esAbogado()) return;
  const k = {
    raiz,
    zonaMod: raiz.querySelector('[data-modalidades]'),
    zonaCli: raiz.querySelector('[data-cliente]'),
    zonaConf: raiz.querySelector('[data-confirmar]'),
    secCli: raiz.querySelector('[data-seccion-cliente]'),
    mods: [],
    mod: null,
    cliente: null,
    clientes: [],
  };
  pintarResumen(k);
  k.zonaMod.addEventListener('click', (ev) => elegirModalidad(k, ev));
  k.zonaCli.addEventListener('click', (ev) => elegirCliente(k, ev));
  k.zonaConf.addEventListener('click', (ev) => crearExpediente(k, ev));
  const cargar = crearCargador(k.zonaMod, {
    esqueleto: () => esqueletoLista(3),
    titulo: 'No pudimos cargar el catálogo',
  });
  cargar(modalidades, (lista) => alCargarCatalogo(k, lista, ctx.consulta));
}
