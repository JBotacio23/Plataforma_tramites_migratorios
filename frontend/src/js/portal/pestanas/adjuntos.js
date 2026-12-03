// Pestaña Documentos del expediente (DOC-01..05, 08, 10): un espacio por requisito, subida, reutilización y paquete ZIP.
import { abrirDialogo, confirmarSensible } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { iniciarSubida, zonaSubida } from '../../components/subida.js';
import { toast } from '../../components/toast.js';
import { apiDelete, apiDescargar, apiGet, apiPost, apiSubir } from '../../core/api.js';
import { formatearFecha, formatearFechaHora } from '../../core/format.js';
import { h } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { limitesDocumentos } from '../datos.js';
import { botonDescarga, chipsDeArchivo, enlazarDescargas, metaArchivo } from '../documentos-ui.js';
import { textoLimites } from '../../components/subida.js';

/* ------------------------------ marcado ------------------------------ */

function chipOrigen(a) {
  return a.origen === 'REUTILIZADO'
    ? h`<span class="chip chip--sm" data-tone="violet">${icono('refresh', 'i--sm')}<span>Reutilizado</span></span>`
    : '';
}

function historialDe(r) {
  if (!r.historial?.length) return '';
  return h`<details class="hist-doc">
    <summary>${icono('history', 'i--sm')}Versiones anteriores (${r.historial.length})</summary>
    <ul>${r.historial.map((v) => h`<li><span class="hist-doc__n">${v.nombreOriginal}</span><small>versión ${v.versionDoc} · ${formatearFechaHora(v.creadoEn)}</small>${chipEstadoSeguro(v.estado)}</li>`)}</ul>
  </details>`;
}

function archivoActual(a, editable) {
  const ruta = `/adjuntos/${a.id}/contenido`;
  return h`<div class="archivo" data-adjunto="${a.id}">
    <span class="orb orb--sm">${icono('doc', 'i--sm')}</span>
    <span class="archivo__txt">
      <strong>${a.nombreOriginal}</strong>
      <small>${metaArchivo(a)}</small>
    </span>
    <span class="archivo__chips">${chipsDeArchivo(a)}${chipOrigen(a)}${a.estado === 'EN_REVISION' || a.estado === 'ACEPTADO' || a.estado === 'OBSERVADO' ? chipEstadoSeguro(a.estado) : ''}</span>
    <span class="archivo__acciones">
      ${botonDescarga(ruta, a.nombreOriginal, a)}
      ${editable ? h`<button class="btn btn--ghost btn--sm" type="button" data-reemplazar="${a.id}">${icono('refresh', 'i--sm')}Reemplazar</button><button class="btn btn--ghost btn--sm" type="button" data-retirar="${a.id}" data-nombre="${a.nombreOriginal}">${icono('trash', 'i--sm')}Retirar</button>` : ''}
    </span>
    ${a.estadoSeguridad === 'CUARENTENA' ? h`<p class="archivo__nota" data-tone="warning">${icono('shield', 'i--sm')}<span>En cuarentena, pendiente de revisión del administrador. No se puede descargar ni usar hasta entonces.</span></p>` : ''}
    ${a.estado === 'OBSERVADO' && a.observacion ? h`<p class="archivo__nota" data-tone="danger">${icono('alert', 'i--sm')}<span>Observación: ${a.observacion}</span></p>` : ''}
    ${a.dejoDeAplicar ? h`<p class="archivo__nota" data-tone="neutral">${icono('info', 'i--sm')}<span>Este requisito dejó de aplicar según las respuestas del formulario; el archivo se conserva.</span></p>` : ''}
    ${a.vencido ? h`<p class="archivo__nota" data-tone="danger">${icono('clock', 'i--sm')}<span>Venció el ${formatearFecha(a.venceEn)}. Sube uno vigente.</span></p>` : ''}
  </div>`;
}

function vacioRequisito(r, editable) {
  if (!editable) {
    return h`<p class="text-2 req-doc__vacio">Todavía no hay archivo para este requisito.</p>`;
  }
  return h`<div class="req-doc__subida">
    ${zonaSubida({ id: `up-${r.requisitoId}`, titulo: 'Arrastra el archivo aquí', vigencia: r.exigeVigencia, compacta: true })}
    <div class="req-doc__alt">
      <span class="text-3">¿Ya lo subiste para este cliente?</span>
      <button class="btn btn--secondary btn--sm" type="button" data-reutilizar="${r.requisitoId}" data-tipo="${r.tipoDocumento ?? ''}" data-nombre="${r.nombre}">${icono('swap', 'i--sm')}Reutilizar un documento vigente</button>
    </div>
  </div>`;
}

function tarjetaRequisito(r, editable) {
  const a = r.adjunto;
  return h`<article class="panel req-doc" id="requisito-${r.requisitoId}" data-req-doc="${r.requisitoId}" data-aplica="${String(r.aplica)}" data-reveal="soft">
    <header class="req-doc__cab">
      <span class="orb">${icono('doc', 'i--sm')}</span>
      <div class="req-doc__titulo"><h3>${r.nombre}</h3><small>${r.obligatorio ? 'Obligatorio' : 'Opcional'}${r.exigeVigencia ? ' · exige vigencia' : ''}</small></div>
      ${chipEstadoSeguro(r.aplica === false ? 'NO_APLICA' : r.estado)}
    </header>
    ${r.aplica === false ? h`<p class="text-2 req-doc__vacio">No aplica según las respuestas actuales del formulario.</p>` : ''}
    ${r.aplica !== false && a ? archivoActual(a, editable) : ''}
    ${r.aplica !== false && a && editable ? h`<div class="req-doc__reemplazo" data-zona-reemplazo="${a.id}" hidden>${zonaSubida({ id: `re-${a.id}`, titulo: 'Arrastra la nueva versión aquí', vigencia: r.exigeVigencia, compacta: true })}</div>` : ''}
    ${r.aplica !== false && !a ? vacioRequisito(r, editable) : ''}
    ${historialDe(r)}
  </article>`;
}

function resumen(adj, limites, editable) {
  const docs = adj.requisitos.filter((r) => r.aplica !== false);
  const obl = docs.filter((r) => r.obligatorio);
  const hechos = obl.filter((r) => r.adjunto && r.adjunto.estadoSeguridad !== 'RECHAZADO').length;
  const v = obl.length ? hechos / obl.length : 1;
  return h`<section class="panel" aria-labelledby="h-docs">
    <div class="panel__head">
      <h2 id="h-docs">Documentos del expediente</h2>
      <div class="barra-pestana__acc">
        <span class="chip chip--sello" data-tone="warning" title="El paquete es para revisión interna: el portal no envía nada al SNM">${icono('stamp', 'i--sm')}<span>NO ENVIADO AL SNM</span></span>
        <button class="btn btn--secondary btn--sm" type="button" data-paquete>${icono('download', 'i--sm')}Generar paquete ZIP</button>
      </div>
    </div>
    <div class="progreso-linea">
      <div class="progreso-linea__txt"><span>Documentos obligatorios aportados</span><b>${hechos} de ${obl.length}</b></div>
      <div class="progress" role="progressbar" aria-valuemin="0" aria-valuemax="${obl.length}" aria-valuenow="${hechos}" aria-label="Documentos obligatorios aportados"><i style="--v: ${v.toFixed(3)}"></i></div>
    </div>
    <p class="field__hint">${textoLimites(limites)}. Revisamos el contenido real de cada archivo. ${editable ? `Borrador editable, versión ${adj.versionNumero}.` : `Versión ${adj.versionNumero} ${adj.versionEstado.toLowerCase().replaceAll('_', ' ')}: solo lectura.`}</p>
    <p class="note">${icono('info', 'i--sm')}<span>El paquete incluye solo los archivos disponibles de la versión actual, con un índice. Un archivo en cuarentena o rechazado nunca se descarga.</span></p>
  </section>`;
}

function verificaciones(ver) {
  if (!ver?.requisitos?.length) return '';
  return h`<section class="panel" aria-labelledby="h-ver">
    <div class="panel__head"><h2 id="h-ver">Verificaciones con entidades</h2>
      <button class="btn btn--secondary btn--sm" type="button" data-ir-tab="comprobaciones">${icono('shield', 'i--sm')}Abrir Comprobaciones</button></div>
    <ul class="reqs">${ver.requisitos.map((r) => h`<li><span class="orb">${icono('shield', 'i--sm')}</span><span class="reqs__txt"><strong>${r.nombre}</strong><small>No lleva archivo: se resuelve con una consulta autorizada a ${r.entidad}${r.consulta?.sello === 'SIMULADO' ? ' · SIMULADO' : ''}</small></span>${chipEstadoSeguro(r.aplica === false ? 'NO_APLICA' : (r.estadoVisible ?? 'SIN_COMPROBAR'))}</li>`)}</ul>
  </section>`;
}

/* ------------------------------ acciones ------------------------------ */

function armarSubida(zona, limites, ruta, recargar) {
  iniciarSubida(zona, {
    limites,
    alSubir: (archivo, extra, alProgreso) => {
      const fd = new FormData();
      fd.append('archivo', archivo);
      if (extra.emitidoEn) fd.append('emitidoEn', extra.emitidoEn);
      if (extra.venceEn) fd.append('venceEn', extra.venceEn);
      return apiSubir(ruta, fd, { alProgreso });
    },
    alTerminar: recargar,
  });
}

async function reutilizar(k, boton) {
  const { reutilizar: rid, tipo, nombre } = boton.dataset;
  const docs = await apiGet(`/clientes/${k.x.clienteId}/documentos`, {
    params: { tipo: tipo || undefined, estado: 'DISPONIBLE', size: 50 },
  });
  const validos = docs.items.filter((d) => !d.vencido);
  const cuerpo = validos.length
    ? h`<fieldset class="elige-doc"><legend class="sr-only">Documentos del cliente</legend>
        ${validos.map((d, i) => h`<label class="elige-doc__op"><input type="radio" name="documentoId" value="${d.id}" ${i === 0 ? h`checked` : ''} /><span class="elige-doc__txt"><strong>${d.nombreOriginal}</strong><small>${d.tipo.nombre} · versión ${d.versionDoc}${d.venceEn ? ` · vence ${formatearFecha(d.venceEn)}` : ''}</small></span><span class="chip chip--sm" data-tone="neutral"><span>${d.usos} uso${d.usos === 1 ? '' : 's'}</span></span></label>`)}
      </fieldset>`
    : h`<div class="vacio-pestana"><span class="orb">${icono('doc')}</span><strong>No hay documentos vigentes de este tipo</strong><span>Sube uno nuevo en el espacio del requisito. Solo se reutilizan archivos disponibles, del mismo cliente y no vencidos.</span></div>`;
  const ok = await abrirDialogo({
    titulo: `Reutilizar para «${nombre}»`,
    descripcion:
      'Se vincula el mismo archivo sin volver a subirlo. El revisor lo verá como reutilizado.',
    cuerpo,
    confirmar: validos.length ? 'Reutilizar' : null,
    alEnviar: (form) =>
      apiPost(`/expedientes/${k.x.id}/requisitos/${rid}/reutilizar`, {
        documentoId: form.elements.namedItem('documentoId').value,
      }),
  });
  if (ok) {
    toast({ titulo: 'Documento reutilizado', texto: nombre, tono: 'success' });
    k.pestana('documentos', true);
  }
}

async function retirar(k, boton) {
  const si = await confirmarSensible({
    titulo: 'Retirar documento',
    mensaje: 'El archivo se retira de este requisito. Queda en el historial y puedes subir otro.',
    hechos: [
      ['Archivo', boton.dataset.nombre],
      ['Expediente', k.x.codigo],
    ],
    confirmar: 'Retirar',
  });
  if (!si) return;
  await apiDelete(`/adjuntos/${boton.dataset.retirar}`);
  toast({ titulo: 'Documento retirado', texto: boton.dataset.nombre, tono: 'success' });
  k.pestana('documentos', true);
}

async function paquete(k, boton) {
  boton.setAttribute('aria-busy', 'true');
  try {
    const r = await apiDescargar(`/expedientes/${k.x.id}/paquete`, `paquete-${k.x.codigo}.zip`);
    toast({
      titulo: 'Paquete generado',
      texto: `${r.nombre} · NO ENVIADO AL SNM`,
      tono: 'success',
    });
  } finally {
    boton.removeAttribute('aria-busy');
  }
}

/** @param {any} k controlador del expediente */
export async function cargar(k) {
  const [adj, limites, ver] = await Promise.all([
    apiGet(`/expedientes/${k.x.id}/adjuntos`),
    limitesDocumentos(),
    apiGet(`/expedientes/${k.x.id}/verificaciones`).catch(() => null),
  ]);
  const editable = adj.editable && k.x.nivel !== 'REVISOR';
  const docs = adj.requisitos.filter((r) => r.tipo === 'DOCUMENTO');
  const frag = h`<div class="stack" style="--stack: 1.1rem">
    ${resumen(adj, limites, editable)}
    <div class="req-docs">${docs.map((r) => tarjetaRequisito(r, editable))}</div>
    ${verificaciones(ver)}
  </div>`;
  return {
    frag,
    alMontar(panel) {
      const recargar = () => k.pestana('documentos', true);
      for (const r of docs) {
        if (r.aplica === false || r.adjunto || !editable) continue;
        armarSubida(
          panel.querySelector(`#up-${CSS.escape(r.requisitoId)}`).closest('[data-subida]'),
          limites,
          `/expedientes/${k.x.id}/requisitos/${r.requisitoId}/adjuntos`,
          recargar,
        );
      }
      for (const r of docs) {
        if (!r.adjunto || !editable || r.aplica === false) continue;
        const zona = panel
          .querySelector(`#re-${CSS.escape(r.adjunto.id)}`)
          ?.closest('[data-subida]');
        if (zona) armarSubida(zona, limites, `/adjuntos/${r.adjunto.id}/reemplazar`, recargar);
      }
      enlazarDescargas(panel);
      panel.addEventListener('click', (ev) => {
        const t = ev.target instanceof Element ? ev.target : null;
        if (t?.closest('[data-ir-tab]'))
          document.querySelector(`#tab-${t.closest('[data-ir-tab]').dataset.irTab}`)?.click();
        const accion = (sel, fn) => {
          const b = t?.closest(sel);
          if (b) fn(k, b).catch((e) => manejarError(e));
        };
        accion('[data-reutilizar]', reutilizar);
        accion('[data-retirar]', retirar);
        accion('[data-paquete]', paquete);
        const re = t?.closest('[data-reemplazar]');
        if (re) {
          const zona = panel.querySelector(
            `[data-zona-reemplazo="${CSS.escape(re.dataset.reemplazar)}"]`,
          );
          zona.hidden = !zona.hidden;
          re.setAttribute('aria-expanded', String(!zona.hidden));
        }
      });
    },
  };
}
