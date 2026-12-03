// Pestaña Revisión del expediente (REV-01..09): remitir (congela), decidir documentos, preflight de aprobación, aprobar/observar, subsanación.
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstado, chipEstadoSeguro } from '../../components/estados.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet, apiPost } from '../../core/api.js';
import { formatearFechaHora } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { postIdempotente } from '../../core/idempotencia.js';
import { icono } from '../../core/iconos.js';
import { sesion } from '../../core/sesion.js';
import { botonDescarga, enlazarDescargas, huellaCorta } from '../documentos-ui.js';
import { vacioIlustrado } from '../ui.js';

export const ETIQUETA_BLOQUEO = {
  FALTANTE_DOCUMENTO: 'Falta el documento',
  DOCUMENTO_PENDIENTE: 'Documento sin aceptar',
  DOCUMENTO_OBSERVADO: 'Documento observado',
  DOCUMENTO_VENCIDO: 'Documento vencido',
  DOCUMENTO_NO_DISPONIBLE: 'Documento no disponible',
  VERIFICACION_SIN_COMPROBAR: 'Sin comprobar',
  VERIFICACION_PENDIENTE: 'Comprobación en curso',
  VERIFICACION_NEGATIVA: 'No coincide',
  VERIFICACION_DESCONOCIDA: 'Desconocido',
  VERIFICACION_SIN_CONEXION: 'Sin conexión',
  VERIFICACION_CADUCADA: 'Caducada',
  VERIFICACION_INVALIDADA: 'Invalidada',
  VERIFICACION_DESACTUALIZADA: 'Desactualizada',
  VERIFICACION_SIMULADA_EN_PRODUCCION: 'SIMULADA en producción',
  VERIFICACION_SIMULADA: 'SIMULADO',
  VERIFICACION_MANUAL: 'Manual',
};

const TIPO_DECISION = {
  APROBAR_EXPEDIENTE: { texto: 'Expediente aprobado', icono: 'check-circle' },
  OBSERVAR_EXPEDIENTE: { texto: 'Expediente observado', icono: 'alert' },
  ACEPTAR_DOCUMENTO: { texto: 'Documento aceptado', icono: 'check' },
  OBSERVAR_DOCUMENTO: { texto: 'Documento observado', icono: 'alert' },
};

const esDocumento = (codigo) => /^(FALTANTE_DOCUMENTO|DOCUMENTO_)/.test(codigo);
export const pestanaDe = (codigo) => (esDocumento(codigo) ? 'documentos' : 'comprobaciones');

/* ------------------------------ estado de la revisión ------------------------------ */

const PASOS = [
  { id: 'BORRADOR', texto: 'Preparación', icono: 'pen' },
  { id: 'REMITIDA', texto: 'Remitida y congelada', icono: 'lock' },
  { id: 'DECISION', texto: 'Decisión del revisor', icono: 'file-check' },
];

function pasoActual(estado) {
  if (estado === 'BORRADOR') return 0;
  if (estado === 'REMITIDA') return 1;
  return 2;
}

function pasosRevision(estado) {
  const a = pasoActual(estado);
  const rama = estado === 'OBSERVADA' ? 'danger' : estado === 'APROBADA' ? 'success' : '';
  return h`<ol class="rev-pasos" aria-label="Avance de la revisión" style="--p: ${a / 2}">
    ${PASOS.map((p, i) => {
      let est = 'pendiente';
      if (i < a) est = 'hecho';
      else if (i === a) est = 'actual';
      const ic = est === 'hecho' ? 'check' : p.icono;
      return h`<li data-estado="${est}" ${i === 2 && rama ? h`data-rama="${rama}"` : ''} ${est === 'actual' ? h`aria-current="step"` : ''}><span class="rev-pasos__nodo">${icono(ic, 'i--sm')}</span><span>${i === 2 && estado === 'OBSERVADA' ? 'Observada' : i === 2 && estado === 'APROBADA' ? 'Aprobada' : p.texto}</span></li>`;
    })}
  </ol>`;
}

function cadenaVersiones(versiones) {
  if (!versiones.length) return '';
  return h`<ul class="rev-versiones" aria-label="Versiones del expediente">${versiones.map(
    (v) => h`<li data-actual="${String(v.actual)}">
      <strong>Versión ${v.numero}</strong>${chipEstadoSeguro(v.estado)}
      <small>${v.origenNumero ? `Subsanación de la versión ${v.origenNumero}` : 'Versión inicial'}${v.remitidaEn ? ` · remitida ${formatearFechaHora(v.remitidaEn)}` : ''}</small>
    </li>`,
  )}</ul>`;
}

function panelEstado(k, versiones) {
  const v = k.x.versionActual;
  return h`<section class="panel" aria-labelledby="h-rev-estado">
    <div class="panel__head"><h2 id="h-rev-estado">Revisión independiente</h2>
      <span class="chip" data-tone="neutral">${icono('user', 'i--sm')}<span>${k.x.revisor ? `Revisor: ${k.x.revisor.nombre}` : 'Sin revisor asignado'}</span></span>
    </div>
    ${pasosRevision(v.estado)}
    <p class="text-2">Remitir congela el contenido de la versión para que el revisor decida sobre lo mismo que ve. La revisión la hace una persona distinta a quien prepara el caso: quien lo prepara nunca lo aprueba.</p>
    ${cadenaVersiones(versiones)}
  </section>`;
}

/* ------------------------------ preflight ------------------------------ */

export function elementosChecklist(k, pf) {
  const porReq = new Map();
  for (const b of pf.bloqueos) if (b.requisitoId) porReq.set(b.requisitoId, { tipo: 'bloqueo', b });
  for (const a of pf.advertencias) {
    if (a.requisitoId && !porReq.has(a.requisitoId))
      porReq.set(a.requisitoId, { tipo: 'aviso', b: a });
  }
  const reqs = (k.x.requisitos ?? []).filter((r) => r.aplica !== false);
  const filas = reqs.map((r) => ({ r, ...(porReq.get(r.id) ?? { tipo: 'ok', b: null }) }));
  const sueltos = pf.bloqueos.filter(
    (b) => !b.requisitoId || !reqs.some((r) => r.id === b.requisitoId),
  );
  return { filas, sueltos };
}

function filaChecklist({ r, tipo, b }) {
  const ic = { ok: 'check-circle', bloqueo: 'x-circle', aviso: 'alert' }[tipo];
  const pest = b ? pestanaDe(b.codigo) : r.tipo === 'DOCUMENTO' ? 'documentos' : 'comprobaciones';
  return h`<li class="check-item" data-tipo="${tipo}" data-codigo="${b?.codigo ?? ''}">
    <span class="check-item__marca">${icono(ic, 'i--sm')}</span>
    <span class="check-item__txt"><strong>${r.nombre}</strong>
      <small>${b ? b.mensaje : r.tipo === 'DOCUMENTO' ? 'Documento aceptado y vigente.' : 'Comprobación válida y vigente.'}</small></span>
    ${b ? h`<span class="chip chip--sm" data-tone="${tipo === 'bloqueo' ? 'danger' : 'warning'}"><span>${ETIQUETA_BLOQUEO[b.codigo] ?? b.codigo}</span></span>` : chipEstado('ACEPTADO', { textoExtra: 'En regla' })}
    ${tipo === 'ok' ? '' : h`<button class="btn btn--ghost btn--sm" type="button" data-ir-req="${r.id}" data-ir-tab="${pest}">${icono('arrow-right', 'i--sm')}Ir</button>`}
  </li>`;
}

function independencia(pf) {
  const i = pf.independencia;
  return h`<li class="check-item" data-tipo="${i.cumple ? 'ok' : 'bloqueo'}">
    <span class="check-item__marca">${icono(i.cumple ? 'check-circle' : 'x-circle', 'i--sm')}</span>
    <span class="check-item__txt"><strong>Independencia del revisor</strong><small>${i.cumple ? 'Eres el revisor asignado y no participaste en la preparación.' : (i.motivo ?? 'No cumples la regla de independencia.')}</small></span>
    ${i.cumple ? chipEstado('ACEPTADO', { textoExtra: 'Cumple' }) : h`<span class="chip chip--sm" data-tone="danger"><span>No cumple</span></span>`}
  </li>`;
}

function textosVeredicto(pf, previa) {
  const bloqueos = pf.bloqueos.length;
  const avisos = pf.advertencias.length;
  const plural = (n, uno, varios) => (n === 1 ? uno : varios);
  if (pf.puedeAprobar) {
    return {
      veredicto: 'Listo para aprobar',
      detalle: avisos
        ? `Sin bloqueos. ${avisos} ${plural(avisos, 'advertencia no bloquea', 'advertencias no bloquean')}.`
        : 'Todo está en regla.',
    };
  }
  if (previa) {
    return {
      veredicto: `Hoy bloquearían la aprobación ${bloqueos} ${plural(bloqueos, 'punto', 'puntos')}`,
      detalle:
        'Es lo que vería el revisor al aprobar. Resuélvelo antes de remitir para evitar observaciones.',
    };
  }
  return {
    veredicto: `No se puede aprobar todavía: ${bloqueos} ${plural(bloqueos, 'bloqueo', 'bloqueos')}`,
    detalle:
      'Resuélvelos o pide al responsable que los corrija; el servidor vuelve a validarlos al aprobar.',
  };
}

function preflight(k, pf, previa) {
  const { filas, sueltos } = elementosChecklist(k, pf);
  const bloqueos = pf.bloqueos.length;
  const avisos = pf.advertencias.length;
  const listo = pf.puedeAprobar;
  const titulo = previa ? 'Vista previa de la aprobación' : 'Preflight de aprobación';
  const { veredicto, detalle } = textosVeredicto(pf, previa);
  return h`<section class="panel" aria-labelledby="h-preflight" data-preflight data-listo="${String(listo)}">
    <div class="panel__head"><h2 id="h-preflight">${titulo}</h2>
      <span class="chip" data-tone="${listo ? 'success' : 'danger'}">${icono(listo ? 'check-circle' : 'x-circle', 'i--sm')}<span>${bloqueos} bloqueo${bloqueos === 1 ? '' : 's'} · ${avisos} advertencia${avisos === 1 ? '' : 's'}</span></span>
    </div>
    <div class="veredicto" data-puede="${String(listo)}" role="status">
      <span class="veredicto__sello">${icono(listo ? 'check-circle' : 'x-circle', 'i--xl')}</span>
      <div><strong>${veredicto}</strong><p>${detalle}</p></div>
    </div>
    <ul class="checklist" aria-label="Lista de verificación">
      ${previa ? '' : independencia(pf)}
      ${filas.map(filaChecklist)}
      ${sueltos.map((b) => h`<li class="check-item" data-tipo="bloqueo"><span class="check-item__marca">${icono('x-circle', 'i--sm')}</span><span class="check-item__txt"><strong>${b.requisito ?? 'Expediente'}</strong><small>${b.mensaje}</small></span></li>`)}
    </ul>
  </section>`;
}

/* ------------------------------ documentos a decidir ------------------------------ */

function filaDocumento(r, puedeDecidir) {
  const a = r.adjunto;
  if (!a) {
    return h`<li class="doc-dec" data-estado="SIN"><span class="orb orb--sm">${icono('doc', 'i--sm')}</span><span class="doc-dec__txt"><strong>${r.nombre}</strong><small>Sin archivo aportado</small></span>${chipEstadoSeguro('SIN_EVIDENCIA')}</li>`;
  }
  const pendiente = a.estado === 'EN_REVISION';
  return h`<li class="doc-dec" data-estado="${a.estado}" data-adjunto="${a.id}">
    <span class="orb orb--sm">${icono('doc', 'i--sm')}</span>
    <span class="doc-dec__txt"><strong>${r.nombre}</strong><small>${a.nombreOriginal} · <span class="mono" title="SHA-256 ${a.sha256}">${huellaCorta(a.sha256)}</span>${a.venceEn ? ` · vence ${a.venceEn}` : ''}</small></span>
    ${chipEstadoSeguro(a.estado)}${a.vencido ? chipEstadoSeguro('VENCIDO') : ''}
    <span class="doc-dec__acc">
      ${botonDescarga(`/adjuntos/${a.id}/contenido`, a.nombreOriginal, a, 'Ver')}
      ${
        puedeDecidir && pendiente
          ? h`<button class="btn btn--secondary btn--sm" type="button" data-aceptar="${a.id}" data-nombre="${r.nombre}" ${a.vencido ? h`disabled title="Un documento vencido no se acepta"` : ''}>${icono('check', 'i--sm')}Aceptar</button>
             <button class="btn btn--ghost btn--sm" type="button" data-observar-doc="${a.id}" data-nombre="${r.nombre}">${icono('alert', 'i--sm')}Observar</button>`
          : ''
      }
    </span>
  </li>`;
}

function panelDocumentos(adj, puedeDecidir) {
  const docs = adj.requisitos.filter((r) => r.tipo === 'DOCUMENTO' && r.aplica !== false);
  const pend = docs.filter((r) => r.adjunto?.estado === 'EN_REVISION').length;
  return h`<section class="panel" aria-labelledby="h-rev-docs">
    <div class="panel__head"><h2 id="h-rev-docs">Documentos de la versión</h2>
      <span class="chip" data-tone="${pend ? 'warning' : 'success'}"><span>${pend} por decidir</span></span></div>
    <ul class="docs-dec">${docs.map((r) => filaDocumento(r, puedeDecidir))}</ul>
    ${puedeDecidir ? h`<p class="note">${icono('info', 'i--sm')}<span>Cada decisión queda registrada con la huella (SHA-256) del archivo que viste. Un documento vencido no se acepta.</span></p>` : ''}
  </section>`;
}

/* ------------------------------ acciones del responsable ------------------------------ */

function bloqueRemitir(k) {
  const sinRevisor = !k.x.revisor;
  return h`<section class="panel accion-panel" aria-labelledby="h-remitir">
    <div class="panel__head"><h2 id="h-remitir">Remitir a revisión</h2>${chipEstado('BORRADOR')}</div>
    <p class="text-2">Al remitir, la versión ${k.x.versionActual.numero} pasa a <strong>REMITIDA</strong> y su contenido queda congelado: ya no se podrá editar el formulario, los documentos ni las comprobaciones. ${sinRevisor ? '' : `El revisor ${k.x.revisor.nombre} la recibirá en su bandeja.`}</p>
    ${sinRevisor ? h`<p class="banner banner--warning" role="note">${icono('alert')}<span>Falta asignar un revisor independiente para poder remitir.</span><span class="banner__acciones"><button class="btn btn--secondary btn--sm" type="button" data-accion="revisor">${icono('user-plus', 'i--sm')}Asignar revisor</button></span></p>` : ''}
    <div class="hero__acciones"><button class="btn btn--primary" type="button" data-remitir ${sinRevisor ? h`disabled` : ''}>${icono('inbox')}Remitir a revisión</button></div>
    <p class="note">${icono('info', 'i--sm')}<span>Remitir es un paso interno: no se envía nada al SNM ni a las entidades.</span></p>
  </section>`;
}

function bloqueSubsanar(k, decisiones) {
  const motivo = decisiones.find((d) => d.tipo === 'OBSERVAR_EXPEDIENTE');
  return h`<section class="panel accion-panel" data-tono="danger" aria-labelledby="h-subsanar">
    <div class="panel__head"><h2 id="h-subsanar">El revisor observó el expediente</h2>${chipEstado('OBSERVADA')}</div>
    ${motivo ? h`<blockquote class="cita-motivo"><p>${motivo.motivo}</p><footer>${motivo.revisor?.nombre ?? 'Revisor'} · ${formatearFechaHora(motivo.creadoEn)}</footer></blockquote>` : ''}
    <p class="text-2">Abre una subsanación: se crea una versión nueva vinculada a esta, con los datos, los documentos ya aceptados y las comprobaciones que siguen vigentes. Lo observado hay que volver a cargarlo. La versión observada queda en el historial.</p>
    <div class="hero__acciones"><button class="btn btn--primary" type="button" data-subsanar>${icono('refresh')}Abrir subsanación</button></div>
  </section>`;
}

function bloqueEspera(k) {
  return h`<section class="panel accion-panel" aria-labelledby="h-espera">
    <div class="panel__head"><h2 id="h-espera">En manos del revisor</h2>${chipEstado('REMITIDA')}</div>
    <p class="text-2">${k.x.revisor?.nombre ?? 'El revisor'} decide sobre la versión congelada. Recibirás un aviso cuando apruebe u observe el expediente.</p>
  </section>`;
}

function bloqueAprobada(k, pf) {
  const sim = pf.advertencias.some((a) => a.codigo === 'VERIFICACION_SIMULADA');
  return h`<section class="panel accion-panel" data-tono="success" aria-labelledby="h-aprobada">
    <div class="panel__head"><h2 id="h-aprobada">Versión aprobada</h2>${chipEstado('APROBADA')}</div>
    <p class="text-2">La versión ${k.x.versionActual.numero} fue aprobada por el revisor independiente y el expediente está listo para presentar. La presentación se registra en la pestaña Seguimiento SNM: registrar no es enviar.</p>
    ${sim && pf.bufeteDemostracion ? h`<p class="banner banner--warning" role="note">${icono('stamp')}<span><strong>Aprobación de demostración.</strong> Incluye comprobaciones SIMULADAS; en un bufete de producción esto bloquearía la aprobación.</span></p>` : ''}
  </section>`;
}

/* ------------------------------ acciones del revisor ------------------------------ */

function bloqueDecidir(pf) {
  const listo = pf.puedeAprobar;
  return h`<section class="panel accion-panel" aria-labelledby="h-decidir">
    <div class="panel__head"><h2 id="h-decidir">Tu decisión</h2>${chipEstado('REMITIDA')}</div>
    <p class="text-2">${listo ? 'No hay bloqueos: puedes aprobar. Si algo no te convence, observa el expediente con un motivo claro.' : 'Mientras haya bloqueos no puedes aprobar. Acepta u observa cada documento y, si hace falta, observa el expediente con su motivo.'}</p>
    <div class="hero__acciones">
      <button class="btn btn--primary" type="button" data-aprobar ${listo ? '' : h`disabled aria-describedby="h-preflight"`}>${icono('check-circle')}Aprobar expediente</button>
      <button class="btn btn--secondary" type="button" data-observar>${icono('alert')}Observar con motivo</button>
    </div>
    ${listo ? '' : h`<p class="note">${icono('lock', 'i--sm')}<span>«Aprobar» se habilita solo cuando el preflight no tiene bloqueos.</span></p>`}
  </section>`;
}

/* ------------------------------ historial de decisiones ------------------------------ */

function lineaDecision(d, i, nombres) {
  const t = TIPO_DECISION[d.tipo] ?? { texto: d.tipo, icono: 'history' };
  const req = d.requisitoCodigo ? (nombres.get(d.requisitoCodigo) ?? d.requisitoCodigo) : '';
  return h`<li data-tipo="${d.tipo}" data-reveal="soft" style="--i: ${Math.min(i, 6)}">
    <span class="historial__titulo">${t.texto}${req ? `: ${req}` : ''} · versión ${d.versionNumero}</span>
    <span class="historial__meta">${formatearFechaHora(d.creadoEn)} · ${d.revisor?.nombre ?? 'Revisor'}</span>
    ${d.motivo ? h`<span class="historial__motivo">${d.motivo}</span>` : ''}
    <span class="historial__meta">Evidencia <span class="mono" title="SHA-256 ${d.evidenciaHash}">${huellaCorta(d.evidenciaHash)}</span></span>
  </li>`;
}

function panelDecisiones(k, decisiones) {
  const nombres = new Map((k.x.requisitos ?? []).map((r) => [r.codigo, r.nombre]));
  return h`<section class="panel" aria-labelledby="h-decisiones">
    <div class="panel__head"><h2 id="h-decisiones">Historial de decisiones</h2><span class="chip" data-tone="neutral"><span>${decisiones.length}</span></span></div>
    ${
      decisiones.length
        ? h`<ol class="historial historial--decisiones" aria-label="Decisiones del revisor">${decisiones.map((d, i) => lineaDecision(d, i, nombres))}</ol>`
        : vacioIlustrado({
            icono: 'file-check',
            titulo: 'Sin decisiones todavía',
            texto:
              'Cuando el revisor acepte u observe documentos o el expediente, quedará aquí con la huella de lo que vio.',
          })
    }
  </section>`;
}

/* ------------------------------ acciones ------------------------------ */

async function conMensaje(k, promesa) {
  try {
    return await promesa;
  } catch (e) {
    if (e instanceof ApiError && e.codigo === 'CONFLICTO_REVISION') k.recargar();
    throw e;
  }
}

function pintarFaltantes(form, e) {
  const zona = form.querySelector('[data-faltantes]');
  const faltantes = e.extra?.faltantes ?? [];
  const campos = e.campos ?? [];
  zona.hidden = false;
  montar(
    zona,
    h`<strong>${e.detail || 'La remisión está incompleta.'}</strong>
      <ul>${faltantes.map((f) => h`<li>${f.etiqueta ?? f.clave}${f.tipo ? h` <span class="text-3">(${f.tipo === 'DOCUMENTO' ? 'documento' : f.tipo === 'VERIFICACION' ? 'comprobación' : 'dato'})</span>` : ''}</li>`)}${campos.map((c) => h`<li>${c.mensaje ?? c.campo}</li>`)}</ul>`,
  );
  zona.focus();
}

async function remitir(k) {
  const f = await apiGet(`/expedientes/${k.x.id}/formulario`);
  const revisionVersion = f.version.revision;
  const ok = await abrirDialogo({
    titulo: 'Remitir a revisión',
    descripcion: `Expediente ${k.x.codigo} · versión ${k.x.versionActual.numero}`,
    confirmar: 'Remitir y congelar',
    cuerpo: h`<p class="banner banner--warning" role="note">${icono('lock')}<span><strong>El contenido quedará congelado.</strong> No podrás editar el formulario, los documentos ni las comprobaciones de esta versión. Si el revisor observa algo, abrirás una subsanación.</span></p>
      <dl class="datos datos--compacto"><div class="dato"><dt>Revisor independiente</dt><dd>${k.x.revisor?.nombre ?? 'Sin asignar'}</dd></div><div class="dato"><dt>Responsable</dt><dd>${k.x.responsable?.nombre ?? '—'}</dd></div></dl>
      <div class="form-summary" data-faltantes role="alert" tabindex="-1" hidden></div>
      <p class="note">${icono('info', 'i--sm')}<span>Remitir es interno: no se envía nada al SNM ni a las entidades.</span></p>`,
    alEnviar: async (form) => {
      try {
        return await conMensaje(
          k,
          postIdempotente(`remitir:${k.x.id}`, `/expedientes/${k.x.id}/remitir`, {
            revision: revisionVersion,
          }),
        );
      } catch (e) {
        if (e instanceof ApiError && e.codigo === 'REMISION_INCOMPLETA') {
          pintarFaltantes(form, e);
          return false;
        }
        throw e;
      }
    },
  });
  if (ok) {
    const adv = ok.advertencias?.length
      ? ` · ${ok.advertencias.length} advertencia${ok.advertencias.length === 1 ? '' : 's'}`
      : '';
    toast({
      titulo: 'Remitido a revisión',
      texto: `Versión ${ok.versionNumero} congelada${adv}`,
      tono: 'success',
    });
    k.recargar();
  }
}

async function decidirDocumento(k, boton, aceptar) {
  const { nombre } = boton.dataset;
  const id = boton.dataset[aceptar ? 'aceptar' : 'observarDoc'];
  if (aceptar) {
    boton.setAttribute('aria-busy', 'true');
    try {
      await apiPost(`/adjuntos/${id}/aceptar`);
      toast({ titulo: 'Documento aceptado', texto: nombre, tono: 'success' });
      k.recargar();
    } finally {
      boton.removeAttribute('aria-busy');
    }
    return;
  }
  const ok = await abrirDialogo({
    titulo: `Observar documento · ${nombre}`,
    descripcion: 'El motivo le llega al responsable para que reemplace el archivo.',
    confirmar: 'Observar documento',
    tono: 'danger',
    cuerpo: campoMotivo('od-motivo', 'Motivo de la observación', 'Certificado ilegible'),
    alEnviar: (form) => apiPost(`/adjuntos/${id}/observar`, { motivo: leerMotivo(form) }),
  });
  if (ok) {
    toast({ titulo: 'Documento observado', texto: nombre, tono: 'warning' });
    k.recargar();
  }
}

function campoMotivo(id, etiqueta, ejemplo) {
  return h`<div class="field"><label class="field__label" for="${id}">${etiqueta}</label><textarea class="textarea" id="${id}" name="motivo" rows="3" maxlength="1000" data-validate="requerido" placeholder="${ejemplo}"></textarea></div>`;
}

const leerMotivo = (form) => form.elements.namedItem('motivo').value.trim();

function pintarBloqueos(e) {
  const b = e.extra?.bloqueos ?? [];
  toast({
    titulo: 'La aprobación está bloqueada',
    texto: b.length
      ? `${b.length} punto${b.length === 1 ? '' : 's'} pendiente${b.length === 1 ? '' : 's'}: ${b[0].mensaje}`
      : e.detail,
    tono: 'warning',
    duracion: 7000,
  });
}

async function aprobar(k, pf) {
  const simulado = pf.advertencias.filter((a) => a.codigo === 'VERIFICACION_SIMULADA');
  const demo = pf.bufeteDemostracion && simulado.length > 0;
  const ok = await abrirDialogo({
    titulo: 'Aprobar el expediente',
    descripcion: `${k.x.codigo} · versión ${pf.versionNumero} · ${k.x.clienteNombre}`,
    confirmar: 'Aprobar expediente',
    cuerpo: h`<p class="text-2">Tu aprobación queda registrada con la huella del contenido congelado. El expediente pasará a <strong>Listo para presentar</strong>; la presentación al SNM la registra el abogado responsable.</p>
      ${
        demo
          ? h`<div class="banner banner--warning" role="note">${icono('stamp')}<span><strong>Aprobación de DEMOSTRACIÓN.</strong> Este bufete está en modo demostración y ${simulado.length} comprobación${simulado.length === 1 ? ' es' : 'es son'} SIMULADA${simulado.length === 1 ? '' : 'S'}: ${simulado.map((s) => s.requisito).join('; ')}. La aprobación quedará marcada como de demostración.</span></div>
            <label class="check"><input type="checkbox" name="confirmaDemo" /><span>Entiendo que se aprueba con comprobaciones SIMULADAS, solo para demostración.</span></label>`
          : ''
      }`,
    alEnviar: async (form) => {
      if (demo && !form.elements.namedItem('confirmaDemo').checked) {
        throw new ApiError({
          status: 422,
          codigo: 'CONFIRMACION_REQUERIDA',
          detail: 'Confirma que entiendes que la aprobación usa comprobaciones SIMULADAS.',
        });
      }
      try {
        return await conMensaje(
          k,
          postIdempotente(`aprobar:${k.x.id}`, `/expedientes/${k.x.id}/aprobar`, {
            revision: k.x.revision,
          }),
        );
      } catch (e) {
        if (e instanceof ApiError && e.codigo === 'APROBACION_BLOQUEADA') {
          pintarBloqueos(e);
          k.recargar();
          return true;
        }
        throw e;
      }
    },
  });
  if (ok?.versionEstado === 'APROBADA') {
    toast({
      titulo: ok.aprobacionDemostracion ? 'Aprobado · demostración' : 'Expediente aprobado',
      texto: `${ok.codigo} listo para presentar`,
      tono: 'success',
    });
  }
  if (ok) k.recargar();
}

async function observar(k) {
  const ok = await abrirDialogo({
    titulo: 'Observar el expediente',
    descripcion: `${k.x.codigo} · el responsable podrá abrir una subsanación.`,
    confirmar: 'Observar expediente',
    tono: 'danger',
    cuerpo: campoMotivo(
      'ob-motivo',
      'Motivo (lo verá el responsable)',
      'Reemplace el certificado de antecedentes',
    ),
    alEnviar: (form) =>
      conMensaje(
        k,
        postIdempotente(`observar:${k.x.id}`, `/expedientes/${k.x.id}/observar`, {
          motivo: leerMotivo(form),
          revision: k.x.revision,
        }),
      ),
  });
  if (ok) {
    toast({
      titulo: 'Expediente observado',
      texto: 'Quedó en «Requiere subsanación»',
      tono: 'warning',
    });
    k.recargar();
  }
}

/** REV-08: también lo usa la pestaña Seguimiento cuando el SNM pide subsanar. */
export async function abrirSubsanacion(k) {
  const ok = await abrirDialogo({
    titulo: 'Abrir subsanación',
    descripcion: `${k.x.codigo} · se crea una versión nueva vinculada a la actual.`,
    confirmar: 'Abrir subsanación',
    cuerpo: h`<p class="text-2">Se copian los datos, los documentos ya aceptados (como reutilizados) y las comprobaciones «Coincide» que siguen vigentes. Lo observado hay que volver a cargarlo. La versión actual no se pierde: queda enlazada como origen.</p>`,
    alEnviar: () =>
      conMensaje(
        k,
        postIdempotente(`subsanar:${k.x.id}`, `/expedientes/${k.x.id}/subsanacion`, {
          revision: k.x.revision,
        }),
      ),
  });
  if (ok) {
    toast({
      titulo: `Subsanación abierta · versión ${ok.numero}`,
      texto: `${ok.adjuntosCopiados} documentos y ${ok.comprobacionesCopiadas} comprobaciones copiados`,
      tono: 'success',
    });
    k.recargar();
  }
  return ok;
}

/* ------------------------------ carga ------------------------------ */

const intentar = (p) => p.then((v) => v).catch(() => null);

function bloqueAccion({ k, estado, esRevisor, esResponsable, pf, decisiones }) {
  if (estado === 'BORRADOR') return esResponsable ? bloqueRemitir(k) : '';
  if (estado === 'OBSERVADA') return bloqueSubsanar(k, decisiones);
  if (estado === 'REMITIDA') return esRevisor && pf ? bloqueDecidir(pf) : bloqueEspera(k);
  if (estado === 'APROBADA' && pf) return bloqueAprobada(k, pf);
  return '';
}

/** @param {any} k controlador del expediente */
export async function cargar(k) {
  const estado = k.x.versionActual?.estado;
  const uid = sesion()?.usuarioId;
  const esRevisor = k.x.nivel === 'REVISOR';
  const esResponsable = Boolean(uid) && k.x.responsable?.id === uid;
  const [versiones, decisiones, pf, adj] = await Promise.all([
    apiGet(`/expedientes/${k.x.id}/versiones`),
    apiGet(`/expedientes/${k.x.id}/decisiones`),
    intentar(apiGet(`/expedientes/${k.x.id}/preflight-aprobacion`)),
    estado === 'BORRADOR' && !esRevisor
      ? Promise.resolve(null)
      : intentar(apiGet(`/expedientes/${k.x.id}/adjuntos`)),
  ]);
  const remitida = estado === 'REMITIDA';
  const puedeDecidir = esRevisor && remitida;

  const accion = bloqueAccion({ k, estado, esRevisor, esResponsable, pf, decisiones });

  const frag = h`<div class="stack" style="--stack: 1.1rem">
    ${panelEstado(k, versiones)}
    ${accion}
    ${adj && estado !== 'BORRADOR' ? panelDocumentos(adj, puedeDecidir) : ''}
    ${pf && estado !== 'APROBADA' ? preflight(k, pf, estado === 'BORRADOR') : ''}
    ${panelDecisiones(k, decisiones)}
  </div>`;

  return {
    frag,
    alMontar(panel) {
      enlazarDescargas(panel);
      panel.addEventListener('click', (ev) => {
        const t = ev.target instanceof Element ? ev.target : null;
        const accionar = (sel, fn) => {
          const b = t?.closest(sel);
          if (b) fn(b).catch((e) => manejarError(e));
        };
        accionar('[data-remitir]', () => remitir(k));
        accionar('[data-subsanar]', () => abrirSubsanacion(k));
        accionar('[data-aprobar]', () => aprobar(k, pf));
        accionar('[data-observar]', () => observar(k));
        accionar('[data-aceptar]', (b) => decidirDocumento(k, b, true));
        accionar('[data-observar-doc]', (b) => decidirDocumento(k, b, false));
        const ir = t?.closest('[data-ir-req]');
        if (ir) k.irARequisito(ir.dataset.irTab, ir.dataset.irReq);
      });
    },
  };
}
