// P06 · Detalle del expediente V2: cabecera compacta sticky con stepper, rail de 2 niveles con estado por seccion
// y columna derecha "Proximo paso" (checklist, equipo, plazo). Conserva los contratos de API de EXP-03..09 y de las pestanas.
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { ayuda, compactarNotas, menuAcciones } from '../../components/popovers.js';
import { iniciarTabs } from '../../components/tabs.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet, apiPost } from '../../core/api.js';
import { formatearFecha, formatearFechaHora } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { movimientoReducido } from '../../motion/movimiento.js';
import { iniciarReveal } from '../../motion/reveal.js';
import { aOpciones, selectorPersonas } from '../datos.js';
import { cargar as cargarAdjuntos } from '../pestanas/adjuntos.js';
import { cargar as cargarComprobaciones } from '../pestanas/comprobaciones.js';
import { cargar as cargarFormulario } from '../pestanas/formulario.js';
import { cargar as cargarRevision } from '../pestanas/revision-caso.js';
import { cargar as cargarSeguimiento } from '../pestanas/seguimiento.js';
import { cargarExpediente as cargarPoder } from '../pestanas/poder-vistas.js';
import { SEGUIMIENTOS_CERRADOS, hoyPanama, textoNivel } from '../dominio.js';
import { hayCambiosRetenidos, puedeSalir } from '../guardia.js';
import {
  avatar,
  badgeEstado,
  chipVence,
  cicloSegmentos,
  crearCargador,
  errorDeCarga,
  esqueletoLista,
  renovarPanel,
  selector,
} from '../ui.js';

/** Rail del caso en 2 niveles, en el orden logico del trabajo. */
const RAIL = [
  { id: 'resumen', titulo: 'Resumen', icono: 'layers' },
  {
    grupo: 'Preparación',
    items: [
      { id: 'formulario', titulo: 'Formulario', icono: 'pen' },
      { id: 'documentos', titulo: 'Documentos', icono: 'doc' },
      { id: 'comprobaciones', titulo: 'Comprobaciones', icono: 'shield' },
    ],
  },
  { id: 'poder', titulo: 'Representación', icono: 'scale' },
  { id: 'revision', titulo: 'Revisión', icono: 'inbox' },
  { id: 'seguimiento', titulo: 'Seguimiento SNM', icono: 'route' },
  { id: 'historial', titulo: 'Historial', icono: 'history' },
];

const TABS = RAIL.flatMap((r) => r.items ?? [r]);
const TITULO_TAB = Object.fromEntries(TABS.map((t) => [t.id, t.titulo]));

export function render() {
  return h`<div class="view__inner view__inner--caso">
    <div data-detalle aria-live="polite"></div>
  </div>`;
}

function esqueletoDetalle() {
  return h`<div class="stack" style="--stack: 1rem" aria-busy="true" data-testid="estado-carga">
    <div class="panel"><span class="skel" style="width: 26%"></span><span class="skel skel--title"></span><span class="skel skel--block"></span></div>
    ${esqueletoLista(3)}
  </div>`;
}

/* ------------------------------ estado por seccion ------------------------------ */

const cubierto = (r) => ['ACEPTADO', 'EN_REVISION'].includes(r.estado);
const aplican = (x, tipo) =>
  (x.requisitos ?? []).filter((r) => r.aplica !== false && (!tipo || r.tipo === tipo));

/**
 * Estado de cada seccion del rail: ok (✓), pend (•), alerta (!) o none.
 * `extra` trae lo que solo se conoce con una consulta aparte (comprobaciones, poder).
 */
const MALOS = ['NO_COINCIDE', 'CADUCADA', 'INVALIDADA'];

function estadoDocumentos(docs) {
  if (docs.length === 0) return 'none';
  if (docs.some((r) => r.estado === 'OBSERVADO')) return 'alerta';
  return docs.every(cubierto) ? 'ok' : 'pend';
}

function estadoComprobaciones(comp) {
  if (!comp || comp.length === 0) return 'none';
  if (comp.some((r) => MALOS.includes(r.estadoVisible))) return 'alerta';
  return comp.every((r) => r.estadoVisible === 'COINCIDE') ? 'ok' : 'pend';
}

function estadoSeguimiento(x) {
  if (SEGUIMIENTOS_CERRADOS.includes(x.seguimiento)) return 'ok';
  if (x.seguimiento !== 'NO_PRESENTADO') return 'pend';
  return x.fase === 'LISTO_PARA_PRESENTAR' ? 'pend' : 'none';
}

const ESTADO_REVISION = {
  BORRADOR: 'none',
  EN_REVISION_INTERNA: 'pend',
  REQUIERE_SUBSANACION: 'alerta',
  LISTO_PARA_PRESENTAR: 'ok',
};

function estadosDeSecciones(x, extra) {
  let poder = 'none';
  if (extra.poder) poder = extra.poder.puede ? 'ok' : 'pend';
  return {
    resumen: 'none',
    formulario: x.fase === 'BORRADOR' ? 'pend' : 'ok',
    documentos: estadoDocumentos(aplican(x, 'DOCUMENTO')),
    comprobaciones: estadoComprobaciones(extra.comprobaciones),
    poder,
    revision: ESTADO_REVISION[x.fase] ?? 'none',
    seguimiento: estadoSeguimiento(x),
    historial: 'none',
  };
}

const TEXTO_ESTADO = { ok: 'completo', pend: 'pendiente', alerta: 'requiere atención', none: '' };

function marcadorRail(estado) {
  if (estado === 'ok')
    return h`<span class="rail__st" data-st="ok">${icono('check', 'i--sm')}<span class="sr-only">${TEXTO_ESTADO.ok}</span></span>`;
  if (estado === 'alerta')
    return h`<span class="rail__st" data-st="alerta"><b aria-hidden="true">!</b><span class="sr-only">${TEXTO_ESTADO.alerta}</span></span>`;
  if (estado === 'pend')
    return h`<span class="rail__st" data-st="pend"><i aria-hidden="true"></i><span class="sr-only">${TEXTO_ESTADO.pend}</span></span>`;
  return '';
}

function itemRail(t, k) {
  const sel = t.id === k.tab;
  return h`<button type="button" role="tab" class="rail__item" id="tab-${t.id}" aria-controls="panel-exp" aria-selected="${String(sel)}" ${sel ? '' : h`tabindex="-1"`}>
    <span class="rail__ico">${icono(t.icono, 'i--sm')}</span><span class="rail__txt">${t.titulo}</span>${marcadorRail(k.estados[t.id])}
  </button>`;
}

function rail(k) {
  return h`<nav class="rail" aria-label="Secciones del expediente">
    <div class="rail__list" role="tablist" aria-orientation="vertical" aria-label="Secciones del expediente" data-tabs data-panel-compartido>
      ${RAIL.map((r) =>
        r.items
          ? h`<div class="rail__group" role="presentation"><p class="rail__title" role="presentation">${r.grupo}</p>${r.items.map((t) => itemRail(t, k))}</div>`
          : itemRail(r, k),
      )}
    </div>
    <p class="rail__atajos">Atajos de teclado: pulsa <kbd class="kbd">?</kbd></p>
  </nav>`;
}

/** Actualiza solo los marcadores del rail (tras conocer comprobaciones y poder). */
function repintarMarcadores(k) {
  for (const t of TABS) {
    const boton = k.cont.querySelector(`#tab-${t.id}`);
    if (!boton) continue;
    boton.querySelector('.rail__st')?.remove();
    const m = marcadorRail(k.estados[t.id]);
    if (m !== '') {
      const envoltorio = document.createElement('span');
      montar(envoltorio, m);
      boton.append(...envoltorio.childNodes);
    }
  }
}

/* ------------------------------ cabecera compacta ------------------------------ */

function accionesCabecera(x) {
  const a = x.acciones ?? {};
  const menu = menuAcciones([
    a.asignarRevisor
      ? {
          texto: x.revisor ? 'Cambiar revisor' : 'Asignar revisor',
          icono: 'user-plus',
          attr: { 'data-accion': 'revisor' },
        }
      : null,
    a.registrarVencimiento
      ? {
          texto: x.venceEn ? 'Cambiar plazo' : 'Registrar plazo',
          icono: 'calendar',
          attr: { 'data-accion': 'plazo' },
        }
      : null,
    { separador: true },
    { texto: 'Ver ficha del cliente', icono: 'user', href: `/app/clientes/${x.clienteId}` },
    { texto: 'Copiar código', icono: 'copy', attr: { 'data-copiar': x.codigo } },
  ]);
  return h`<div class="acciones">${
    a.asignarRevisor && !x.revisor
      ? h`<button class="btn btn--secondary btn--sm" type="button" data-accion="revisor">${icono('user-plus', 'i--sm')}Asignar revisor</button>`
      : ''
  }${menu}</div>`;
}

function portada(x) {
  return h`<header class="caso-head" data-vt-id="${x.id}" aria-label="Resumen del expediente">
    <div class="caso-head__fila">
      <a class="btn-sq caso-head__volver" href="/app/expedientes" data-link aria-label="Volver a expedientes">${icono('arrow-left', 'i--sm')}</a>
      <div class="caso-head__id">
        <div class="caso-head__codigo">
          <span class="mono">${x.codigo}</span>
          ${x.esDemostracion ? h`<span class="chip chip--sm chip--sello" data-tone="info"><span>Demo</span></span>` : ''}
          ${x.esResidencia === false ? h`<span class="chip chip--sm" data-tone="neutral"><span>No es residencia</span></span>` : ''}
        </div>
        <h1 tabindex="-1" data-testid="titulo-vista">${x.modalidadNombre}</h1>
        <p class="caso-head__cliente">${avatar(x.clienteNombre)}<a href="/app/clientes/${x.clienteId}" data-link>${x.clienteNombre}</a><span>· Tu relación: ${textoNivel(x.nivel).toLowerCase()}</span></p>
      </div>
      ${accionesCabecera(x)}
    </div>
    <div class="caso-head__estado">
      <span class="caso-chip"><small>Fase</small>${badgeEstado(x.fase)}</span>
      <span class="caso-chip"><small>SNM</small>${chipEstadoSeguro(x.seguimiento)}</span>
      <span class="caso-chip"><small>Plazo</small>${chipVence(x.venceEn, x.vencido)}</span>
      ${x.formulario?.aValidar ? h`<span class="caso-chip">${chipEstadoSeguro('A_VALIDAR')}</span>` : ''}
    </div>
    ${cicloSegmentos(x.fase, x.seguimiento)}
  </header>`;
}

/* ------------------------------ proximo paso ------------------------------ */

const PASO_CERRADO = {
  titulo: 'Caso cerrado',
  texto: 'Repasa lo ocurrido en el historial.',
  icono: 'archive',
  tono: 'neutral',
  boton: 'Ver historial',
  tab: 'historial',
};

const pasoListo = (x) => ({
  titulo:
    x.seguimiento === 'NO_PRESENTADO'
      ? 'Registrar la presentación ante el SNM'
      : 'Registrar la siguiente actuación',
  texto: 'Solo se anota lo ocurrido: el portal no envía nada al SNM.',
  icono: 'flag',
  tono: 'success',
  boton: 'Ir al seguimiento',
  tab: 'seguimiento',
});

function pasoEnRevision(x) {
  if (x.nivel === 'REVISOR') {
    return {
      titulo: 'Tu decisión',
      texto: 'Revisa documentos y comprobaciones, y decide.',
      icono: 'inbox',
      tono: 'warning',
      boton: 'Revisar el caso',
      tab: 'revision',
    };
  }
  return {
    titulo: 'Esperando al revisor',
    texto: x.revisor
      ? `${x.revisor.nombre} decide la versión remitida.`
      : 'Aún no hay revisor asignado.',
    icono: 'clock',
    tono: 'warning',
    boton: 'Ver la revisión',
    tab: 'revision',
  };
}

const PASO_SUBSANAR = {
  titulo: 'Corregir las observaciones',
  texto: 'El revisor pidió cambios antes de aprobar.',
  icono: 'alert',
  tono: 'danger',
  boton: 'Ver observaciones',
  tab: 'revision',
};

const idReq = (r) => r.requisitoId ?? r.id;

/** Primer requisito sin evidencia: subir el documento o lanzar la comprobación. */
function pasoSinEvidencia(sin) {
  const esVer = sin[0].tipo === 'VERIFICACION';
  return {
    titulo: `${esVer ? 'Comprobar' : 'Subir'}: ${sin[0].nombre}`,
    texto:
      sin.length > 1
        ? `Quedan ${sin.length} requisitos sin evidencia.`
        : 'Es el último requisito sin evidencia.',
    icono: esVer ? 'shield' : 'upload',
    tono: 'info',
    boton: esVer ? 'Ir a comprobaciones' : 'Ir a documentos',
    tab: esVer ? 'comprobaciones' : 'documentos',
    requisitoId: idReq(sin[0]),
    enPestana: esVer ? 'Comprobar ahora' : 'Subir ahora',
  };
}

/** Pasos de un borrador: observados, requisitos sin evidencia, revisor y remision. */
function pasoBorrador(x) {
  const reqs = aplican(x);
  const observado = reqs.find((r) => r.estado === 'OBSERVADO');
  if (observado) {
    return {
      titulo: `Corregir: ${observado.nombre}`,
      texto: 'El revisor observó este requisito.',
      icono: 'alert',
      tono: 'danger',
      boton: 'Ir a documentos',
      tab: 'documentos',
      requisitoId: idReq(observado),
      enPestana: 'Corregir ahora',
    };
  }
  const sin = reqs.filter((r) => r.estado === 'SIN_EVIDENCIA');
  if (sin.length > 0) return pasoSinEvidencia(sin);
  if (!x.revisor && x.acciones?.asignarRevisor) {
    return {
      titulo: 'Asignar un revisor',
      texto: 'Hace falta para poder remitir el caso a revisión.',
      icono: 'user-plus',
      tono: 'info',
      boton: 'Asignar revisor',
      accion: 'revisor',
    };
  }
  return {
    titulo: 'Remitir a revisión',
    texto: 'Los requisitos tienen evidencia. El revisor independiente decide.',
    icono: 'inbox',
    tono: 'success',
    boton: 'Ir a revisión',
    tab: 'revision',
  };
}

/** Siguiente accion concreta segun el estado del caso. { titulo, texto, icono, tono, boton, tab?, accion? } */
function proximoPaso(x) {
  if (SEGUIMIENTOS_CERRADOS.includes(x.seguimiento)) return PASO_CERRADO;
  if (x.fase === 'LISTO_PARA_PRESENTAR') return pasoListo(x);
  if (x.fase === 'EN_REVISION_INTERNA') return pasoEnRevision(x);
  if (x.fase === 'REQUIERE_SUBSANACION') return PASO_SUBSANAR;
  return pasoBorrador(x);
}

function tarjetaProximo(x) {
  const p = proximoPaso(x);
  const boton = p.accion
    ? h`<button class="btn btn--primary btn--block" type="button" data-accion="${p.accion}">${p.boton}${icono('arrow-right', 'i--sm')}</button>`
    : h`<button class="btn btn--primary btn--block" type="button" data-ir="${p.tab}" data-req="${p.requisitoId ?? ''}" data-texto="${p.boton}" data-en-pestana="${p.enPestana ?? p.boton}" data-proximo><span>${p.boton}</span>${icono('arrow-right', 'i--sm')}</button>`;
  return h`<section class="proximo surface-3" data-tono="${p.tono}" aria-labelledby="h-proximo" data-testid="proximo-paso">
    <span class="eyebrow" id="h-proximo">Próximo paso</span>
    <div class="proximo__cuerpo">
      <span class="ico-chip" data-tone="${p.tono}">${icono(p.icono, 'i--sm')}</span>
      <div><strong>${p.titulo}</strong><p>${p.texto}</p></div>
    </div>
    ${boton}
  </section>`;
}

/** Si ya estás en la pestaña a la que lleva «Próximo paso», el botón actúa sobre el requisito en vez de navegar. */
function etiquetarProximo(k) {
  const b = k.cont.querySelector('[data-proximo]');
  if (!b) return;
  const aqui = b.dataset.ir === k.tab && Boolean(b.dataset.req);
  b.firstElementChild.textContent = aqui ? b.dataset.enPestana : b.dataset.texto;
}

function itemChecklist({ texto, valor, estado, tab, req }) {
  return h`<li><button type="button" class="check-fila" data-ir="${tab}" data-req="${req ?? ''}" data-st="${estado}">
    <span class="check-fila__marca" aria-hidden="true">${estado === 'ok' ? icono('check', 'i--sm') : estado === 'alerta' ? h`<b>!</b>` : h`<i></i>`}</span>
    <span class="check-fila__txt">${texto}</span><span class="check-fila__v">${valor}</span>
  </button></li>`;
}

/** La fila del checklist lleva al primer pendiente de su seccion (o solo a la seccion si no hay). */
const idPendiente = (r) => (r ? idReq(r) : undefined);

function checklist(x, k) {
  const docs = aplican(x, 'DOCUMENTO');
  const docsOk = docs.filter(cubierto).length;
  const comp = k.extra.comprobaciones;
  const filas = [
    {
      texto: 'Documentos',
      valor: `${docsOk} de ${docs.length}`,
      estado: k.estados.documentos === 'none' ? 'pend' : k.estados.documentos,
      tab: 'documentos',
      req: idPendiente(docs.find((r) => !cubierto(r))),
    },
  ];
  if (comp) {
    const ok = comp.filter((r) => r.estadoVisible === 'COINCIDE').length;
    filas.push({
      texto: 'Comprobaciones',
      valor: `${ok} de ${comp.length}`,
      estado: k.estados.comprobaciones === 'none' ? 'ok' : k.estados.comprobaciones,
      tab: 'comprobaciones',
      req: idPendiente(comp.find((r) => r.estadoVisible !== 'COINCIDE')),
    });
  }
  if (k.extra.poder) {
    filas.push({
      texto: 'Poder',
      valor: k.extra.poder.puede ? 'Vigente' : 'Sin poder vigente',
      estado: k.estados.poder,
      tab: 'poder',
    });
  }
  filas.push({
    texto: 'Revisión',
    valor:
      {
        BORRADOR: 'Sin remitir',
        EN_REVISION_INTERNA: 'En curso',
        REQUIERE_SUBSANACION: 'Observada',
        LISTO_PARA_PRESENTAR: 'Aprobada',
      }[x.fase] ?? '',
    estado: k.estados.revision === 'none' ? 'pend' : k.estados.revision,
    tab: 'revision',
  });
  return h`<section class="panel" aria-labelledby="h-check">
    <div class="panel__head"><h2 id="h-check">Para presentar</h2>${ayuda('Los requisitos se marcan según la evidencia aportada. «Aprobada» significa que el revisor independiente aceptó la versión; no significa que se haya enviado al SNM.', { titulo: 'Cómo se calcula', etiqueta: 'Cómo se calcula la lista', alinear: 'end' })}</div>
    <ul class="check-lista" data-testid="checklist">${filas.map(itemChecklist)}</ul>
  </section>`;
}

function personaEquipo(rol, p) {
  if (!p) {
    return h`<div class="persona-linea"><span class="avatar avatar--vacio" aria-hidden="true">${icono('user', 'i--sm')}</span><span><strong>Sin asignar</strong><small>${rol}</small></span></div>`;
  }
  return h`<div class="persona-linea">${avatar(p.nombre)}<span><strong>${p.nombre}</strong><small>${rol}</small></span></div>`;
}

function equipoPlazo(x) {
  return h`<section class="panel" aria-labelledby="h-equipo">
    <div class="panel__head"><h2 id="h-equipo">Equipo</h2>${ayuda('El revisor no ve el caso mientras esté en borrador; lo recibe al pasar a revisión. La revisión es independiente: quien prepara el caso nunca lo decide.', { titulo: 'Revisión independiente', etiqueta: 'Sobre el equipo', alinear: 'end' })}</div>
    ${personaEquipo('Responsable', x.responsable)}
    ${personaEquipo('Revisor independiente', x.revisor)}
    <div class="plazo-bloque">
      <span class="plazo-bloque__t">Plazo</span>
      ${chipVence(x.venceEn, x.vencido)}
      ${x.venceEn ? h`<p class="plazo-bloque__f">${formatearFecha(x.venceEn)}${x.venceMotivo ? h` · ${x.venceMotivo}` : ''}</p>` : h`<p class="plazo-bloque__f">Registra uno para recibir el aviso de plazo cercano.</p>`}
    </div>
  </section>`;
}

function lateral(x, k) {
  return h`<aside class="caso-lado" aria-label="Próximo paso y datos del caso">
    ${tarjetaProximo(x)}
    <div class="caso-lado__tab" data-lado-tab></div>
    ${checklist(x, k)}
    ${equipoPlazo(x)}
  </aside>`;
}

/* ------------------------------ resumen ------------------------------ */

const ICONO_TIPO = { DOCUMENTO: 'doc', VERIFICACION: 'shield' };

function filaRequisito(r) {
  return h`<li data-reveal="soft">
    <span class="ico-chip ico-chip--sm">${icono(ICONO_TIPO[r.tipo] ?? 'doc', 'i--sm')}</span>
    <span class="reqs__txt"><strong>${r.nombre}</strong><small>${r.tipo === 'VERIFICACION' ? 'Verificación con entidad' : 'Documento'} · ${r.obligatorio ? 'Obligatorio' : 'Opcional'}${r.aplica ? '' : ' · No aplica'}</small></span>
    ${chipEstadoSeguro(r.aplica === false ? 'NO_APLICA' : r.estado)}
  </li>`;
}

function panelRequisitos(x) {
  const lista = x.requisitos ?? [];
  const aplica = lista.filter((r) => r.aplica !== false);
  const cubiertos = aplica.filter(cubierto).length;
  const v = aplica.length ? cubiertos / aplica.length : 0;
  return h`<section class="panel" aria-labelledby="h-reqs">
    <div class="panel__head"><h2 id="h-reqs">Requisitos de la modalidad</h2><span class="chip" data-tone="neutral"><span>${aplica.length} aplican</span></span></div>
    <div class="progreso-linea">
      <div class="progreso-linea__txt"><span>Con evidencia aportada</span><b>${cubiertos} de ${aplica.length}</b></div>
      <div class="progress" role="progressbar" aria-valuemin="0" aria-valuemax="${aplica.length}" aria-valuenow="${cubiertos}" aria-label="Requisitos con evidencia"><i style="--v: ${v.toFixed(3)}"></i></div>
    </div>
    <ul class="reqs">${lista.map(filaRequisito)}</ul>
  </section>`;
}

function dato2(etiqueta, valor) {
  const vacio = !valor;
  return h`<div class="dato"><dt>${etiqueta}</dt><dd class="${vacio ? 'dato--vacio' : ''}">${vacio ? 'Sin registrar' : valor}</dd></div>`;
}

function panelFormulario(x) {
  const f = x.formulario;
  const avisos = [
    f?.estado === 'RETIRADA'
      ? 'El proveedor retiró esta versión del catálogo, pero el expediente conserva la suya.'
      : '',
    x.versionActual
      ? `Datos del trámite: versión ${x.versionActual.numero} · ${x.versionActual.estado.toLowerCase().replaceAll('_', ' ')}.`
      : '',
  ].filter(Boolean);
  return h`<section class="panel" aria-labelledby="h-form">
    <div class="panel__head"><h2 id="h-form">Formulario del catálogo</h2><span class="panel__acc">${f?.aValidar ? chipEstadoSeguro('A_VALIDAR') : ''}${avisos.length ? ayuda(avisos.join(' '), { titulo: 'Detalle de la versión', etiqueta: 'Detalle del formulario', alinear: 'end' }) : ''}</span></div>
    ${
      f
        ? h`<dl class="datos">${dato2('Versión', `N.º ${f.numero}`)}${dato2('Estado', f.estado === 'PUBLICADA' ? 'Vigente' : 'Retirada del catálogo')}${dato2('Fuente', f.fuente)}${dato2('Revisión de la fuente', f.fechaRevision ? formatearFecha(f.fechaRevision) : '')}</dl>`
        : ''
    }
  </section>`;
}

function pestanaResumen(x) {
  return h`<div class="stack" style="--stack: 1.25rem">${panelRequisitos(x)}${panelFormulario(x)}</div>`;
}

/* ------------------------------ historial ------------------------------ */

const TITULO_DECISION = {
  APROBAR_EXPEDIENTE: 'Revisor aprobó el expediente',
  OBSERVAR_EXPEDIENTE: 'Revisor observó el expediente',
  ACEPTAR_DOCUMENTO: 'Revisor aceptó un documento',
  OBSERVAR_DOCUMENTO: 'Revisor observó un documento',
};

const evAsignacion = (a) => {
  const quien = a.tipo === 'REVISOR' ? 'Revisor' : 'Responsable';
  return {
    fecha: a.fecha,
    tipo: a.tipo,
    titulo: a.anteriorNombre
      ? `${quien}: ${a.anteriorNombre} → ${a.nuevoNombre}`
      : `${quien} asignado: ${a.nuevoNombre}`,
    meta: `por ${a.actorNombre}`,
    motivo: a.motivo,
  };
};

function evVersion(v) {
  const lista = [];
  if (v.remitidaEn) {
    lista.push({
      fecha: v.remitidaEn,
      tipo: 'REMITIDA',
      titulo: `Versión ${v.numero} remitida a revisión (contenido congelado)`,
      meta: v.origenNumero ? `subsanación de la versión ${v.origenNumero}` : 'versión inicial',
    });
  }
  if (v.origenNumero) {
    lista.push({
      fecha: v.creadaEn,
      tipo: 'SUBSANACION',
      titulo: `Subsanación abierta: versión ${v.numero} (origen: versión ${v.origenNumero})`,
      meta: 'el origen se conserva enlazado',
    });
  }
  return lista;
}

const evDecision = (d, nombres) => {
  const req = d.requisitoCodigo ? `: ${nombres.get(d.requisitoCodigo) ?? d.requisitoCodigo}` : '';
  return {
    fecha: d.creadoEn,
    tipo: d.tipo,
    titulo: `${TITULO_DECISION[d.tipo] ?? d.tipo}${req}`,
    meta: `por ${d.revisor?.nombre ?? 'el revisor'} · versión ${d.versionNumero}`,
    motivo: d.motivo,
  };
};

const evActuacion = (a) => ({
  fecha: a.fechaEfectiva,
  tipo: 'SNM',
  titulo: `SNM · ${a.etiqueta}${a.referencia ? ` (${a.referencia})` : ''}`,
  meta: `anotada por ${a.registradaPor?.nombre ?? '—'} · registro manual, no se envió nada`,
  motivo: a.detalle,
});

/** Une asignaciones, versiones, decisiones y actuaciones en una sola línea de tiempo (más reciente primero). */
export function eventosHistorial(x, { asignaciones, decisiones, actuaciones, versiones }) {
  const nombres = new Map((x.requisitos ?? []).map((r) => [r.codigo, r.nombre]));
  const ev = [
    ...asignaciones.map(evAsignacion),
    ...versiones.flatMap(evVersion),
    ...decisiones.map((d) => evDecision(d, nombres)),
    ...actuaciones.map(evActuacion),
    {
      fecha: x.creadoEn,
      tipo: 'CREADO',
      titulo: 'Expediente abierto',
      meta: x.codigo,
      motivo: `Nace como borrador con el formulario vigente del catálogo (versión ${x.formulario?.numero ?? '—'}).`,
    },
  ];
  return ev.sort((a, b) => new Date(b.fecha) - new Date(a.fecha));
}

function lineaHistorial(ev, i) {
  return h`<li data-tipo="${ev.tipo}" data-reveal="soft" style="--i: ${Math.min(i, 6)}">
    <span class="historial__titulo">${ev.titulo}</span>
    <span class="historial__meta">${formatearFechaHora(ev.fecha)} · ${ev.meta}</span>
    ${ev.motivo ? h`<span class="historial__motivo">${ev.motivo}</span>` : ''}
  </li>`;
}

function pestanaHistorial(x, datos) {
  const eventos = eventosHistorial(x, datos);
  return h`<section class="panel" aria-labelledby="h-hist">
    <div class="panel__head"><h2 id="h-hist">Historial</h2><span class="panel__acc"><span class="chip" data-tone="neutral"><span>${eventos.length} eventos</span></span>${ayuda('Asignaciones, remisiones, decisiones del revisor, subsanaciones y actuaciones anotadas del SNM. El historial no se reescribe.', { titulo: 'Qué incluye', etiqueta: 'Qué incluye el historial', alinear: 'end' })}</span></div>
    <ol class="historial" aria-label="Historial del expediente">${eventos.map(lineaHistorial)}</ol>
  </section>`;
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

async function asignarRevisor(k) {
  const { x } = k;
  const personas = (await selectorPersonas({ rol: 'REVISOR' })).filter(
    (p) => p.id !== x.responsable?.id,
  );
  const ok = await abrirDialogo({
    titulo: x.revisor ? 'Cambiar revisor' : 'Asignar revisor',
    descripcion: 'La revisión es independiente: el revisor no puede ser quien prepara el caso.',
    cuerpo: selector({
      id: 'rv-persona',
      nombre: 'revisorId',
      etiqueta: 'Revisor',
      opciones: aOpciones(personas),
      vacio: personas.length ? 'Elige un revisor' : 'No hay revisores disponibles',
      valor: x.revisor?.id ?? '',
      requerido: true,
    }),
    confirmar: 'Asignar',
    alEnviar: (form) =>
      conRecarga(
        k,
        apiPost(`/expedientes/${x.id}/revisor`, {
          revisorId: form.elements.namedItem('revisorId').value,
          revision: x.revision,
        }),
      ),
  });
  if (ok) {
    toast({ titulo: 'Revisor asignado', texto: x.codigo, tono: 'success' });
    k.recargar();
  }
}

async function registrarPlazo(k) {
  const { x } = k;
  const ok = await abrirDialogo({
    titulo: x.venceEn ? 'Cambiar plazo' : 'Registrar plazo',
    descripcion: 'La fecha y el motivo van juntos. Déjalos en blanco para quitar el plazo.',
    cuerpo: h`<div class="field"><label class="field__label" for="pl-fecha">Vence el</label><input class="input" id="pl-fecha" name="venceEn" type="date" min="${hoyPanama()}" value="${x.venceEn ?? ''}" /></div>
      <div class="field"><label class="field__label" for="pl-motivo">Motivo</label><input class="input" id="pl-motivo" name="motivo" type="text" maxlength="200" value="${x.venceMotivo ?? ''}" placeholder="Cita ante el SNM, subsanación, etc." /></div>`,
    confirmar: 'Guardar plazo',
    alEnviar: (form) => {
      const venceEn = form.elements.namedItem('venceEn').value;
      const motivo = form.elements.namedItem('motivo').value.trim();
      return conRecarga(
        k,
        apiPost(`/expedientes/${x.id}/vencimiento`, {
          venceEn: venceEn || undefined,
          motivo: motivo || undefined,
          revision: x.revision,
        }),
      );
    },
  });
  if (ok) {
    toast({ titulo: 'Plazo actualizado', texto: x.codigo, tono: 'success' });
    k.recargar();
  }
}

const ACCIONES = { revisor: asignarRevisor, plazo: registrarPlazo };

/* ------------------------------ atajos de teclado (S6-UI C25) ------------------------------ */

/** Tecla -> seccion del rail, en el orden en que se ven. */
export const ATAJOS_SECCION = Object.fromEntries(TABS.map((t, i) => [String(i + 1), t.id]));

/** Los atajos de una letra no actuan mientras se escribe ni con modificadores. */
export function esAtajoLibre(e) {
  const t = e.target;
  const escribiendo =
    t instanceof Element && t.closest('input, textarea, select, [contenteditable="true"]') !== null;
  return (
    !escribiendo && !e.ctrlKey && !e.metaKey && !e.altKey && !document.querySelector('dialog[open]')
  );
}

function ayudaAtajos() {
  const filas = TABS.map(
    (t, i) => h`<li><kbd class="kbd">${i + 1}</kbd><span>${t.titulo}</span></li>`,
  );
  return abrirDialogo({
    titulo: 'Atajos del expediente',
    cuerpo: h`<ul class="atajos-lista">${filas}<li><kbd class="kbd">u</kbd><span>Ir al siguiente pendiente (Próximo paso)</span></li><li><kbd class="kbd">?</kbd><span>Mostrar esta ayuda</span></li></ul>`,
    confirmar: 'Entendido',
    cancelar: null,
    alEnviar: async () => true,
  });
}

function atajos(k) {
  const alTeclear = (e) => {
    if (!k.cont.isConnected) {
      document.removeEventListener('keydown', alTeclear);
      return;
    }
    if (!k.x || !esAtajoLibre(e)) return;
    const tab = ATAJOS_SECCION[e.key];
    if (tab) {
      e.preventDefault();
      k.cont.querySelector(`#tab-${tab}`)?.click();
    } else if (e.key === 'u') {
      e.preventDefault();
      k.cont.querySelector('[data-proximo]')?.click();
    } else if (e.key === '?') {
      e.preventDefault();
      ayudaAtajos();
    }
  };
  document.addEventListener('keydown', alTeclear);
}

/* ------------------------------ controlador ------------------------------ */

const INTERACTIVAS = {
  formulario: cargarFormulario,
  documentos: cargarAdjuntos,
  poder: cargarPoder,
  comprobaciones: cargarComprobaciones,
  revision: cargarRevision,
  seguimiento: cargarSeguimiento,
};

/** Devuelve { frag, alMontar? }: las pestañas interactivas enlazan su propio comportamiento al montarse. */
async function contenidoPestana(k, id) {
  if (id === 'resumen') return { frag: pestanaResumen(k.x) };
  if (INTERACTIVAS[id]) return INTERACTIVAS[id](k);
  const [asignaciones, decisiones, actuaciones, versiones] = await Promise.all([
    apiGet(`/expedientes/${k.x.id}/asignaciones`),
    apiGet(`/expedientes/${k.x.id}/decisiones`).catch(() => []),
    apiGet(`/expedientes/${k.x.id}/actuaciones`).catch(() => ({ items: [] })),
    apiGet(`/expedientes/${k.x.id}/versiones`).catch(() => []),
  ]);
  return {
    frag: pestanaHistorial(k.x, {
      asignaciones,
      decisiones,
      actuaciones: actuaciones.items,
      versiones,
    }),
  };
}

/** Si hay cambios sin guardar y el usuario decide quedarse, vuelve a marcar la pestaña abierta y devuelve true. */
async function guardiaRetiene(k, cont) {
  if (!k.pintado || !hayCambiosRetenidos() || (await puedeSalir())) return false;
  cont.querySelector(`#tab-${k.pintado}`)?.click();
  return true;
}

/** Título del documento y URL (?tab=) de la pestaña montada. */
function rotularPestana(k, tab) {
  document.title = `${TITULO_TAB[tab] ?? 'Expediente'} · ${k.x.codigo} · Trámites Migratorios`;
  history.replaceState(null, '', tab === 'resumen' ? globalThis.location.pathname : `?tab=${tab}`);
}

function pintar(k) {
  k.estados = estadosDeSecciones(k.x, k.extra);
  montar(
    k.cont,
    h`<div class="caso" data-tab="${k.tab}">
      <div class="caso__centinela" aria-hidden="true"></div>
      ${portada(k.x)}
      <div class="caso-grid" data-tab="${k.tab}">
        ${rail(k)}
        <section id="panel-exp" role="tabpanel" aria-labelledby="tab-${k.tab}" class="caso-main panel-datos" data-panel></section>
        <div data-lado>${lateral(k.x, k)}</div>
      </div>
    </div>`,
  );
  const lista = k.cont.querySelector('[data-tabs]');
  iniciarTabs(lista);
  lista.addEventListener('tm:tab', () =>
    k.pestana(lista.querySelector('[aria-selected="true"]').id.replace('tab-', '')),
  );
  vigilarCabecera(k);
  k.pestana(k.tab, true);
  cargarExtras(k);
}

/** El encabezado se compacta a una linea cuando el usuario baja (IntersectionObserver, sin eventos de scroll). */
function vigilarCabecera(k) {
  k.observador?.disconnect();
  const centinela = k.cont.querySelector('.caso__centinela');
  const cabecera = k.cont.querySelector('.caso-head');
  if (!centinela || !cabecera || !('IntersectionObserver' in globalThis)) return;
  k.observador = new IntersectionObserver(
    ([e]) => {
      cabecera.dataset.stuck = String(!e.isIntersecting);
    },
    { rootMargin: '-72px 0px 0px 0px', threshold: 0 },
  );
  k.observador.observe(centinela);
}

/** Datos que solo existen en otras consultas: comprobaciones y poder. Enriquecen el rail y el checklist. */
async function cargarExtras(k) {
  const id = k.x.id;
  const [comp, poder] = await Promise.all([
    apiGet(`/expedientes/${id}/verificaciones`).catch(() => null),
    apiGet(`/expedientes/${id}/puede-actuar`, { params: { fecha: hoyPanama() } }).catch(() => null),
  ]);
  if (k.x?.id !== id) return;
  k.extra = {
    comprobaciones: comp ? comp.requisitos.filter((r) => r.aplica !== false) : null,
    poder,
  };
  k.estados = estadosDeSecciones(k.x, k.extra);
  repintarMarcadores(k);
  const lado = k.cont.querySelector('[data-lado]');
  if (lado) {
    // lo que aporta la pestaña activa (p. ej. el avance del formulario) sobrevive al repintado
    const aporte = [...(lado.querySelector('[data-lado-tab]')?.childNodes ?? [])];
    montar(lado, lateral(k.x, k));
    lado.querySelector('[data-lado-tab]')?.append(...aporte);
  }
  etiquetarProximo(k); // el lateral se acaba de repintar
}

export function iniciar(raiz, ctx) {
  const id = ctx.parametros[0];
  const cont = raiz.querySelector('[data-detalle]');
  const cargar = crearCargador(cont, {
    esqueleto: esqueletoDetalle,
    titulo: 'No pudimos cargar el expediente',
    volver: { texto: 'Volver a expedientes', href: '/app/expedientes' },
  });
  const k = {
    x: null,
    cont,
    tab: ctx.consulta.get('tab') ?? ctx.ruta.tabInicial ?? 'resumen',
    pintado: '',
    limpiar: null,
    extra: { comprobaciones: null, poder: null },
    estados: {},
  };
  let turno = 0;

  k.recargar = () =>
    cargar(
      () => apiGet(`/expedientes/${id}`),
      (x) => {
        k.x = x;
        pintar(k);
      },
    );

  k.pestana = async (tab, forzar = false) => {
    if (!forzar && tab === k.pintado) return;
    if (!forzar && (await guardiaRetiene(k, cont))) return;
    k.tab = tab;
    k.pintado = tab;
    cont.querySelectorAll('[data-tab]').forEach((el) => {
      el.dataset.tab = tab;
    });
    const mio = ++turno;
    k.limpiar?.();
    k.limpiar = null;
    const panel = renovarPanel(cont);
    if (!panel) return;
    montar(panel, esqueletoLista(3));
    etiquetarProximo(k);
    // la promesa del montaje queda a mano para quien necesite el contenido (irARequisito)
    k.cargaTab = (async () => {
      try {
        const { frag, alMontar } = await contenidoPestana(k, tab);
        if (mio !== turno) return;
        montar(panel, frag);
        iniciarReveal(panel);
        compactarNotas(panel);
        k.limpiar = alMontar?.(panel) ?? null;
        rotularPestana(k, tab);
      } catch (e) {
        if (mio === turno) montar(panel, errorDeCarga(e, 'No pudimos cargar esta sección'));
      }
    })();
    return k.cargaTab;
  };

  /** Salta a una pestaña y al espacio de un requisito (Próximo paso, «Lo que falta» y preflight). */
  k.irARequisito = async (tab, requisitoId) => {
    if (tab !== k.pintado) cont.querySelector(`#tab-${tab}`)?.click();
    await k.cargaTab;
    if (k.pintado !== tab) return; // el usuario no quiso salir (guardia) o cambió de pestaña
    const el = document.getElementById(`requisito-${requisitoId}`);
    if (!el) return;
    el.scrollIntoView({ block: 'center', behavior: movimientoReducido() ? 'auto' : 'smooth' });
    el.dataset.resalte = 'true';
    setTimeout(() => delete el.dataset.resalte, 1600);
    el.querySelector('input[type="file"], button, [href]')?.focus({ preventScroll: true });
  };

  k.irADocumento = (requisitoId) => k.irARequisito('documentos', requisitoId);

  cont.addEventListener('click', (ev) => {
    const t = ev.target instanceof Element ? ev.target : null;
    const accion = t?.closest('[data-accion]');
    if (accion) ACCIONES[accion.dataset.accion](k).catch((e) => manejarError(e));
    const ir = t?.closest('[data-ir]');
    if (ir?.dataset.req) k.irARequisito(ir.dataset.ir, ir.dataset.req);
    else if (ir) {
      cont.querySelector(`#tab-${ir.dataset.ir}`)?.click();
      globalThis.scrollTo({ top: 0, behavior: movimientoReducido() ? 'auto' : 'smooth' });
    }
    const copiar = t?.closest('[data-copiar]');
    if (copiar) {
      navigator.clipboard
        ?.writeText(copiar.dataset.copiar)
        .then(() =>
          toast({ titulo: 'Código copiado', texto: copiar.dataset.copiar, tono: 'success' }),
        )
        .catch(() => {});
    }
    if (t?.closest('[data-reintentar]') && k.x) k.pestana(k.tab, true);
  });
  k.recargar();
  atajos(k);
}
