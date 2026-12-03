// P04 · Ficha del cliente: datos, expedientes, titularidad y delegaciones (CLI-03, CLI-04..13, CLI-15).
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { menuAcciones } from '../../components/popovers.js';
import { iniciarTabs } from '../../components/tabs.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiDelete, apiGet, apiPost, apiPut } from '../../core/api.js';
import { formatearFecha, formatearFechaHora } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { iniciarReveal } from '../../motion/reveal.js';
import { aOpciones, selectorPersonas } from '../datos.js';
import { textoNivel } from '../dominio.js';
import { cargar as cargarAutorizaciones } from '../pestanas/autorizaciones.js';
import { cargar as cargarDocumentos } from '../pestanas/docs-cliente.js';
import { cargarCliente as cargarPoderes } from '../pestanas/poder-vistas.js';
import { chipMini, flechaFila, tablaDensa, vencimientoMini } from '../lista.js';
import {
  avatar,
  cicloMini,
  crearCargador,
  dato,
  errorDeCarga,
  esqueletoLista,
  renovarPanel,
  selector,
  vacioIlustrado,
} from '../ui.js';

const TABS = [
  { id: 'datos', titulo: 'Datos' },
  { id: 'expedientes', titulo: 'Expedientes' },
  { id: 'documentos', titulo: 'Documentos' },
  { id: 'poderes', titulo: 'Poderes' },
  { id: 'autorizaciones', titulo: 'Autorizaciones' },
  { id: 'titularidad', titulo: 'Titularidad' },
  { id: 'delegaciones', titulo: 'Delegaciones' },
];

export function render() {
  return h`<div class="view__inner view__inner--ficha">
    <div data-ficha aria-live="polite"></div>
  </div>`;
}

function esqueletoFicha() {
  return h`<div class="stack" style="--stack: 1rem" aria-busy="true" data-testid="estado-carga">
    <div class="cli-head"><div class="cli-head__fila"><span class="skel skel--circle" style="width: 3rem; height: 3rem"></span><div style="flex: 1"><span class="skel skel--title" style="width: 40%"></span><span class="skel" style="width: 30%; margin-top: 0.6rem"></span></div></div></div>
    ${esqueletoLista(3)}
  </div>`;
}

/* ------------------------------ cabecera ------------------------------ */

function chipsDeCliente(c) {
  return h`<div class="cli-head__chips">
    ${chipEstadoSeguro(c.estado)}
    ${c.nacionalidad ? h`<span class="chip" data-tone="neutral">${icono('globe', 'i--sm')}<span>${c.nacionalidad}</span></span>` : ''}
    <span class="chip" data-tone="${c.nivel === 'TITULAR' ? 'violet' : 'info'}">${icono('key', 'i--sm')}<span>${textoNivel(c.nivel)}</span></span>
    ${c.fichaCompleta ? '' : h`<span class="chip" data-tone="warning">${icono('lock', 'i--sm')}<span>Ficha mínima</span></span>`}
  </div>`;
}

function accionesDeCliente(c) {
  const a = c.acciones ?? {};
  const menu = menuAcciones(
    [
      a.editarRuex
        ? {
            texto: c.ruex ? 'Cambiar RUEX' : 'Registrar RUEX',
            icono: 'hash',
            attr: { 'data-accion': 'ruex' },
          }
        : null,
      a.delegar
        ? {
            texto: 'Delegar a un asistente',
            icono: 'user-plus',
            attr: { 'data-accion': 'delegar' },
          }
        : null,
      a.archivar || a.reactivar ? { separador: true } : null,
      a.archivar
        ? {
            texto: 'Archivar cliente',
            icono: 'archive',
            tono: 'danger',
            attr: { 'data-accion': 'archivar' },
          }
        : null,
      a.reactivar
        ? { texto: 'Reactivar cliente', icono: 'refresh', attr: { 'data-accion': 'reactivar' } }
        : null,
    ],
    { etiqueta: 'Más acciones del cliente' },
  );
  return h`<div class="cli-head__acciones">
    ${a.editar ? h`<a class="btn btn--secondary" href="/app/clientes/${c.clienteId}/editar" data-link>${icono('pen')}Editar</a>` : ''}
    ${a.crearExpediente ? h`<a class="btn btn--primary" href="/app/expedientes/nuevo?cliente=${c.clienteId}" data-link data-testid="crear-expediente">${icono('plus')}Crear expediente</a>` : ''}
    ${menu}
  </div>`;
}

function portada(c) {
  return h`<section class="cli-head" data-vt-id="${c.clienteId}" aria-label="Resumen del cliente">
    <div class="cli-head__fila">
      <a class="btn-sq cli-head__volver" href="/app/clientes" data-link aria-label="Volver a clientes">${icono('arrow-left')}</a>
      ${avatar(c.nombreCompleto, 'cli-head__avatar')}
      <div class="cli-head__id">
        <span class="eyebrow">Ficha del cliente</span>
        <h1 tabindex="-1" data-testid="titulo-vista">${c.nombreCompleto}</h1>
        <p class="cli-head__sub">Abogado titular <strong>${c.titularNombre}</strong>${c.ruex ? h` · RUEX <span class="mono">${c.ruex}</span>` : ''}</p>
      </div>
      ${accionesDeCliente(c)}
    </div>
    ${chipsDeCliente(c)}
  </section>`;
}

/* ------------------------------ pestanas ------------------------------ */

function pestanaDatos(c) {
  const completa = c.fichaCompleta;
  return h`${
    completa
      ? ''
      : h`<p class="banner" role="note" data-fijo>${icono('lock')}<span><strong>Ficha mínima.</strong> Tu relación con este cliente (${textoNivel(c.nivel).toLowerCase()}) no incluye pasaporte, RUEX, fecha de nacimiento ni contacto.</span></p>`
  }
    <div class="cli-cols">
      <div class="cli-cols__main">
        <section class="panel" aria-labelledby="h-identidad">
          <div class="panel__head"><h2 id="h-identidad">Identidad</h2></div>
          <dl class="datos">
            ${dato('Nombres', c.nombres)}
            ${dato('Apellidos', c.apellidos)}
            ${dato('Nacionalidad', c.nacionalidad)}
            ${completa ? dato('Fecha de nacimiento', c.fechaNacimiento ? formatearFecha(c.fechaNacimiento) : '') : ''}
            ${completa ? dato('Pasaporte', c.pasaporte, { mono: true }) : ''}
          </dl>
        </section>
        ${
          completa
            ? h`<section class="panel" aria-labelledby="h-contacto">
          <div class="panel__head"><h2 id="h-contacto">Contacto en Panamá</h2></div>
          <dl class="datos">${dato('Teléfono', c.telefono)}${dato('Correo de contacto', c.emailContacto)}${dato('Dirección', c.direccionPa)}</dl>
        </section>`
            : ''
        }
      </div>
      <aside class="cli-cols__side">
        ${
          completa
            ? h`<section class="panel" aria-labelledby="h-ruex">
          <div class="panel__head"><h2 id="h-ruex">RUEX</h2>${c.acciones?.editarRuex ? h`<button class="btn btn--ghost btn--sm" type="button" data-accion="ruex">${icono('pen', 'i--sm')}${c.ruex ? 'Cambiar' : 'Registrar'}</button>` : ''}</div>
          <dl class="datos">${dato('Número de RUEX', c.ruex, { mono: true })}</dl>
          <p class="note" data-fijo>Opcional. Añádelo cuando el cliente lo tenga.</p>
        </section>`
            : ''
        }
        <section class="panel panel--flat cli-meta" aria-label="Registro">
          <div class="cli-meta__fila">${icono('history', 'i--sm')}<span>Alta el <b>${formatearFechaHora(c.creadoEn)}</b></span></div>
          <div class="cli-meta__fila">${icono('hash', 'i--sm')}<span>Versión <b>${c.revision}</b></span></div>
          <p class="note" data-fijo>Cada cambio queda registrado en la auditoría.</p>
        </section>
      </aside>
    </div>`;
}

function pintarExpedientes(c, pagina) {
  if (pagina.items.length === 0) {
    return vacioIlustrado({
      icono: 'folder',
      titulo: 'Sin expedientes todavía',
      texto: 'Los expedientes se abren desde esta ficha eligiendo la modalidad del catálogo.',
      accion: c.acciones?.crearExpediente
        ? {
            texto: 'Crear expediente',
            href: `/app/expedientes/nuevo?cliente=${c.clienteId}`,
            icono: 'plus',
          }
        : undefined,
    });
  }
  const filas = pagina.items.map((x) => {
    const enSeg = x.seguimiento && x.seguimiento !== 'NO_PRESENTADO';
    return h`<tr data-href="/app/expedientes/${x.id}">
      <td class="cell-codigo mono"><a class="cell-codigo" href="/app/expedientes/${x.id}" data-link data-vt-id="${x.id}">${x.codigo}</a></td>
      <td><span class="cell-main cell-main--n">${x.modalidadNombre ?? x.modalidadCodigo}</span></td>
      <td>${chipMini(x.fase)}</td>
      <td>${enSeg ? chipMini(x.seguimiento) : h`<span class="cell-muted">—</span>`}</td>
      <td>${cicloMini(x.fase, x.seguimiento)}</td>
      <td>${vencimientoMini(x.venceEn, x.vencido)}</td>
      <td class="cell-fin">${flechaFila()}</td>
    </tr>`;
  });
  return h`${tablaDensa({
    caption: 'Expedientes del cliente',
    columnas: [
      { texto: 'Código' },
      { texto: 'Modalidad' },
      { texto: 'Fase' },
      { texto: 'Seguimiento SNM' },
      { texto: 'Ciclo' },
      { texto: 'Vence' },
      { texto: 'Abrir', oculto: true },
    ],
    filas,
  })}
    ${pagina.total > pagina.items.length ? h`<p class="note">Se muestran ${pagina.items.length} de ${pagina.total}. <a class="link-arrow" href="/app/expedientes?clienteId=${c.clienteId}" data-link>Ver todos ${icono('arrow-right', 'i--sm')}</a></p>` : ''}`;
}

function lineaTitularidad(t) {
  const titulo = t.anteriorNombre
    ? h`${t.anteriorNombre} → ${t.nuevoNombre}`
    : h`Titular: ${t.nuevoNombre}`;
  return h`<li data-tipo="${t.tipo}" data-reveal="soft" style="--i: 0">
    <span class="historial__titulo">${titulo}</span>
    <span class="historial__meta">${formatearFechaHora(t.fecha)} · por ${t.actorNombre}</span>
    ${t.motivo ? h`<span class="historial__motivo">${t.motivo}</span>` : ''}
  </li>`;
}

function pintarTitularidad(lista) {
  if (lista.length === 0) {
    return vacioIlustrado({
      icono: 'history',
      titulo: 'Sin movimientos',
      texto: 'Aquí verás cada cambio de abogado titular, con su motivo.',
    });
  }
  return h`<section class="panel"><div class="panel__head"><h2>Historial de titularidad</h2></div><ol class="historial" aria-label="Historial de titularidad">${lista.map(lineaTitularidad)}</ol></section>`;
}

function filaDelegacion(d) {
  const alcance = d.expedienteCodigo ? `Solo ${d.expedienteCodigo}` : 'Todo el cliente';
  const hasta = d.hasta ? `hasta ${formatearFecha(d.hasta)}` : 'sin fecha de término';
  return h`<tr>
    <td><span class="cell-persona">${avatar(d.asistenteNombre)}<span><span class="cell-main">${d.asistenteNombre}</span><span class="cell-sub">${d.permiteEdicion ? 'Puede editar' : 'Solo consulta'}</span></span></span></td>
    <td>${alcance}</td>
    <td class="cell-fecha">${hasta}</td>
    <td>${chipMini(d.estado)}</td>
    <td class="cell-fin">${d.estado === 'VIGENTE' ? h`<button class="btn btn--ghost btn--sm" type="button" data-revocar="${d.delegacionId}">${icono('x-circle', 'i--sm')}Revocar</button>` : ''}</td>
  </tr>`;
}

function pintarDelegaciones(c, lista) {
  const accion = c.acciones?.delegar
    ? h`<button class="btn btn--primary btn--sm" type="button" data-accion="delegar">${icono('user-plus', 'i--sm')}Delegar a un asistente</button>`
    : '';
  if (lista.length === 0) {
    return vacioIlustrado({
      icono: 'users',
      titulo: 'Sin delegaciones',
      texto: 'Nadie más tiene acceso a este cliente. Un asistente solo ve lo que le delegas.',
      accion: c.acciones?.delegar
        ? {
            texto: 'Delegar a un asistente',
            atributo: h`data-accion="delegar"`,
            icono: 'user-plus',
          }
        : undefined,
    });
  }
  return h`<div class="barra-pestana"><p class="text-2">Un asistente solo ve lo que le delegas. Al revocar, su siguiente consulta responde «no encontrado».</p>${accion}</div>
    ${tablaDensa({
      caption: 'Delegaciones del cliente',
      columnas: [
        { texto: 'Asistente' },
        { texto: 'Alcance' },
        { texto: 'Vigencia' },
        { texto: 'Estado' },
        { texto: 'Acción', oculto: true },
      ],
      filas: lista.map(filaDelegacion),
    })}`;
}

/* ------------------------------ acciones ------------------------------ */

async function conRecarga(k, promesa) {
  try {
    return await promesa;
  } catch (e) {
    if (e instanceof ApiError && e.codigo === 'CONFLICTO_REVISION') k.recargar();
    throw e;
  }
}

async function archivar(k) {
  const { c } = k;
  const ok = await abrirDialogo({
    titulo: 'Archivar cliente',
    descripcion: `${c.nombreCompleto} dejará de aparecer entre los clientes activos. No se borra nada y puedes reactivarlo cuando quieras.`,
    confirmar: 'Archivar',
    tono: 'danger',
    alEnviar: () =>
      conRecarga(k, apiPost(`/clientes/${c.clienteId}/archivar`, { revision: c.revision })),
  });
  if (ok) {
    toast({ titulo: 'Cliente archivado', texto: c.nombreCompleto, tono: 'success' });
    k.recargar();
  }
}

async function reactivar(k) {
  try {
    await conRecarga(
      k,
      apiPost(`/clientes/${k.c.clienteId}/reactivar`, { revision: k.c.revision }),
    );
    toast({ titulo: 'Cliente reactivado', texto: k.c.nombreCompleto, tono: 'success' });
    k.recargar();
  } catch (e) {
    manejarError(e);
  }
}

async function editarRuex(k) {
  const { c } = k;
  const ok = await abrirDialogo({
    titulo: c.ruex ? 'Cambiar RUEX' : 'Registrar RUEX',
    descripcion:
      'Déjalo en blanco para quitarlo. De 3 a 30 caracteres: letras, números, guion o barra.',
    cuerpo: h`<div class="field">
      <label class="field__label" for="ruex-n">Número de RUEX</label>
      <input class="input mono" id="ruex-n" name="ruex" type="text" value="${c.ruex ?? ''}" maxlength="30" autocomplete="off" autocapitalize="characters" spellcheck="false" />
    </div>`,
    alEnviar: (form) =>
      conRecarga(
        k,
        apiPut(`/clientes/${c.clienteId}/ruex`, {
          ruex: form.elements.namedItem('ruex').value.trim() || null,
          revision: c.revision,
        }),
      ),
  });
  if (ok) {
    toast({ titulo: 'RUEX actualizado', tono: 'success' });
    k.recargar();
  }
}

async function delegar(k) {
  const { c } = k;
  const [asistentes, exps] = await Promise.all([
    selectorPersonas({ rol: 'ASISTENTE' }),
    apiGet(`/clientes/${c.clienteId}/expedientes`, { params: { size: 100 } }),
  ]);
  const ok = await abrirDialogo({
    titulo: 'Delegar a un asistente',
    descripcion: `El asistente verá a ${c.nombreCompleto}. Puedes limitarlo a un solo expediente.`,
    cuerpo: h`${selector({ id: 'dl-asist', nombre: 'asistenteId', etiqueta: 'Asistente', opciones: aOpciones(asistentes), vacio: asistentes.length ? 'Elige un asistente' : 'No hay asistentes activos', requerido: true })}
      ${selector({ id: 'dl-exp', nombre: 'expedienteId', etiqueta: 'Alcance', opciones: exps.items.map((x) => [x.id, `Solo ${x.codigo} · ${x.modalidadNombre}`]), vacio: 'Todo el cliente' })}
      <label class="check"><input type="checkbox" name="permiteEdicion" /><span>Puede editar datos del cliente</span></label>
      <div class="field">
        <label class="field__label" for="dl-hasta">Vence el (opcional)</label>
        <input class="input" id="dl-hasta" name="hasta" type="date" />
        <p class="field__hint">Sin fecha, la delegación dura hasta que la revoques.</p>
      </div>`,
    confirmar: 'Delegar',
    alEnviar: (form) => {
      const hasta = form.elements.namedItem('hasta').value;
      return apiPost(`/clientes/${c.clienteId}/delegaciones`, {
        asistenteId: form.elements.namedItem('asistenteId').value,
        expedienteId: form.elements.namedItem('expedienteId').value || null,
        permiteEdicion: form.elements.namedItem('permiteEdicion').checked,
        hasta: hasta ? `${hasta}T23:59:59-05:00` : null,
      });
    },
  });
  if (ok) {
    toast({ titulo: 'Delegación creada', texto: ok.asistenteNombre, tono: 'success' });
    k.pestana('delegaciones', true);
  }
}

async function revocar(k, id) {
  const d = k.delegaciones.find((x) => x.delegacionId === id);
  if (!d) return;
  const ok = await abrirDialogo({
    titulo: 'Revocar delegación',
    descripcion: `${d.asistenteNombre} dejará de ver a ${d.clienteNombre}${d.expedienteCodigo ? ` (${d.expedienteCodigo})` : ''}. Su próxima consulta responderá «no encontrado».`,
    cuerpo: h`<div class="field">
      <label class="field__label" for="rv-motivo">Motivo (queda en la auditoría)</label>
      <textarea class="textarea" id="rv-motivo" name="motivo" rows="3" maxlength="500"></textarea>
    </div>`,
    confirmar: 'Revocar acceso',
    tono: 'danger',
    alEnviar: (form) =>
      apiDelete(`/clientes/${k.c.clienteId}/delegaciones/${id}`, {
        params: { motivo: form.elements.namedItem('motivo').value.trim() },
      }),
  });
  if (ok) {
    toast({ titulo: 'Acceso revocado', texto: d.asistenteNombre, tono: 'success' });
    k.pestana('delegaciones', true);
  }
}

const ACCIONES = { archivar, reactivar, ruex: editarRuex, delegar };

/* ------------------------------ controlador ------------------------------ */

const TEXTOS_ERROR = {
  documentos: 'los documentos',
  poderes: 'los poderes',
  autorizaciones: 'las autorizaciones',
  expedientes: 'los expedientes',
  titularidad: 'la titularidad',
  delegaciones: 'las delegaciones',
};

const INTERACTIVAS = {
  documentos: cargarDocumentos,
  poderes: cargarPoderes,
  autorizaciones: cargarAutorizaciones,
};

/** Devuelve { frag, alMontar? }: las pestañas interactivas enlazan su propio comportamiento al montarse. */
async function contenidoPestana(k, id) {
  const { c } = k;
  if (INTERACTIVAS[id]) return INTERACTIVAS[id](k);
  if (id === 'datos') return { frag: pestanaDatos(c) };
  if (id === 'expedientes') {
    const pagina = await apiGet(`/clientes/${c.clienteId}/expedientes`, { params: { size: 12 } });
    return { frag: pintarExpedientes(c, pagina) };
  }
  if (id === 'titularidad') {
    return { frag: pintarTitularidad(await apiGet(`/clientes/${c.clienteId}/titularidad`)) };
  }
  k.delegaciones = await apiGet(`/clientes/${c.clienteId}/delegaciones`);
  return { frag: pintarDelegaciones(c, k.delegaciones) };
}

function tabsVisibles(c) {
  return TABS.filter((t) => t.id !== 'delegaciones' || c.nivel === 'TITULAR');
}

function pintarFicha(k) {
  const { c } = k;
  const tabs = tabsVisibles(c);
  if (!tabs.some((t) => t.id === k.tab)) k.tab = 'datos';
  montar(
    k.cont,
    h`<div class="stack" style="--stack: 1.1rem">
      ${portada(c)}
      <div class="cli-tabs"><div class="tabs tabs--line" role="tablist" aria-label="Secciones de la ficha" data-tabs data-panel-compartido>
        ${tabs.map((t) => h`${t.id === 'titularidad' ? h`<span class="cli-tabs__sep" aria-hidden="true"></span>` : ''}<button type="button" role="tab" id="tab-${t.id}" aria-controls="panel-ficha" aria-selected="${String(t.id === k.tab)}" ${t.id === k.tab ? '' : h`tabindex="-1"`}>${t.titulo}${t.id === 'expedientes' && k.nExp !== undefined ? h`<span class="count">${k.nExp}</span>` : ''}</button>`)}
      </div></div>
      <section id="panel-ficha" role="tabpanel" aria-labelledby="tab-${k.tab}" class="panel-datos" data-panel></section>
    </div>`,
  );
  const lista = k.cont.querySelector('[data-tabs]');
  iniciarTabs(lista);
  lista.addEventListener('tm:tab', () => {
    const sel = lista.querySelector('[aria-selected="true"]');
    k.pestana(sel.id.replace('tab-', ''));
  });
  k.pestana(k.tab, true);
}

export function iniciar(raiz, ctx) {
  const id = ctx.parametros[0];
  const cont = raiz.querySelector('[data-ficha]');
  const cargar = crearCargador(cont, {
    esqueleto: esqueletoFicha,
    titulo: 'No pudimos cargar al cliente',
    volver: { texto: 'Volver a clientes', href: '/app/clientes' },
  });
  const k = { c: null, cont, tab: ctx.consulta.get('tab') ?? 'datos', delegaciones: [] };
  let turno = 0;

  k.recargar = () =>
    cargar(
      () => apiGet(`/clientes/${id}`),
      async (c) => {
        k.c = c;
        k.nExp = await apiGet(`/clientes/${c.clienteId}/expedientes`, { params: { size: 1 } })
          .then((p) => p.total)
          .catch(() => undefined);
        pintarFicha(k);
      },
    );

  k.pestana = async (tab, forzar = false) => {
    if (!forzar && tab === k.tab && k.pintado === tab) return;
    k.tab = tab;
    k.pintado = tab;
    const mio = ++turno;
    k.limpiar?.();
    k.limpiar = null;
    const panel = renovarPanel(cont);
    if (!panel) return;
    montar(panel, esqueletoLista(3));
    try {
      const { frag, alMontar } = await contenidoPestana(k, tab);
      if (mio === turno) {
        montar(panel, frag);
        iniciarReveal(panel);
        k.limpiar = alMontar?.(panel) ?? null;
        history.replaceState(
          null,
          '',
          tab === 'datos' ? globalThis.location.pathname : `?tab=${tab}`,
        );
      }
    } catch (e) {
      if (mio === turno)
        montar(panel, errorDeCarga(e, `No pudimos cargar ${TEXTOS_ERROR[tab] ?? 'esta sección'}`));
    }
  };

  cont.addEventListener('click', (ev) => {
    const t = ev.target instanceof Element ? ev.target : null;
    const accion = t?.closest('[data-accion]');
    if (accion) ACCIONES[accion.dataset.accion](k).catch((e) => manejarError(e));
    const rev = t?.closest('[data-revocar]');
    if (rev) revocar(k, rev.dataset.revocar).catch((e) => manejarError(e));
    if (t?.closest('[data-reintentar]') && k.c) k.pestana(k.tab, true);
  });
  k.recargar();
}
