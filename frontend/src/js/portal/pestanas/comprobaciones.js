// Pestaña Comprobaciones del expediente (VER-01..07): TE / CSS / RP con resultado explícito. null nunca es «No coincide».
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstado, chipEstadoSeguro } from '../../components/estados.js';
import { ayuda, menuAcciones } from '../../components/popovers.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet, textoEspera } from '../../core/api.js';
import { formatearFecha, formatearFechaHora } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { postIdempotente } from '../../core/idempotencia.js';
import { icono } from '../../core/iconos.js';
import { registrar as registrarAutorizacion } from './autorizaciones.js';
import { vacioIlustrado } from '../ui.js';

const ENTIDADES = {
  TE: 'Tribunal Electoral',
  CSS: 'Caja de Seguro Social',
  RP: 'Registro Público',
};

const EXPLICA = {
  COINCIDE: 'La entidad confirmó que los datos coinciden.',
  NO_COINCIDE:
    'La entidad respondió y los datos no coinciden. Corrige el dato en el formulario o registra una comprobación manual con su evidencia.',
  DESCONOCIDO:
    'La entidad no dio una respuesta concluyente. Esto no significa «No coincide»: reintenta o registra una comprobación manual.',
  SIN_CONEXION:
    'No hubo respuesta (red, tiempo agotado, límite o credenciales). Esto no significa «No coincide»: reintenta más tarde o registra una comprobación manual.',
  CADUCADA: 'La vigencia de la respuesta venció. Vuelve a comprobar antes de aprobar.',
  INVALIDADA: 'Cambió un dato transmitido a la entidad. Vuelve a comprobar.',
  PENDIENTE: 'La consulta está en curso.',
  SIN_COMPROBAR: 'Todavía no se ha consultado este requisito.',
};

const MOTIVOS = {
  VERSION_NO_EDITABLE: 'La versión ya no es un borrador: sus comprobaciones están congeladas.',
  SIN_PERMISO: 'Tu relación con este caso no incluye ejecutar comprobaciones.',
  REQUISITO_NO_APLICA: 'Este requisito no aplica según las respuestas del formulario.',
  SIN_AUTORIZACION_CONSULTA:
    'Falta una autorización de consulta vigente del cliente para esta entidad.',
  CAMPOS_EXIGIDOS_FALTANTES:
    'Faltan datos del formulario que la entidad necesita para poder consultar.',
};

const RESULTADO_TECNICO = {
  OK: 'Respuesta válida',
  TIMEOUT: 'Tiempo agotado',
  ERROR_RED: 'Error de red',
  SIN_CONTRATO: 'Sin contrato con la entidad',
  LIMITE_PROVEEDOR: 'Límite de consultas alcanzado',
  NO_AUTORIZADO: 'Credenciales o autorización rechazadas',
};

const ESTADO_TXT = {
  COINCIDE: 'Coincide',
  NO_COINCIDE: 'No coincide',
  DESCONOCIDO: 'Desconocido',
  SIN_CONEXION: 'Sin conexión',
  CADUCADA: 'Caducada',
};

/* ------------------------------ marcado ------------------------------ */

function chipSello(sello) {
  if (sello === 'SIMULADO') {
    return h`<span class="chip chip--sello" data-tone="info" title="Respuesta de un adaptador de demostración, no de la entidad real">${icono('stamp', 'i--sm')}<span>SIMULADO</span></span>`;
  }
  if (sello === 'MANUAL') {
    return h`<span class="chip" data-tone="violet" title="Registrada por una persona con su evidencia">${icono('pen', 'i--sm')}<span>Manual</span></span>`;
  }
  return '';
}

function tonoIntegracion(i) {
  if (i.sinConexion) return ['neutral', 'wifi-off'];
  return i.simulado ? ['info', 'stamp'] : ['success', 'plug'];
}

function integracion(i) {
  const [tono, icon] = tonoIntegracion(i);
  return h`<li class="integ" data-modo="${i.modo}">
    <span class="integ__sigla">${i.entidad}</span>
    <span class="integ__txt"><strong>${i.nombre}</strong><small>Vigencia de la respuesta: ${i.vigenciaDias} días</small></span>
    ${i.simulado && !i.sinConexion ? h`<span class="integ__modo">Adaptador de demostración</span>` : h`<span class="chip" data-tone="${tono}">${icono(icon, 'i--sm')}<span>${i.etiqueta}</span></span>`}
  </li>`;
}

function bannerIntegraciones(lista) {
  const sim = lista.filter((i) => i.simulado).map((i) => i.entidad);
  const sin = lista.filter((i) => i.sinConexion).map((i) => i.entidad);
  const partes = [];
  if (sim.length) {
    partes.push(
      h`<p class="banner banner--warning" role="note">${icono('stamp')}<span><strong>Modo demostración: ${sim.join(', ')} responde${sim.length > 1 ? 'n' : ''} con un adaptador SIMULADO.</strong> Ningún resultado proviene de la entidad real; llevan el sello SIMULADO y el revisor lo verá al aprobar.</span></p>`,
    );
  }
  if (sin.length) {
    partes.push(
      h`<p class="banner" role="note">${icono('wifi-off')}<span><strong>Sin conexión con ${sin.join(', ')}.</strong> Las comprobaciones de esa entidad quedan «Sin conexión» (nunca «No coincide»); puedes registrar una comprobación manual con evidencia.</span></p>`,
    );
  }
  return h`${partes}`;
}

function datosConsulta(c) {
  const filas = [
    ['Consultada', formatearFechaHora(c.consultadaEn)],
    c.validaHasta ? ['Válida hasta', formatearFecha(c.validaHasta)] : null,
    c.referencia ? ['Referencia', h`<span class="mono">${c.referencia}</span>`] : null,
    c.fuenteManual ? ['Fuente', c.fuenteManual] : null,
    ['Intentos', `${c.intentos} de ${c.maxIntentos}`],
    c.registradaPor ? ['Registrada por', c.registradaPor.nombre] : null,
  ].filter(Boolean);
  return h`<dl class="datos datos--compacto">${filas.map(([t, v]) => h`<div class="dato"><dt>${t}</dt><dd>${v}</dd></div>`)}</dl>`;
}

function acciones(r, k) {
  const c = r.consulta;
  const botones = [];
  if (r.puedeComprobar) {
    const hay = Boolean(c);
    botones.push(
      h`<button class="btn btn--primary btn--sm" type="button" data-comprobar="${r.requisitoId}">${icono(hay ? 'refresh' : 'shield', 'i--sm')}${hay ? 'Volver a comprobar' : 'Comprobar con la entidad'}</button>`,
    );
  }
  if (c?.puedeReintentar && k.editable) {
    botones.push(
      h`<button class="btn btn--secondary btn--sm" type="button" data-reintentar-consulta="${c.id}">${icono('refresh', 'i--sm')}Reintentar (${c.intentos} de ${c.maxIntentos})</button>`,
    );
  }
  const menu = menuAcciones([
    k.editable && k.puedeEditar
      ? {
          texto: 'Registrar manualmente',
          icono: 'pen',
          attr: { 'data-manual': r.requisitoId, 'data-nombre': r.nombre },
        }
      : null,
    {
      texto: 'Qué se enviaría',
      icono: 'eye',
      attr: { 'data-contrato': r.requisitoId, 'data-nombre': r.nombre },
    },
  ]);
  return h`<div class="comp__acciones acciones">${botones}${menu}</div>`;
}

function avisoNoComprobar(r) {
  if (r.puedeComprobar || !r.motivoNoComprobar) return '';
  const m = r.motivoNoComprobar;
  let enlace = '';
  if (m === 'SIN_AUTORIZACION_CONSULTA') {
    enlace = h`<button class="btn btn--secondary btn--sm" type="button" data-autorizar>${icono('shield', 'i--sm')}Registrar autorización</button>`;
  } else if (m === 'CAMPOS_EXIGIDOS_FALTANTES') {
    enlace = h`<button class="btn btn--secondary btn--sm" type="button" data-ir-tab="formulario">${icono('pen', 'i--sm')}Completar el formulario</button>`;
  }
  return h`<div class="comp__aviso" data-motivo="${m}">${icono('lock', 'i--sm')}<span>${MOTIVOS[m] ?? m}</span>${enlace}</div>`;
}

function explicacion(estado, c) {
  const base = EXPLICA[estado] ?? '';
  if (estado !== 'INVALIDADA' || !c) return base;
  const previo = c.estadoPrevio ? ` Antes: ${ESTADO_TXT[c.estadoPrevio] ?? c.estadoPrevio}.` : '';
  return `${base}${previo}`;
}

function tarjeta(r, k, i) {
  const c = r.consulta;
  const estado = r.estadoVisible ?? 'SIN_COMPROBAR';
  return h`<article class="panel comp" id="requisito-${r.requisitoId}" data-comp="${r.requisitoId}" data-estado="${estado}" data-reveal="soft" style="--i: ${Math.min(i, 6)}">
    <header class="comp__cab">
      <span class="orb">${icono('shield', 'i--sm')}</span>
      <div class="comp__titulo"><h3>${r.nombre}</h3>
        <small><span class="chip chip--sm" data-tone="neutral" title="${ENTIDADES[r.entidad] ?? r.entidad}">${icono('building', 'i--sm')}<span>${r.entidad}</span></span> ${r.obligatorio ? 'Obligatoria' : 'Opcional'}${r.aplica === false ? ' · No aplica' : ''}</small>
      </div>
      <div class="comp__estado">${chipEstadoSeguro(r.aplica === false ? 'NO_APLICA' : estado)}${c ? chipSello(c.sello) : ''}</div>
    </header>
    <p class="comp__explica">${explicacion(estado, c)}</p>
    ${c ? datosConsulta(c) : ''}
    ${avisoNoComprobar(r)}
    ${r.aplica === false ? '' : acciones(r, k)}
    ${
      c
        ? h`<details class="hist-doc comp__hist" data-intentos="${c.id}">
      <summary>${icono('history', 'i--sm')}Historial de intentos (${c.intentos})</summary>
      <div class="comp__hist-cuerpo" data-intentos-cuerpo><span class="skel" style="width: 60%"></span></div>
    </details>`
        : ''
    }
  </article>`;
}

function leyenda() {
  return ayuda(
    h`<ul class="leyenda" aria-label="Cómo leer los resultados">
      <li>${chipEstado('COINCIDE')}<span>La entidad confirmó.</span></li>
      <li>${chipEstado('NO_COINCIDE')}<span>La entidad respondió que no.</span></li>
      <li>${chipEstado('DESCONOCIDO')}<span>Sin respuesta concluyente.</span></li>
      <li>${chipEstado('SIN_CONEXION')}<span>No hubo respuesta.</span></li>
    </ul>
    <b>Desconocido</b> y <b>Sin conexión</b> no son «No coincide»: significan que no hay respuesta válida. Solo se transmiten a la entidad los campos mínimos de cada comprobación.`,
    { titulo: 'Cómo leer los resultados', etiqueta: 'Cómo leer los resultados', alinear: 'end' },
  );
}

function resumen(d, integraciones, k) {
  const rs = d.requisitos.filter((r) => r.aplica !== false);
  const ok = rs.filter((r) => r.estadoVisible === 'COINCIDE').length;
  const v = rs.length ? ok / rs.length : 0;
  const estadoVersion = k.editable
    ? `Borrador editable · versión ${d.versionNumero}`
    : `Versión ${d.versionNumero} ${d.versionEstado.toLowerCase().replaceAll('_', ' ')}: congelada`;
  return h`<section class="panel" aria-labelledby="h-comp">
    <div class="panel__head">
      <h2 id="h-comp">Comprobaciones con entidades</h2>
      ${integraciones.some((i) => i.simulado) ? h`<span class="chip chip--sello" data-tone="info" title="Las entidades responden con un adaptador de demostración">${icono('stamp', 'i--sm')}<span>SIMULADO</span></span>` : ''}
      <div class="barra-pestana__acc">
        <span class="chip" data-tone="${k.editable ? 'success' : 'neutral'}">${icono(k.editable ? 'pen' : 'lock', 'i--sm')}<span>${estadoVersion}</span></span>${leyenda()}
      </div>
    </div>
    <div class="progreso-linea">
      <div class="progreso-linea__txt"><span>Requisitos que coinciden</span><b>${ok} de ${rs.length}</b></div>
      <div class="progress" role="progressbar" aria-valuemin="0" aria-valuemax="${rs.length}" aria-valuenow="${ok}" aria-label="Comprobaciones que coinciden"><i style="--v: ${v.toFixed(3)}"></i></div>
    </div>
    ${bannerIntegraciones(integraciones)}
    <ul class="integs" aria-label="Estado de las integraciones">${integraciones.map(integracion)}</ul>
  </section>`;
}

/* ------------------------------ historial de intentos ------------------------------ */

function filaIntento(t) {
  const bueno = t.resultadoTecnico === 'OK';
  const dur = typeof t.duracionMs === 'number' ? ` · ${t.duracionMs} ms` : '';
  const cod = t.codigoError ? ` · ${t.codigoError}` : '';
  return h`<li data-ok="${String(bueno)}">
    <span class="intento__n">${t.numero}</span>
    <span class="intento__txt"><strong>${RESULTADO_TECNICO[t.resultadoTecnico] ?? t.resultadoTecnico}</strong><small>${formatearFechaHora(t.inicio)}${dur}${cod} · ref. <span class="mono" title="Correlación">${String(t.correlacion ?? '').slice(0, 8)}</span></small></span>
    ${t.simulado ? chipEstado('SIMULADO') : ''}
  </li>`;
}

function filaAnterior(a) {
  const motivo = a.invalidadaMotivo ? ` · ${a.invalidadaMotivo}` : '';
  return h`<li><span class="intento__txt"><strong>${ESTADO_TXT[a.estadoPrevio ?? a.estado] ?? a.estado}</strong><small>${formatearFechaHora(a.consultadaEn)}${motivo}</small></span>${chipEstadoSeguro(a.estado)}</li>`;
}

function cuerpoIntentos(d) {
  const ant = d.anteriores ?? [];
  return h`${d.intentos.length ? h`<ol class="intentos">${d.intentos.map(filaIntento)}</ol>` : h`<p class="text-2">Sin intentos técnicos (comprobación manual).</p>`}
    ${
      ant.length
        ? h`<p class="field__label" style="margin-top: 0.8rem">Comprobaciones anteriores de este requisito</p><ul class="intentos intentos--prev">${ant.map(filaAnterior)}</ul>`
        : ''
    }`;
}

async function cargarIntentos(details) {
  if (details.dataset.cargado) return;
  details.dataset.cargado = '1';
  const cuerpo = details.querySelector('[data-intentos-cuerpo]');
  try {
    const d = await apiGet(`/verificaciones/${details.dataset.intentos}/intentos`);
    montar(cuerpo, cuerpoIntentos(d));
  } catch (e) {
    delete details.dataset.cargado;
    montar(cuerpo, h`<p class="text-2">No se pudo cargar el historial.</p>`);
    manejarError(e, { silencioso: true });
  }
}

/* ------------------------------ acciones ------------------------------ */

const TONO_RESULTADO = { COINCIDE: 'success', NO_COINCIDE: 'warning' };

function avisarResultado(c) {
  const t = ESTADO_TXT[c.estado] ?? c.etiqueta;
  const sim = c.sello === 'SIMULADO' ? ' · SIMULADO' : '';
  const sinRespuesta = c.estado === 'DESCONOCIDO' || c.estado === 'SIN_CONEXION';
  toast({
    titulo: `${t}${sim}`,
    texto: `${c.requisitoNombre}.${sinRespuesta ? ' Sin respuesta válida: no es «No coincide».' : ''}`,
    tono: TONO_RESULTADO[c.estado] ?? 'info',
    duracion: 5200,
  });
}

async function pedirAutorizacion(k) {
  const seguir = await abrirDialogo({
    titulo: 'Falta la autorización de consulta',
    descripcion: `Para consultar a la entidad se necesita una autorización vigente de ${k.x.clienteNombre}, con finalidad, base y el aviso de privacidad aceptado.`,
    confirmar: 'Registrar autorización',
    cuerpo: h`<p class="note">${icono('shield', 'i--sm')}<span>Solo el titular o su delegado pueden registrarla. Nada se consulta mientras no exista.</span></p>`,
    alEnviar: () => true,
  });
  if (!seguir) return;
  const ok = await registrarAutorizacion({
    c: { clienteId: k.x.clienteId, nombreCompleto: k.x.clienteNombre },
  });
  if (ok) await k.pestana('comprobaciones', true);
}

/** Errores propios de comprobar: cada código dice qué hacer. */
async function errorDeComprobar(e, k) {
  if (!(e instanceof ApiError)) return manejarError(e);
  if (e.codigo === 'SIN_AUTORIZACION_CONSULTA') return pedirAutorizacion(k);
  if (e.codigo === 'CAMPOS_EXIGIDOS_FALTANTES') {
    toast({
      titulo: 'Faltan datos para consultar',
      texto: 'Completa en el formulario los campos que la entidad necesita.',
      tono: 'warning',
    });
    return k.pestana('comprobaciones', true);
  }
  if (e.codigo === 'LIMITE_PROVEEDOR') {
    toast({
      titulo: 'Límite de consultas alcanzado',
      texto: `El intento quedó registrado. Reintenta en ${textoEspera(e.retryAfter ?? 60)}.`,
      tono: 'warning',
      duracion: 8000,
    });
    return k.pestana('comprobaciones', true);
  }
  manejarError(e);
  if (
    ['CONSULTA_DESACTUALIZADA', 'CONSULTA_NO_VIGENTE', 'VERSION_NO_EDITABLE'].includes(e.codigo)
  ) {
    return k.pestana('comprobaciones', true);
  }
  return undefined;
}

async function conBoton(boton, k, tarea) {
  boton.setAttribute('aria-busy', 'true');
  try {
    avisarResultado(await tarea());
    await k.pestana('comprobaciones', true);
  } catch (e) {
    await errorDeComprobar(e, k);
  } finally {
    boton.removeAttribute('aria-busy');
  }
}

async function comprobar(k, boton) {
  const rid = boton.dataset.comprobar;
  await conBoton(boton, k, () =>
    postIdempotente(`verificar:${k.x.id}:${rid}`, `/expedientes/${k.x.id}/verificaciones`, {
      requisitoId: rid,
    }),
  );
}

async function reintentar(k, boton) {
  const cid = boton.dataset.reintentarConsulta;
  await conBoton(boton, k, () =>
    postIdempotente(`reintentar:${cid}`, `/verificaciones/${cid}/reintentar`, undefined),
  );
}

async function manual(k, boton) {
  const { manual: rid, nombre } = boton.dataset;
  const ok = await abrirDialogo({
    titulo: `Registrar manualmente · ${nombre}`,
    descripcion:
      'Úsalo cuando tengas la evidencia por otra vía (p. ej. una certificación presencial). Queda sellado como MANUAL, con tu nombre y la fuente; el revisor lo verá.',
    cuerpo: h`<fieldset class="field"><legend class="field__label">Resultado</legend>
        <div class="pills">
          <label class="pill pill--ok"><input type="radio" name="resultado" value="COINCIDE" checked /><span>${icono('check-circle', 'i--sm')}Coincide</span></label>
          <label class="pill pill--no"><input type="radio" name="resultado" value="NO_COINCIDE" /><span>${icono('x-circle', 'i--sm')}No coincide</span></label>
        </div></fieldset>
      <div class="field"><label class="field__label" for="mn-fuente">Fuente de la evidencia</label><input class="input" id="mn-fuente" name="fuente" type="text" maxlength="300" data-validate="requerido" placeholder="Certificación presencial del Tribunal Electoral" /></div>
      <div class="field"><label class="field__label" for="mn-ref">Referencia</label><input class="input" id="mn-ref" name="referencia" type="text" maxlength="120" data-validate="requerido" placeholder="N.º de certificación o documento" /></div>`,
    confirmar: 'Registrar comprobación manual',
    alEnviar: (form) => {
      const v = (n) => form.elements.namedItem(n).value.trim();
      return postIdempotente(
        `manual:${k.x.id}:${rid}`,
        `/expedientes/${k.x.id}/verificaciones/manual`,
        {
          requisitoId: rid,
          resultado: form.querySelector('input[name="resultado"]:checked').value,
          fuente: v('fuente'),
          referencia: v('referencia'),
        },
      );
    },
  });
  if (ok) {
    toast({
      titulo: 'Comprobación manual registrada',
      texto: `${nombre} · MANUAL`,
      tono: 'success',
    });
    await k.pestana('comprobaciones', true);
  }
}

async function contrato(k, boton) {
  const { contrato: rid, nombre } = boton.dataset;
  const d = await apiGet(`/expedientes/${k.x.id}/verificaciones/${rid}/contrato`);
  await abrirDialogo({
    titulo: `Qué se enviaría · ${nombre}`,
    descripcion: d.leyenda,
    confirmar: null,
    cancelar: 'Cerrar',
    cuerpo: h`<ul class="contrato">${d.campos.map((c) => h`<li data-presente="${String(c.presente)}">${icono(c.presente ? 'check-circle' : 'alert', 'i--sm')}<span><strong>${c.etiqueta}</strong><small>${c.presente ? (c.valor ?? 'Dato presente') : 'Falta en el formulario'}</small></span></li>`)}</ul>
      <p class="note">${icono(d.autorizacionVigente ? 'check-circle' : 'lock', 'i--sm')}<span>${d.autorizacionVigente ? 'Hay una autorización de consulta vigente.' : 'No hay autorización de consulta vigente para esta entidad.'} Modo del conector: <strong>${d.modoConector}</strong>.</span></p>`,
  });
}

/* ------------------------------ carga ------------------------------ */

const NIVELES_EDITA = ['TITULAR', 'RESPONSABLE', 'DELEGADO', 'DELEGADO_EXPEDIENTE'];

/** @param {any} k controlador del expediente */
export async function cargar(k) {
  const [d, integraciones] = await Promise.all([
    apiGet(`/expedientes/${k.x.id}/verificaciones`),
    apiGet('/integraciones/estado'),
  ]);
  const ctl = Object.assign(Object.create(k), {
    editable: d.editable,
    puedeEditar: NIVELES_EDITA.includes(k.x.nivel),
  });
  const orden = ['TE', 'CSS', 'RP'];
  const lista = [...d.requisitos].sort(
    (a, b) => orden.indexOf(a.entidad) - orden.indexOf(b.entidad),
  );
  const frag = h`<div class="stack" style="--stack: 1.1rem">
    ${resumen(d, integraciones, ctl)}
    ${
      lista.length
        ? h`<div class="comps">${lista.map((r, i) => tarjeta(r, ctl, i))}</div>`
        : vacioIlustrado({
            icono: 'shield',
            titulo: 'Esta modalidad no tiene comprobaciones',
            texto: 'El catálogo no define verificaciones con entidades para este trámite.',
          })
    }
  </div>`;
  return {
    frag,
    alMontar(panel) {
      panel.addEventListener('click', (ev) => {
        const t = ev.target instanceof Element ? ev.target : null;
        const accion = (sel, fn) => {
          const b = t?.closest(sel);
          if (b) fn(ctl, b).catch((e) => manejarError(e));
        };
        accion('[data-comprobar]', comprobar);
        accion('[data-reintentar-consulta]', reintentar);
        accion('[data-manual]', manual);
        accion('[data-contrato]', contrato);
        if (t?.closest('[data-autorizar]')) pedirAutorizacion(ctl).catch((e) => manejarError(e));
        const ir = t?.closest('[data-ir-tab]');
        if (ir) document.querySelector(`#tab-${ir.dataset.irTab}`)?.click();
      });
      panel.addEventListener(
        'toggle',
        (ev) => {
          if (ev.target instanceof HTMLDetailsElement && ev.target.open) cargarIntentos(ev.target);
        },
        true,
      );
    },
  };
}
