// P21 · Privacidad y seguridad (PRI-01..09; HU-125 retención, HU-126 derechos, HU-128 incidentes).
// El administrador gestiona; el auditor consulta retención y solicitudes. Los plazos legales están "A validar".
import { iniciarTabs } from '../../components/tabs.js';
import { abrirDialogo, confirmarSensible } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { toast } from '../../components/toast.js';
import { apiGet, apiPost, apiPut } from '../../core/api.js';
import { formatearFecha, formatearFechaHora } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { nivel } from '../../core/sesion.js';
import { hoyPanama } from '../dominio.js';
import { cabeceraPagina, tablaDensa } from '../lista.js';
import { errorDeCarga, esqueletoLista, vacioIlustrado } from '../ui.js';

const TIPOS_DATO = {
  CLIENTE_ARCHIVADO: 'Clientes archivados',
  EXPEDIENTE_CERRADO: 'Expedientes cerrados',
  DOCUMENTO: 'Documentos',
  NOTIFICACION: 'Notificaciones leídas',
  SESION: 'Sesiones',
};
const ACCIONES_RET = {
  BORRAR: 'Borrar al vencer',
  CONSERVAR_LEGAL: 'Conservar por obligación legal',
  ANONIMIZAR: 'Anonimizar al vencer',
};
const RESULTADOS = {
  SIN_POLITICA: ['Sin política', 'neutral'],
  CONSERVAR: ['Se conserva', 'info'],
  AUTOMATICO: ['Automático', 'info'],
  SIMULADO: ['Simulacro', 'warning'],
  EJECUTADO: ['Ejecutado', 'success'],
  REQUIERE_PROCEDIMIENTO: ['Requiere procedimiento', 'warning'],
};
const TIPOS_SOL = {
  ACCESO: 'Acceso',
  RECTIFICACION: 'Rectificación',
  CANCELACION: 'Cancelación',
  OPOSICION: 'Oposición',
  PORTABILIDAD: 'Portabilidad',
};
const ESTADOS_SOL = {
  RECIBIDA: ['Recibida', 'info'],
  EN_TRAMITE: ['En trámite', 'warning'],
  RESPONDIDA: ['Respondida', 'success'],
  RECHAZADA: ['Rechazada', 'neutral'],
};
const IMPACTOS = { BAJO: 'neutral', MEDIO: 'warning', ALTO: 'danger', CRITICO: 'danger' };
const ESTADOS_INC = {
  ABIERTO: ['Abierto', 'danger'],
  CONTENIDO: ['Contenido', 'warning'],
  CERRADO: ['Cerrado', 'success'],
};
const SIGUIENTE_INC = { ABIERTO: 'CONTENIDO', CONTENIDO: 'CERRADO' };

const chip = (texto, tono) =>
  h`<span class="chip chip--sm" data-tone="${tono}"><span>${texto}</span></span>`;
const opciones = (mapa, valor = '') =>
  Object.entries(mapa).map(
    ([k, v]) =>
      h`<option value="${k}" ${k === valor ? h`selected` : ''}>${Array.isArray(v) ? v[0] : v}</option>`,
  );

/* ------------------------------ retención ------------------------------ */

function tablaRetencion(r, pleno) {
  const filas = r.politicas.map(
    (p) => h`<tr data-tipo="${p.tipoDato}">
      <td data-label="Tipo de dato"><span class="cell-main">${TIPOS_DATO[p.tipoDato] ?? p.tipoDato}</span></td>
      <td data-label="Acción">${p.definida ? ACCIONES_RET[p.accion] : h`<span class="text-3">Sin definir</span>`}</td>
      <td data-label="Plazo">${p.plazoMeses ? `${p.plazoMeses} meses` : '—'}</td>
      <td data-label="Base legal">${p.baseLegal ?? '—'} ${p.aValidar ? h`<span class="chip chip--sm chip--sello" data-tone="warning"><span>A validar</span></span>` : ''}</td>
      <td data-label="" class="cell-fin">${pleno ? h`<button class="btn-sq" type="button" data-politica="${p.tipoDato}" aria-label="Editar política de ${TIPOS_DATO[p.tipoDato]}" title="Editar">${icono('pen', 'i--sm')}</button>` : ''}</td>
    </tr>`,
  );
  return h`<div class="stack" style="--stack: 1.25rem; min-width: 0">
    <div class="aviso" role="note"><div class="aviso__cab"><strong>${icono('info', 'i--sm')} Ley 81 de 2019</strong></div><p>${r.aviso}</p></div>
    ${pleno ? h`<div class="row-actions"><button class="btn btn--secondary" type="button" data-simular data-testid="retencion-simular">${icono('eye')}Simulacro</button><button class="btn btn--ghost" type="button" data-ejecutar>${icono('refresh')}Ejecutar retención</button></div>` : ''}
    <div data-resultado aria-live="polite"></div>
    ${tablaDensa({
      caption: 'Política de retención por tipo de dato',
      testid: 'tabla-retencion',
      columnas: [
        { texto: 'Tipo de dato' },
        { texto: 'Acción' },
        { texto: 'Plazo' },
        { texto: 'Base legal' },
        { texto: 'Editar', oculto: true },
      ],
      filas,
    })}
  </div>`;
}

function resultadoRetencion(r) {
  return h`<section class="panel" data-testid="retencion-resultado">
    <div class="panel__head"><h2>${r.simulacro ? 'Simulacro de retención' : 'Retención ejecutada'}</h2><span class="text-3">${formatearFechaHora(r.ejecutadaEn)}</span></div>
    <ul class="list-plain">${(r.resumen.tipos ?? []).map((t) => {
      const [texto, tono] = RESULTADOS[t.resultado] ?? [t.resultado, 'neutral'];
      const cifras = [
        t.candidatos === undefined ? '' : `${t.candidatos} candidatos`,
        t.borrados === undefined ? '' : `${t.borrados} borrados`,
      ]
        .filter(Boolean)
        .join(' · ');
      return h`<li><strong>${TIPOS_DATO[t.tipoDato] ?? t.tipoDato}</strong> ${chip(texto, tono)} ${cifras} ${t.nota ? h`<span class="text-3">${t.nota}</span>` : ''}</li>`;
    })}</ul>
    <p class="field__hint">${icono('shield', 'i--sm')} ${r.resumen.auditoria}</p>
  </section>`;
}

/* ------------------------------ solicitudes ------------------------------ */

function chipPlazo(s) {
  if (s.estado === 'RESPONDIDA' || s.estado === 'RECHAZADA')
    return h`<span class="text-3">${formatearFecha(s.venceEn)}</span>`;
  if (s.vencida) return chip(`Vencida · ${formatearFecha(s.venceEn)}`, 'danger');
  return chip(
    `${s.diasRestantes} días · ${formatearFecha(s.venceEn)}`,
    s.diasRestantes <= 2 ? 'warning' : 'info',
  );
}

function tablaSolicitudes(items, pleno) {
  if (items.length === 0)
    return vacioIlustrado({
      icono: 'inbox',
      titulo: 'Sin solicitudes de derechos',
      texto:
        'Registra aquí las solicitudes de acceso, rectificación, cancelación, oposición o portabilidad.',
      accion: pleno
        ? { texto: 'Registrar solicitud', atributo: 'data-nueva-solicitud', icono: 'plus' }
        : undefined,
    });
  const filas = items.map((s) => {
    const [texto, tono] = ESTADOS_SOL[s.estado];
    const abierta = s.estado === 'RECIBIDA' || s.estado === 'EN_TRAMITE';
    return h`<tr data-solicitud="${s.id}">
      <td data-label="Solicitud"><span class="cell-main">${TIPOS_SOL[s.tipo]}</span><span class="cell-sub">${s.solicitante}${s.clienteNombre ? ` · ${s.clienteNombre}` : ''}</span></td>
      <td data-label="Recibida">${formatearFecha(s.recibidaEn)}</td>
      <td data-label="Plazo">${chipPlazo(s)}</td>
      <td data-label="Legitimación">${s.legitimacionVerificada ? chip('Verificada', 'success') : chip('Por verificar', 'warning')}</td>
      <td data-label="Estado">${chip(texto, tono)}</td>
      <td data-label="" class="cell-fin">${pleno && abierta ? h`<button class="btn btn--secondary btn--sm" type="button" data-responder="${s.id}">Responder</button>` : ''}</td>
    </tr>`;
  });
  return tablaDensa({
    caption: 'Solicitudes de derechos',
    testid: 'tabla-solicitudes',
    columnas: [
      { texto: 'Solicitud' },
      { texto: 'Recibida' },
      { texto: 'Plazo' },
      { texto: 'Legitimación' },
      { texto: 'Estado' },
      { texto: 'Acción', oculto: true },
    ],
    filas,
  });
}

/* ------------------------------ incidentes ------------------------------ */

function tablaIncidentes(items) {
  if (items.length === 0)
    return vacioIlustrado({
      icono: 'shield',
      titulo: 'Sin incidentes registrados',
      texto:
        'Registra cualquier incidente de seguridad con su impacto, responsable y medidas. Sin datos personales.',
      accion: { texto: 'Registrar incidente', atributo: 'data-nuevo-incidente', icono: 'plus' },
    });
  const filas = items.map((i) => {
    const [texto, tono] = ESTADOS_INC[i.estado];
    return h`<tr data-incidente="${i.id}">
      <td data-label="Incidente"><span class="cell-main">${i.titulo}</span><span class="cell-sub">Responsable: ${i.responsable?.nombre ?? '—'}</span></td>
      <td data-label="Impacto">${chip(i.impacto, IMPACTOS[i.impacto])}</td>
      <td data-label="Detectado">${formatearFechaHora(i.detectadoEn)}</td>
      <td data-label="Estado">${chip(texto, tono)}</td>
      <td data-label="" class="cell-fin">${SIGUIENTE_INC[i.estado] ? h`<button class="btn btn--secondary btn--sm" type="button" data-avanzar="${i.id}">${i.estado === 'ABIERTO' ? 'Marcar contenido' : 'Cerrar'}</button>` : ''}</td>
    </tr>`;
  });
  return tablaDensa({
    caption: 'Incidentes de seguridad',
    testid: 'tabla-incidentes',
    columnas: [
      { texto: 'Incidente' },
      { texto: 'Impacto' },
      { texto: 'Detectado' },
      { texto: 'Estado' },
      { texto: 'Acción', oculto: true },
    ],
    filas,
  });
}

/* ------------------------------ vista ------------------------------ */

export function render() {
  const pleno = nivel('PRIVACIDAD') === 'P';
  const tabs = [
    ['retencion', 'Retención'],
    ['solicitudes', 'Solicitudes de derechos'],
    ...(pleno ? [['incidentes', 'Incidentes']] : []),
  ];
  return h`<div class="view__inner">
    ${cabeceraPagina({
      eyebrow: 'Administración',
      titulo: 'Privacidad y seguridad',
      texto:
        'Retención por tipo de dato, solicitudes de derechos con su plazo e incidentes de seguridad.',
      acciones: pleno ? h`<span data-acciones-tab></span>` : '',
    })}
    <div class="tabs tabs--line" role="tablist" aria-label="Secciones de privacidad" data-tabs data-panel-compartido>
      ${tabs.map(([id, texto], i) => h`<button type="button" role="tab" id="tab-${id}" aria-controls="panel-privacidad" aria-selected="${String(i === 0)}" ${i === 0 ? '' : h`tabindex="-1"`}>${texto}</button>`)}
    </div>
    <section id="panel-privacidad" role="tabpanel" aria-labelledby="tab-retencion" class="panel-datos" data-panel></section>
  </div>`;
}

export function iniciar(raiz) {
  const panel = raiz.querySelector('[data-panel]');
  const acciones = raiz.querySelector('[data-acciones-tab]');
  const pleno = nivel('PRIVACIDAD') === 'P';
  const estado = { tab: 'retencion', datos: null };
  let carga = 0;

  function pintarAcciones() {
    if (!acciones) return;
    const boton = {
      solicitudes: h`<button class="btn btn--primary" type="button" data-nueva-solicitud>${icono('plus')}Registrar solicitud</button>`,
      incidentes: h`<button class="btn btn--primary" type="button" data-nuevo-incidente data-testid="nuevo-incidente">${icono('plus')}Registrar incidente</button>`,
    }[estado.tab];
    montar(acciones, boton ?? h``);
  }

  async function cargar() {
    const mia = ++carga;
    pintarAcciones();
    montar(panel, esqueletoLista(4));
    try {
      let contenido;
      if (estado.tab === 'solicitudes') {
        estado.datos = await apiGet('/privacidad/solicitudes');
        contenido = tablaSolicitudes(estado.datos, pleno);
      } else if (estado.tab === 'incidentes') {
        estado.datos = await apiGet('/seguridad/incidentes');
        contenido = tablaIncidentes(estado.datos);
      } else {
        estado.datos = await apiGet('/privacidad/retencion');
        contenido = tablaRetencion(estado.datos, pleno);
      }
      if (mia !== carga) return;
      montar(panel, contenido);
    } catch (e) {
      if (mia !== carga) return;
      montar(panel, errorDeCarga(e, 'No pudimos cargar esta sección'));
    }
  }

  async function editarPolitica(tipo) {
    const p = estado.datos.politicas.find((x) => x.tipoDato === tipo);
    const ok = await abrirDialogo({
      titulo: TIPOS_DATO[tipo],
      descripcion:
        'Define qué pasa con este tipo de dato al vencer su plazo. Los plazos quedan "A validar" con asesoría legal.',
      cuerpo: h`<div class="field"><label class="field__label" for="pol-accion">Acción</label><select class="input" id="pol-accion" name="accion">${opciones(ACCIONES_RET, p.accion ?? 'CONSERVAR_LEGAL')}</select></div>
        <div class="field"><label class="field__label" for="pol-plazo">Plazo (meses)</label><input class="input" id="pol-plazo" name="plazoMeses" type="number" inputmode="numeric" min="1" max="600" value="${p.plazoMeses ?? ''}" /><p class="field__hint">Obligatorio salvo que se conserve por obligación legal.</p></div>
        <div class="field"><label class="field__label" for="pol-base">Base legal</label><input class="input" id="pol-base" name="baseLegal" type="text" maxlength="1000" value="${p.baseLegal ?? ''}" /></div>
        <label class="check"><input type="checkbox" name="aValidar" ${p.aValidar ? h`checked` : ''} /><span>Plazo a validar con asesoría legal</span></label>`,
      alEnviar: (f) => {
        const v = (n) => f.elements.namedItem(n).value.trim();
        return apiPut('/privacidad/retencion', {
          politicas: [
            {
              tipoDato: tipo,
              accion: v('accion'),
              plazoMeses: v('plazoMeses') ? Number(v('plazoMeses')) : null,
              baseLegal: v('baseLegal') || null,
              aValidar: f.elements.namedItem('aValidar').checked,
              revision: p.revision,
            },
          ],
        });
      },
    });
    if (ok) {
      toast({ titulo: 'Política guardada', tono: 'success' });
      cargar();
    }
  }

  async function ejecutarRetencion(simulacro) {
    if (!simulacro) {
      const si = await confirmarSensible({
        titulo: 'Ejecutar retención',
        mensaje:
          'Solo se borran las notificaciones leídas con política de borrado. Los demás tipos requieren un procedimiento validado. La auditoría nunca se borra.',
        confirmar: 'Ejecutar',
        tono: 'danger',
      });
      if (!si) return;
    }
    try {
      const r = await apiPost('/privacidad/retencion/ejecutar', { simulacro });
      montar(raiz.querySelector('[data-resultado]'), resultadoRetencion(r));
    } catch (e) {
      manejarError(e, { titulo: 'No se pudo ejecutar la retención' });
    }
  }

  async function nuevaSolicitud() {
    const ok = await abrirDialogo({
      titulo: 'Registrar solicitud de derechos',
      descripcion:
        'El plazo de respuesta se calcula en días hábiles según la configuración del bufete.',
      confirmar: 'Registrar',
      cuerpo: h`<div class="field"><label class="field__label" for="sol-tipo">Derecho solicitado</label><select class="input" id="sol-tipo" name="tipo">${opciones(TIPOS_SOL)}</select></div>
        <div class="field"><label class="field__label" for="sol-quien">Solicitante</label><input class="input" id="sol-quien" name="solicitante" type="text" minlength="3" maxlength="200" required data-validate="requerido" /></div>
        <div class="field"><label class="field__label" for="sol-leg">Cómo acredita su legitimación</label><textarea class="input" id="sol-leg" name="legitimacion" rows="2" minlength="5" maxlength="1000" required data-validate="requerido"></textarea></div>
        <div class="field"><label class="field__label" for="sol-fecha">Recibida el</label><input class="input" id="sol-fecha" name="recibidaEn" type="date" max="${hoyPanama()}" value="${hoyPanama()}" /></div>
        <label class="check"><input type="checkbox" name="legitimacionVerificada" /><span>Legitimación verificada</span></label>`,
      alEnviar: (f) => {
        const v = (n) => f.elements.namedItem(n).value.trim();
        return apiPost('/privacidad/solicitudes', {
          tipo: v('tipo'),
          solicitante: v('solicitante'),
          legitimacion: v('legitimacion'),
          recibidaEn: v('recibidaEn') || null,
          legitimacionVerificada: f.elements.namedItem('legitimacionVerificada').checked,
        });
      },
    });
    if (ok) {
      toast({
        titulo: 'Solicitud registrada',
        texto: `Vence el ${formatearFecha(ok.venceEn)}.`,
        tono: 'success',
      });
      cargar();
    }
  }

  async function responder(id) {
    const s = estado.datos.find((x) => x.id === id);
    const ok = await abrirDialogo({
      titulo: `Responder · ${TIPOS_SOL[s.tipo]}`,
      descripcion: `${s.solicitante}. Vence el ${formatearFecha(s.venceEn)}.`,
      confirmar: 'Enviar respuesta',
      cuerpo: h`<div class="field"><label class="field__label" for="res-estado">Resultado</label><select class="input" id="res-estado" name="estado"><option value="RESPONDIDA">Atendida</option><option value="RECHAZADA">Rechazada</option></select></div>
        <div class="field"><label class="field__label" for="res-texto">Respuesta</label><textarea class="input" id="res-texto" name="respuesta" rows="4" maxlength="4000" required data-validate="requerido"></textarea></div>
        <label class="check"><input type="checkbox" name="legitimacionVerificada" ${s.legitimacionVerificada ? h`checked` : ''} /><span>Legitimación verificada (obligatoria para atenderla)</span></label>`,
      alEnviar: (f) =>
        apiPost(`/privacidad/solicitudes/${id}/responder`, {
          estado: f.elements.namedItem('estado').value,
          respuesta: f.elements.namedItem('respuesta').value.trim(),
          legitimacionVerificada: f.elements.namedItem('legitimacionVerificada').checked,
          revision: s.revision,
        }),
    });
    if (ok) {
      toast({ titulo: 'Respuesta registrada', tono: 'success' });
      cargar();
    }
  }

  async function nuevoIncidente() {
    const ahora = new Date(Date.now() - new Date().getTimezoneOffset() * 60000)
      .toISOString()
      .slice(0, 16);
    const ok = await abrirDialogo({
      titulo: 'Registrar incidente de seguridad',
      descripcion:
        'No escribas datos personales (correos, cédulas, pasaportes, teléfonos ni RUEX): el portal los rechaza.',
      confirmar: 'Registrar',
      cuerpo: h`<div class="field"><label class="field__label" for="inc-titulo">Título</label><input class="input" id="inc-titulo" name="titulo" type="text" minlength="5" maxlength="150" required data-validate="requerido" /></div>
        <div class="field"><label class="field__label" for="inc-desc">Qué ocurrió</label><textarea class="input" id="inc-desc" name="descripcion" rows="3" minlength="10" maxlength="4000" required data-validate="requerido"></textarea></div>
        <div class="field"><label class="field__label" for="inc-imp">Impacto</label><select class="input" id="inc-imp" name="impacto">${opciones({ BAJO: 'Bajo', MEDIO: 'Medio', ALTO: 'Alto', CRITICO: 'Crítico' }, 'MEDIO')}</select></div>
        <div class="field"><label class="field__label" for="inc-det">Detectado el</label><input class="input" id="inc-det" name="detectadoEn" type="datetime-local" max="${ahora}" value="${ahora}" required /></div>
        <div class="field"><label class="field__label" for="inc-med">Medidas iniciales</label><textarea class="input" id="inc-med" name="medidas" rows="2" maxlength="4000"></textarea></div>`,
      alEnviar: (f) => {
        const v = (n) => f.elements.namedItem(n).value.trim();
        return apiPost('/seguridad/incidentes', {
          titulo: v('titulo'),
          descripcion: v('descripcion'),
          impacto: v('impacto'),
          detectadoEn: new Date(v('detectadoEn')).toISOString(),
          medidas: v('medidas') || null,
        });
      },
    });
    if (ok) {
      toast({ titulo: 'Incidente registrado', tono: 'success' });
      cargar();
    }
  }

  async function avanzar(id) {
    const i = estado.datos.find((x) => x.id === id);
    const destino = SIGUIENTE_INC[i.estado];
    const ok = await abrirDialogo({
      titulo: destino === 'CERRADO' ? 'Cerrar incidente' : 'Marcar como contenido',
      descripcion: i.titulo,
      confirmar: destino === 'CERRADO' ? 'Cerrar incidente' : 'Guardar',
      cuerpo: h`<div class="field"><label class="field__label" for="av-med">Medidas tomadas</label><textarea class="input" id="av-med" name="medidas" rows="3" maxlength="4000" ${destino === 'CERRADO' ? h`required data-validate="requerido"` : ''}>${i.medidas ?? ''}</textarea></div>`,
      alEnviar: (f) =>
        apiPut(`/seguridad/incidentes/${id}`, {
          estado: destino,
          medidas: f.elements.namedItem('medidas').value.trim() || null,
          revision: i.revision,
        }),
    });
    if (ok) {
      toast({
        titulo: destino === 'CERRADO' ? 'Incidente cerrado' : 'Incidente contenido',
        tono: 'success',
      });
      cargar();
    }
  }

  raiz.addEventListener('click', (e) => {
    const t = e.target instanceof Element ? e.target : null;
    if (!t) return;
    const pol = t.closest('[data-politica]');
    if (pol) return void editarPolitica(pol.dataset.politica);
    if (t.closest('[data-simular]')) return void ejecutarRetencion(true);
    if (t.closest('[data-ejecutar]')) return void ejecutarRetencion(false);
    if (t.closest('[data-nueva-solicitud]')) return void nuevaSolicitud();
    const res = t.closest('[data-responder]');
    if (res) return void responder(res.dataset.responder);
    if (t.closest('[data-nuevo-incidente]')) return void nuevoIncidente();
    const av = t.closest('[data-avanzar]');
    if (av) return void avanzar(av.dataset.avanzar);
    if (t.closest('[data-reintentar]')) cargar();
  });

  const lista = raiz.querySelector('[data-tabs]');
  iniciarTabs(lista);
  lista.addEventListener('tm:tab', () => {
    const id = lista.querySelector('[aria-selected="true"]').id.replace('tab-', '');
    estado.tab = ['retencion', 'solicitudes', 'incidentes'].includes(id) ? id : 'retencion';
    panel.setAttribute('aria-labelledby', `tab-${estado.tab}`);
    cargar();
  });
  cargar();
}
