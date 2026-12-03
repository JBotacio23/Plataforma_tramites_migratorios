// Poder de representación (POD-01..07): lista con estado y vigencia, registrar, decidir como revisor independiente y revocar.
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { iniciarSubida, zonaSubida } from '../../components/subida.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet, apiPost, apiSubir } from '../../core/api.js';
import { formatearFecha, formatearFechaHora } from '../../core/format.js';
import { h } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { puede, sesion } from '../../core/sesion.js';
import { aOpciones, limitesDocumentos, selectorPersonas } from '../datos.js';
import { botonDescarga, enlazarDescargas } from '../documentos-ui.js';
import { diasEntre, hoyPanama } from '../dominio.js';
import { selector } from '../ui.js';

export const FACULTADES = Object.freeze({
  PRESENTAR_SOLICITUD: 'Presentar la solicitud',
  APORTAR_DOCUMENTOS: 'Aportar documentos',
  RECIBIR_NOTIFICACIONES: 'Recibir notificaciones',
  DESISTIR_TRAMITE: 'Desistir del trámite',
  RETIRAR_RESOLUCION: 'Retirar la resolución',
});

/* ------------------------------ lógica pura ------------------------------ */

/** Estado visible de un poder: la aprobación se matiza con la vigencia calculada por fecha. */
export function claveVisible(p) {
  if (p.estado === 'APROBADA') {
    if (p.vigencia === 'VENCIDO') return 'VENCIDO';
    if (p.vigencia === 'NO_INICIADO') return 'NO_INICIADO';
    return 'VIGENTE';
  }
  return p.estado;
}

/** Fraccion transcurrida de la vigencia y texto de lo que queda. */
export function lineaDeVigencia(p, hoy = hoyPanama()) {
  if (!p.hasta)
    return {
      fraccion: null,
      texto: p.desde ? `Desde ${formatearFecha(p.desde)}, sin fecha de término` : 'Sin fechas',
    };
  const total = diasEntre(p.desde, p.hasta);
  const corrido = diasEntre(p.desde, hoy);
  const quedan = diasEntre(hoy, p.hasta);
  const fraccion = total > 0 ? Math.min(1, Math.max(0, corrido / total)) : 1;
  let texto = `Vence en ${quedan} días`;
  if (quedan < 0) texto = `Venció hace ${Math.abs(quedan)} días`;
  else if (quedan === 0) texto = 'Vence hoy';
  return { fraccion, texto };
}

/** ¿El usuario actual registró o es el representado? Entonces no puede decidir (HU-037). */
export function esAutoaprobacion(p, usuarioId = sesion()?.usuarioId) {
  return Boolean(usuarioId) && (p.registradaPorId === usuarioId || p.abogadoId === usuarioId);
}

/* ------------------------------ marcado ------------------------------ */

function decisionesDe(p) {
  if (!p.decisiones?.length) return '';
  return h`<details class="hist-doc">
    <summary>${icono('history', 'i--sm')}Decisiones del revisor (${p.decisiones.length})</summary>
    <ul>${p.decisiones.map((d) => h`<li><span class="hist-doc__n">${d.decision === 'APROBADO' ? 'Aprobó' : d.decision === 'RECHAZADO' ? 'Rechazó' : 'Revocó'} · ${d.revisorNombre}</span><small>${formatearFechaHora(d.creadoEn)}${d.motivo ? ` · «${d.motivo}»` : ''}</small></li>`)}</ul>
  </details>`;
}

function documentoDe(p) {
  if (p.tieneDocumento && p.documentoId) {
    return h`<span class="poder__doc">${icono('doc', 'i--sm')}<span>Documento adjunto</span>${botonDescarga(`/documentos/${p.documentoId}/contenido`, `poder-${p.id.slice(0, 8)}.pdf`, { estadoSeguridad: 'DISPONIBLE' }, 'Ver')}</span>`;
  }
  if (p.tieneDocumento) {
    return h`<span class="poder__doc">${icono('doc', 'i--sm')}<span>Documento adjunto (sin permiso para descargarlo)</span></span>`;
  }
  return h`<span class="poder__doc poder__doc--falta">${icono('alert', 'i--sm')}<span>Sin documento${p.referenciaDocumental ? '' : ' ni referencia'}</span></span>`;
}

function accionesPoder(p, mostrarCliente) {
  const a = p.acciones ?? {};
  const auto = a.decidir && esAutoaprobacion(p);
  return h`<div class="poder__acciones">
    ${a.decidir ? h`<button class="btn btn--primary btn--sm" type="button" data-decidir="${p.id}" ${auto ? h`disabled aria-describedby="auto-${p.id}"` : ''}>${icono('file-check', 'i--sm')}Decidir</button>` : ''}
    ${a.adjuntarDocumento ? h`<button class="btn btn--secondary btn--sm" type="button" data-adjuntar-poder="${p.id}">${icono('upload', 'i--sm')}Adjuntar documento</button>` : ''}
    ${a.revocar ? h`<button class="btn btn--ghost btn--sm" type="button" data-revocar-poder="${p.id}">${icono('x-circle', 'i--sm')}Revocar</button>` : ''}
    ${mostrarCliente ? h`<a class="btn btn--ghost btn--sm" href="/app/clientes/${p.clienteId}?tab=poderes" data-link>Ver cliente${icono('arrow-right', 'i--sm')}</a>` : ''}
  </div>
  ${auto ? h`<p class="archivo__nota" id="auto-${p.id}" data-tone="warning">${icono('lock', 'i--sm')}<span>Registraste este poder o eres la persona representada: lo decide un revisor independiente.</span></p>` : ''}`;
}

/** Tarjeta de un poder con estado, vigencia, soporte y acciones según `acciones` del servidor. */
export function tarjetaPoder(p, { mostrarCliente = false, indice = 0 } = {}) {
  const clave = claveVisible(p);
  const v = lineaDeVigencia(p);
  return h`<article class="panel poder" data-poder="${p.id}" data-estado-poder="${clave}" data-reveal="soft" style="--i: ${Math.min(indice, 6)}">
    <header class="poder__cab">
      <span class="orb">${icono('scale', 'i--sm')}</span>
      <div class="poder__titulo">
        <h3>${mostrarCliente ? p.clienteNombre : p.alcance}</h3>
        <small>${mostrarCliente ? `${p.alcance} · ` : ''}Representante: ${p.abogadoNombre}</small>
      </div>
      <span class="poder__estado">${chipEstadoSeguro(clave)}${p.estado === 'APROBADA' ? '' : ''}</span>
    </header>
    <ul class="chips" aria-label="Facultades">${p.facultades.map((f) => h`<li class="chip" data-tone="neutral"><span>${FACULTADES[f] ?? f}</span></li>`)}<li class="chip chip--sm" data-tone="warning" title="Lista de facultades pendiente de validación legal"><span>A validar</span></li></ul>
    <div class="vigencia" ${v.fraccion === null ? h`data-sin-fin="true"` : ''}>
      <div class="vigencia__txt"><span>${formatearFecha(p.desde)}</span><b>${v.texto}</b><span>${p.hasta ? formatearFecha(p.hasta) : '∞'}</span></div>
      ${v.fraccion === null ? '' : h`<div class="progress" aria-hidden="true"><i style="--v: ${v.fraccion.toFixed(3)}"></i></div>`}
    </div>
    <div class="poder__meta">
      ${documentoDe(p)}
      ${p.referenciaDocumental ? h`<span class="poder__ref">Referencia: <span class="mono">${p.referenciaDocumental}</span></span>` : ''}
      <span class="poder__ref">Registrado por ${p.registradaPorNombre} · ${formatearFechaHora(p.registradaEn)}</span>
      ${p.motivoRevocacion ? h`<span class="poder__ref">Revocado: «${p.motivoRevocacion}»</span>` : ''}
    </div>
    ${accionesPoder(p, mostrarCliente)}
    ${decisionesDe(p)}
  </article>`;
}

export function listaPoderes(lista, opciones = {}) {
  return h`<div class="poderes">${lista.map((p, i) => tarjetaPoder(p, { ...opciones, indice: i }))}</div>`;
}

/* ------------------------------ diálogos ------------------------------ */

const REQ = h`<span class="text-3">(obligatorio)</span>`;

function camposRegistro(abogados) {
  return h`${selector({ id: 'pd-abogado', nombre: 'abogadoId', etiqueta: 'Abogado representado', opciones: aOpciones(abogados), vacio: 'El abogado titular del cliente', ayuda: 'Quien actúa en nombre del cliente. El abogado responsable no recibe poder por estar asignado.' })}
    <div class="field"><label class="field__label" for="pd-alcance">Alcance ${REQ}</label><input class="input" id="pd-alcance" name="alcance" type="text" maxlength="200" value="Trámites migratorios del cliente" data-validate="requerido" /></div>
    <fieldset class="field facultades"><legend class="field__label">Facultades ${REQ}</legend>
      ${Object.entries(FACULTADES).map(([k, t], i) => h`<label class="check"><input type="checkbox" name="facultades" value="${k}" ${i < 2 ? h`checked` : ''} /><span>${t}</span></label>`)}
      <p class="field__hint">Lista cerrada, pendiente de validación legal. No se interpreta ley.</p>
    </fieldset>
    <div class="form-grid2">
      <div class="field"><label class="field__label" for="pd-desde">Vigente desde</label><input class="input" id="pd-desde" name="desde" type="date" value="${hoyPanama()}" /></div>
      <div class="field"><label class="field__label" for="pd-hasta">Vigente hasta <span class="text-3">(opcional)</span></label><input class="input" id="pd-hasta" name="hasta" type="date" min="${hoyPanama()}" /></div>
    </div>
    <div class="field"><label class="field__label" for="pd-ref">Referencia documental <span class="text-3">(opcional)</span></label><input class="input" id="pd-ref" name="referenciaDocumental" type="text" maxlength="120" placeholder="Número de escritura o notaría" /></div>
    <div class="field"><label class="field__label" for="pd-archivo">Documento del poder <span class="text-3">(PDF o imagen, opcional ahora)</span></label><input class="input" id="pd-archivo" name="archivo" type="file" accept="application/pdf,image/jpeg,image/png" /><p class="field__hint">Sin documento ni referencia, el revisor no podrá aprobarlo.</p></div>`;
}

function cuerpoRegistro(form) {
  const facultades = [...form.querySelectorAll('input[name="facultades"]:checked')].map(
    (i) => i.value,
  );
  if (facultades.length === 0) {
    throw new ApiError({
      status: 422,
      codigo: 'VALIDACION',
      detail: 'Elige al menos una facultad.',
    });
  }
  const v = (n) => form.elements.namedItem(n).value.trim();
  return {
    abogadoId: v('abogadoId') || undefined,
    alcance: v('alcance'),
    facultades,
    desde: v('desde') || undefined,
    hasta: v('hasta') || undefined,
    referenciaDocumental: v('referenciaDocumental') || undefined,
  };
}

/** Registra un poder (nace EN_REVISION) y, si se eligió, sube su documento. */
export async function registrarPoder({ clienteId, nombre }) {
  const abogados = await selectorPersonas({ rol: 'ABOGADO', idoneos: true });
  const resultado = await abrirDialogo({
    titulo: 'Registrar poder de representación',
    descripcion: `Cliente: ${nombre}. Nace «en revisión»: un revisor independiente lo decide. Preparar el borrador no exige poder; actuar sí.`,
    cuerpo: camposRegistro(abogados),
    confirmar: 'Registrar poder',
    ancho: '36rem',
    alEnviar: async (form) => {
      const poder = await apiPost(`/clientes/${clienteId}/poderes`, cuerpoRegistro(form));
      const archivo = form.elements.namedItem('archivo').files?.[0];
      if (!archivo) return { poder, documentoOk: null };
      try {
        const fd = new FormData();
        fd.append('archivo', archivo);
        await apiSubir(`/poderes/${poder.id}/documento`, fd);
        return { poder, documentoOk: true };
      } catch (e) {
        manejarError(e, { titulo: 'El poder se registró, pero no se pudo adjuntar el documento' });
        return { poder, documentoOk: false };
      }
    },
  });
  if (resultado) {
    toast({
      titulo: 'Poder registrado',
      texto:
        resultado.documentoOk === false
          ? 'Adjunta el documento desde su tarjeta.'
          : 'Queda en revisión independiente.',
      tono: 'success',
    });
  }
  return resultado;
}

function cuerpoDecision(p) {
  const soporte = p.tieneDocumento
    ? 'con documento adjunto'
    : p.referenciaDocumental
      ? 'solo con referencia documental'
      : 'SIN soporte';
  return h`<dl class="dialog__facts">
      <div><dt>Cliente</dt><dd>${p.clienteNombre}</dd></div>
      <div><dt>Representante</dt><dd>${p.abogadoNombre}</dd></div>
      <div><dt>Vigencia</dt><dd>${formatearFecha(p.desde)} → ${p.hasta ? formatearFecha(p.hasta) : 'sin término'}</dd></div>
      <div><dt>Soporte</dt><dd>${soporte}</dd></div>
    </dl>
    <fieldset class="field"><legend class="field__label">Decisión</legend>
      <div class="pills" role="radiogroup" aria-label="Decisión">
        <label class="pill pill--ok"><input type="radio" name="decision" value="APROBAR" checked /><span>${icono('check-circle', 'i--sm')}Aprobar</span></label>
        <label class="pill pill--no"><input type="radio" name="decision" value="RECHAZAR" /><span>${icono('x-circle', 'i--sm')}Rechazar</span></label>
      </div>
    </fieldset>
    <div class="field"><label class="field__label" for="dc-motivo">Motivo <span class="text-3" data-motivo-req>(opcional al aprobar)</span></label><textarea class="textarea" id="dc-motivo" name="motivo" rows="3" maxlength="500"></textarea></div>`;
}

/** Aprobación o rechazo por un revisor independiente (la autoaprobación está bloqueada y el servidor la rechaza). */
export async function decidirPoder(p) {
  const ok = await abrirDialogo({
    titulo: 'Decidir el poder',
    descripcion:
      'Tu decisión queda registrada con tu nombre y no se puede editar. Rechazar exige motivo.',
    cuerpo: cuerpoDecision(p),
    confirmar: 'Registrar decisión',
    alAbrir: (form) => {
      const motivo = form.elements.namedItem('motivo');
      const etiqueta = form.querySelector('[data-motivo-req]');
      form.addEventListener('change', (e) => {
        if (e.target.name !== 'decision') return;
        const rechaza = e.target.value === 'RECHAZAR';
        etiqueta.textContent = rechaza ? '(obligatorio al rechazar)' : '(opcional al aprobar)';
        motivo.dataset.validate = rechaza ? 'requerido' : '';
      });
    },
    alEnviar: (form) =>
      apiPost(`/poderes/${p.id}/decision`, {
        decision: form.elements.namedItem('decision').value,
        motivo: form.elements.namedItem('motivo').value.trim() || undefined,
        revision: p.revision,
      }),
  });
  if (ok) {
    toast({
      titulo: ok.estado === 'APROBADA' ? 'Poder aprobado' : 'Poder rechazado',
      texto: `${p.clienteNombre} · ${p.abogadoNombre}`,
      tono: ok.estado === 'APROBADA' ? 'success' : 'warning',
    });
  }
  return ok;
}

export async function revocarPoder(p) {
  const ok = await abrirDialogo({
    titulo: 'Revocar poder',
    descripcion: `${p.abogadoNombre} dejará de poder actuar por ${p.clienteNombre}. No se borra nada anterior: queda el historial.`,
    cuerpo: h`<div class="field"><label class="field__label" for="rv-pmotivo">Motivo ${REQ}</label><textarea class="textarea" id="rv-pmotivo" name="motivo" rows="3" maxlength="500" data-validate="requerido"></textarea></div>`,
    confirmar: 'Revocar poder',
    tono: 'danger',
    alEnviar: (form) =>
      apiPost(`/poderes/${p.id}/revocar`, {
        motivo: form.elements.namedItem('motivo').value.trim(),
        revision: p.revision,
      }),
  });
  if (ok) toast({ titulo: 'Poder revocado', texto: p.clienteNombre, tono: 'success' });
  return ok;
}

export async function adjuntarDocumentoPoder(p) {
  const limites = await limitesDocumentos();
  let subido = false;
  await abrirDialogo({
    titulo: 'Adjuntar documento del poder',
    descripcion: 'Solo mientras está en revisión. Se analiza por contenido y se calcula su huella.',
    confirmar: null,
    cancelar: 'Cerrar',
    cuerpo: zonaSubida({
      id: `pd-up-${p.id.slice(0, 6)}`,
      titulo: 'Arrastra el documento aquí',
      limites,
    }),
    alAbrir: (form, d) =>
      iniciarSubida(form.querySelector('[data-subida]'), {
        limites,
        alSubir: (archivo, extra, alProgreso) => {
          const fd = new FormData();
          fd.append('archivo', archivo);
          if (extra.emitidoEn) fd.append('emitidoEn', extra.emitidoEn);
          if (extra.venceEn) fd.append('venceEn', extra.venceEn);
          return apiSubir(`/poderes/${p.id}/documento`, fd, { alProgreso });
        },
        alTerminar: () => {
          subido = true;
          d.close();
        },
      }),
  });
  return subido;
}

/* ------------------------------ enlace de acciones ------------------------------ */

/**
 * Delegación de clics de las tarjetas.
 * @param {HTMLElement} raiz
 * @param {{ poderes: () => any[], alCambiar: () => void }} o
 */
export function enlazarPoderes(raiz, { poderes, alCambiar }) {
  enlazarDescargas(raiz);
  raiz.addEventListener('click', async (ev) => {
    const t = ev.target instanceof Element ? ev.target : null;
    const buscar = (atributo) => {
      const b = t?.closest(`[${atributo}]`);
      return b ? poderes().find((p) => p.id === b.getAttribute(atributo)) : null;
    };
    const acciones = [
      ['data-decidir', decidirPoder],
      ['data-revocar-poder', revocarPoder],
      ['data-adjuntar-poder', adjuntarDocumentoPoder],
    ];
    for (const [atributo, fn] of acciones) {
      const p = buscar(atributo);
      if (!p) continue;
      try {
        if (await fn(p)) alCambiar();
      } catch (e) {
        manejarError(e);
        if (
          e instanceof ApiError &&
          ['CONFLICTO_REVISION', 'PODER_NO_PENDIENTE'].includes(e.codigo)
        )
          alCambiar();
      }
    }
  });
}

/** ¿Puede esta sesión registrar poderes? (la matriz concede; el servidor decide por la relación con el cliente) */
export const puedeRegistrarPoder = () => puede('REGISTRAR_PODER');

export async function poderesDeCliente(clienteId) {
  return apiGet(`/clientes/${clienteId}/poderes`);
}
