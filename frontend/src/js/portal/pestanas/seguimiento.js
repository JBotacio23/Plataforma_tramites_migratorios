// Pestaña Seguimiento SNM (SNM-01/02): cronología de actuaciones registradas a mano. Registrar no es enviar al SNM.
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet } from '../../core/api.js';
import { formatearCita, formatearFechaHora } from '../../core/format.js';
import { h } from '../../core/html.js';
import { postIdempotente } from '../../core/idempotencia.js';
import { icono } from '../../core/iconos.js';
import { hoyPanama } from '../dominio.js';
import { vacioIlustrado } from '../ui.js';
import { abrirSubsanacion } from './revision-caso.js';
import { veredicto } from './poder-vistas.js';

const TIPOS = {
  PRESENTACION: {
    texto: 'Presentación registrada',
    corto: 'Registrar presentación',
    icono: 'flag',
    ayuda:
      'Anota que presentaste el trámite ante el SNM fuera de esta plataforma. La plataforma no presenta ni envía nada.',
    referencia: true,
  },
  EN_TRAMITE: {
    texto: 'En trámite',
    corto: 'Marcar en trámite',
    icono: 'route',
    ayuda: 'El SNM confirmó que el trámite está en curso.',
  },
  CITA: {
    texto: 'Cita',
    corto: 'Registrar cita',
    icono: 'calendar',
    ayuda: 'Una cita futura aparecerá en la agenda con su hora de Panamá.',
  },
  NOTIFICACION: {
    texto: 'Notificación del SNM',
    corto: 'Registrar notificación',
    icono: 'mail',
    ayuda: 'Anota una notificación recibida; si exige subsanar, márcalo.',
    referencia: true,
  },
  RESOLUCION_FAVORABLE: {
    texto: 'Resolución favorable',
    corto: 'Resolución favorable',
    icono: 'check-circle',
    ayuda: 'Anota la resolución favorable emitida por el SNM.',
    referencia: true,
  },
  RESOLUCION_DESFAVORABLE: {
    texto: 'Resolución desfavorable',
    corto: 'Resolución desfavorable',
    icono: 'x-circle',
    ayuda: 'Anota la resolución desfavorable emitida por el SNM.',
    referencia: true,
  },
  CIERRE: {
    texto: 'Cierre del expediente',
    corto: 'Cerrar expediente',
    icono: 'lock',
    ayuda: 'Cierra el seguimiento. Después no se admiten más actuaciones.',
  },
};

const TONO = {
  PRESENTACION: 'info',
  EN_TRAMITE: 'info',
  CITA: 'violet',
  NOTIFICACION: 'warning',
  RESOLUCION_FAVORABLE: 'success',
  RESOLUCION_DESFAVORABLE: 'danger',
  CIERRE: 'neutral',
};

/* ------------------------------ marcado ------------------------------ */

function itemTimeline(a, i) {
  const t = TIPOS[a.tipo] ?? { texto: a.etiqueta, icono: 'history' };
  return h`<li class="snm-item" data-tipo="${a.tipo}" data-tono="${TONO[a.tipo] ?? 'neutral'}" data-reveal="soft" style="--i: ${Math.min(i, 6)}">
    <span class="snm-item__nodo">${icono(t.icono, 'i--sm')}</span>
    <div class="snm-item__cuerpo">
      <div class="snm-item__top"><strong>${a.etiqueta ?? t.texto}</strong>
        ${a.requiereSubsanacion ? h`<span class="chip chip--sm" data-tone="danger">${icono('alert', 'i--sm')}<span>Exige subsanar</span></span>` : ''}
        <span class="chip chip--sm" data-tone="neutral"><span>Versión ${a.versionNumero}</span></span></div>
      <span class="historial__meta">${formatearFechaHora(a.fechaEfectiva)} (hora de Panamá) · registrada por ${a.registradaPor?.nombre ?? '—'}</span>
      <dl class="snm-item__datos">
        ${a.referencia ? h`<div><dt>Referencia del SNM</dt><dd class="mono">${a.referencia}</dd></div>` : ''}
        ${a.fechaCita ? h`<div><dt>Cita</dt><dd>${formatearCita(a.fechaCita)}</dd></div>` : ''}
        ${a.detalle ? h`<div><dt>Detalle</dt><dd>${a.detalle}</dd></div>` : ''}
        <div><dt>Seguimiento resultante</dt><dd>${chipEstadoSeguro(a.seguimientoResultante)}</dd></div>
      </dl>
      <small class="text-3">Anotada el ${formatearFechaHora(a.registradaEn)}</small>
    </div>
  </li>`;
}

function estadoActual(d) {
  return h`<section class="panel" aria-labelledby="h-snm">
    <div class="panel__head"><h2 id="h-snm">Seguimiento ante el SNM</h2>
      ${d.cerrado ? h`<span class="chip" data-tone="neutral">${icono('lock', 'i--sm')}<span>Cerrado</span></span>` : ''}</div>
    <div class="doble-estado">
      <div class="estado-caja"><span>Fase de preparación</span>${chipEstadoSeguro(d.fase)}</div>
      <div class="estado-caja"><span>Seguimiento SNM</span>${chipEstadoSeguro(d.seguimiento)}</div>
    </div>
    <p class="banner" role="note" data-testid="nota-snm">${icono('shield')}<span><strong>Registrar no es enviar.</strong> ${d.nota}</span></p>
  </section>`;
}

/**
 * Tener poder y poder registrar en esta fase son cosas distintas: con poder vigente en un borrador
 * la actuación espera a «Listo para presentar», no falta el poder.
 */
export function estadoActuar(conPoder, puede) {
  if (!conPoder) return { tono: 'danger', icono: 'x-circle', texto: 'Sin poder vigente' };
  if (!puede)
    return {
      tono: 'neutral',
      icono: 'clock',
      texto: 'Poder vigente · espera a «Listo para presentar»',
    };
  return { tono: 'success', icono: 'check-circle', texto: 'Con poder vigente' };
}

function chipActuar(conPoder, puede) {
  const e = estadoActuar(conPoder, puede);
  return h`<span class="chip" data-tone="${e.tono}">${icono(e.icono, 'i--sm')}<span>${e.texto}</span></span>`;
}

function panelRegistrar(d) {
  if (d.cerrado) {
    return h`<section class="panel" aria-labelledby="h-reg"><div class="panel__head"><h2 id="h-reg">Registrar actuación</h2></div>
      <p class="note">${icono('lock', 'i--sm')}<span>El expediente está cerrado: no se admiten más actuaciones.</span></p></section>`;
  }
  const esResponsable = Boolean(d.puedeActuar); // el servidor solo lo envía al responsable
  if (!esResponsable) {
    return h`<section class="panel" aria-labelledby="h-reg"><div class="panel__head"><h2 id="h-reg">Registrar actuación</h2></div>
      <p class="note">${icono('lock', 'i--sm')}<span>Solo el abogado responsable registra actuaciones. Tú puedes consultar la cronología.</span></p></section>`;
  }
  const pa = d.puedeActuar;
  const conPoder = Boolean(pa?.puede);
  const puede = conPoder && d.puedeRegistrar !== false;
  const hay = d.siguientes.length > 0;
  return h`<section class="panel" aria-labelledby="h-reg" data-puede="${String(puede)}">
    <div class="panel__head"><h2 id="h-reg">Registrar actuación</h2>${chipActuar(conPoder, puede)}</div>
    ${pa && !conPoder ? veredicto({ puede: false, motivos: pa.motivos ?? [] }, '') : ''}
    ${
      hay
        ? h`<p class="text-2">Según el estado actual, puedes registrar:</p>
      <div class="snm-siguientes" role="group" aria-label="Actuaciones permitidas">${d.siguientes.map((t) => h`<button class="btn ${puede ? 'btn--secondary' : 'btn--ghost'} btn--sm" type="button" data-registrar="${t}" ${puede ? '' : h`disabled`}>${icono(TIPOS[t]?.icono ?? 'plus', 'i--sm')}${TIPOS[t]?.corto ?? t}</button>`)}</div>`
        : h`<p class="text-2">No hay actuaciones disponibles en este estado.</p>`
    }
    ${
      d.seguimiento === 'NO_PRESENTADO' && d.fase !== 'LISTO_PARA_PRESENTAR'
        ? h`<p class="note">${icono('info', 'i--sm')}<span>La presentación se puede registrar cuando el expediente esté aprobado y «Listo para presentar».</span></p>`
        : ''
    }
    <p class="note">${icono('info', 'i--sm')}<span>Preparar y remitir se puede con el poder en revisión; actuar ante el SNM exige poder aprobado y vigente.</span></p>
  </section>`;
}

function avisoSubsanacion(d) {
  if (!d.subsanacionSolicitada) return '';
  return h`<section class="panel accion-panel" data-tono="danger" aria-labelledby="h-sub-snm">
    <div class="panel__head"><h2 id="h-sub-snm">El SNM pidió subsanar</h2>${chipEstadoSeguro('REQUIERE_SUBSANACION')}</div>
    <p class="text-2">Una notificación registrada exige corregir documentos. La versión presentada se conserva y el seguimiento no cambia; abre una subsanación para preparar la corrección.</p>
    ${d.puedeActuar ? h`<div class="hero__acciones"><button class="btn btn--primary" type="button" data-subsanar>${icono('refresh')}Abrir subsanación</button></div>` : ''}
  </section>`;
}

/* ------------------------------ diálogo ------------------------------ */

function cuerpoDialogo(tipo) {
  const t = TIPOS[tipo];
  const hoy = hoyPanama();
  return h`<p class="banner" role="note">${icono('shield')}<span>${t.ayuda} <strong>No se envía nada al SNM.</strong></span></p>
    ${
      tipo === 'CITA'
        ? h`<div class="field"><label class="field__label" for="sn-cita">Fecha y hora de la cita (hora de Panamá)</label><input class="input" id="sn-cita" name="fechaCita" type="datetime-local" data-validate="requerido" required /></div>`
        : ''
    }
    <div class="field"><label class="field__label" for="sn-fecha">Fecha en que ocurrió</label><input class="input" id="sn-fecha" name="fechaEfectiva" type="date" max="${hoy}" value="${hoy}" data-validate="requerido" required /><p class="field__hint">No puede ser futura ni anterior a la última actuación.</p></div>
    ${
      t.referencia
        ? h`<div class="field"><label class="field__label" for="sn-ref">Referencia del SNM (la real, del documento)</label><input class="input" id="sn-ref" name="referencia" type="text" maxlength="120" data-validate="requerido" required placeholder="N.º de registro o de notificación" /></div>`
        : ''
    }
    ${
      tipo === 'NOTIFICACION'
        ? h`<label class="check"><input type="checkbox" name="requiereSubsanacion" /><span>La notificación exige subsanar (corregir o completar documentos)</span></label>`
        : ''
    }
    <div class="field"><label class="field__label" for="sn-det">Detalle (opcional)</label><textarea class="textarea" id="sn-det" name="detalle" rows="2" maxlength="500"></textarea></div>`;
}

function cargaDe(tipo, form, revision) {
  const v = (n) => form.elements.namedItem(n)?.value.trim();
  const cuerpo = { tipo, fechaEfectiva: v('fechaEfectiva'), revision };
  if (v('referencia')) cuerpo.referencia = v('referencia');
  if (v('detalle')) cuerpo.detalle = v('detalle');
  if (tipo === 'CITA') cuerpo.fechaCita = `${v('fechaCita')}:00-05:00`;
  if (tipo === 'NOTIFICACION' && form.elements.namedItem('requiereSubsanacion').checked) {
    cuerpo.requiereSubsanacion = true;
  }
  return cuerpo;
}

async function registrar(k, d, tipo) {
  const t = TIPOS[tipo];
  const ok = await abrirDialogo({
    titulo: t.corto,
    descripcion: `${k.x.codigo} · ${k.x.clienteNombre}`,
    confirmar: 'Anotar en el expediente',
    cuerpo: cuerpoDialogo(tipo),
    alEnviar: async (form) => {
      try {
        return await postIdempotente(
          `actuacion:${k.x.id}`,
          `/expedientes/${k.x.id}/actuaciones`,
          cargaDe(tipo, form, d.revision),
        );
      } catch (e) {
        if (e instanceof ApiError && e.codigo === 'CONFLICTO_REVISION') k.recargar();
        throw e;
      }
    },
  });
  if (ok) {
    toast({
      titulo: `${t.texto} anotada`,
      texto: 'Quedó en la cronología. No se envió nada al SNM.',
      tono: 'success',
    });
    k.recargar();
  }
}

/* ------------------------------ carga ------------------------------ */

/** @param {any} k controlador del expediente */
export async function cargar(k) {
  const d = await apiGet(`/expedientes/${k.x.id}/actuaciones`);
  const frag = h`<div class="stack" style="--stack: 1.1rem">
    ${estadoActual(d)}
    ${avisoSubsanacion(d)}
    ${panelRegistrar(d)}
    <section class="panel" aria-labelledby="h-cron">
      <div class="panel__head"><h2 id="h-cron">Cronología de actuaciones</h2><span class="chip" data-tone="neutral"><span>${d.items.length}</span></span></div>
      ${
        d.items.length
          ? h`<ol class="snm-timeline" aria-label="Cronología del seguimiento">${d.items.map(itemTimeline)}</ol>
             <p class="note">${icono('history', 'i--sm')}<span>Orden cronológico: muestra quién anotó cada hecho y cuándo. No es una asignación.</span></p>`
          : vacioIlustrado({
              icono: 'flag',
              titulo: 'Sin actuaciones registradas',
              texto:
                'Cuando el expediente esté listo y presentes el trámite ante el SNM, anótalo aquí. La plataforma no presenta por ti.',
            })
      }
    </section>
  </div>`;
  return {
    frag,
    alMontar(panel) {
      panel.addEventListener('click', (ev) => {
        const t = ev.target instanceof Element ? ev.target : null;
        const reg = t?.closest('[data-registrar]');
        if (reg) registrar(k, d, reg.dataset.registrar).catch((e) => manejarError(e));
        if (t?.closest('[data-subsanar]')) abrirSubsanacion(k).catch((e) => manejarError(e));
      });
    },
  };
}
