// P24 · Consola del proveedor, tramo de integraciones (VER-08..10): modo, plazos y límites de los conectores TE / CSS / RP.
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { toast } from '../../components/toast.js';
import { apiGet, apiPost, apiPut } from '../../core/api.js';
import { formatearFechaHora } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { crearCargador, esqueletoLista, selector } from '../ui.js';

const MODOS = [
  ['SIN_CONEXION', 'Sin conexión (no consulta)'],
  ['SIMULADO', 'Simulado (demostración)'],
  ['REAL', 'Real (aún sin conector: responde «Desconocido»)'],
];

const TONO_MODO = {
  SIN_CONEXION: ['neutral', 'wifi-off', 'SIN CONEXIÓN'],
  SIMULADO: ['info', 'stamp', 'SIMULADO'],
  REAL: ['success', 'plug', 'REAL'],
};

function tarjeta(c, i) {
  const [tono, ic, texto] = TONO_MODO[c.modo] ?? ['neutral', 'plug', c.modo];
  return h`<article class="panel integ-card" data-entidad="${c.entidad}" data-modo="${c.modo}" data-reveal="soft" style="--i: ${i}">
    <header class="comp__cab">
      <span class="integ__sigla">${c.entidad}</span>
      <div class="comp__titulo"><h3>${c.nombre}</h3><small>Actualizado ${c.actualizadoEn ? formatearFechaHora(c.actualizadoEn) : '—'}</small></div>
      <span class="chip" data-tone="${tono}">${icono(ic, 'i--sm')}<span>${texto}</span></span>
    </header>
    <dl class="datos datos--compacto">
      <div class="dato"><dt>Vigencia de la respuesta</dt><dd>${c.vigenciaDias} días</dd></div>
      <div class="dato"><dt>Tiempo máximo</dt><dd>${c.timeoutMs} ms</dd></div>
      <div class="dato"><dt>Intentos por consulta</dt><dd>${c.maxIntentos}</dd></div>
      <div class="dato"><dt>Límite por minuto</dt><dd>${c.limitePorMinuto}</dd></div>
      <div class="dato"><dt>Variable del secreto</dt><dd class="mono">${c.secretoRef ?? 'Sin definir'}</dd></div>
      <div class="dato"><dt>Secreto</dt><dd>${c.secretoConfigurado ? 'Configurado en el entorno' : 'No configurado'}<small class="text-3"> · nunca se muestra el valor</small></dd></div>
    </dl>
    <div class="comp__acciones">
      <button class="btn btn--secondary btn--sm" type="button" data-editar="${c.entidad}">${icono('sliders', 'i--sm')}Configurar</button>
      <button class="btn btn--ghost btn--sm" type="button" data-probar="${c.entidad}">${icono('refresh', 'i--sm')}Probar con valores sintéticos</button>
    </div>
  </article>`;
}

const num = (id, nombre, etiqueta, valor, min, max) =>
  h`<div class="field"><label class="field__label" for="${id}">${etiqueta}</label><input class="input" id="${id}" name="${nombre}" type="number" min="${min}" max="${max}" value="${valor}" data-validate="requerido" required /></div>`;

async function editar(k, entidad) {
  const c = k.lista.find((x) => x.entidad === entidad);
  const ok = await abrirDialogo({
    titulo: `Configurar ${c.nombre}`,
    descripcion:
      'El modo REAL todavía no tiene conector: responde «Desconocido», nunca inventa. El secreto vive en el entorno; aquí solo va el nombre de la variable.',
    ancho: '36rem',
    cuerpo: h`${selector({ id: 'ig-modo', nombre: 'modo', etiqueta: 'Modo', opciones: MODOS, valor: c.modo, requerido: true })}
      <div class="form-grid">${num('ig-vig', 'vigenciaDias', 'Vigencia (días, 1–365)', c.vigenciaDias, 1, 365)}${num('ig-to', 'timeoutMs', 'Tiempo máximo (ms)', c.timeoutMs, 100, 60000)}</div>
      <div class="form-grid">${num('ig-int', 'maxIntentos', 'Intentos (1–5)', c.maxIntentos, 1, 5)}${num('ig-lim', 'limitePorMinuto', 'Límite por minuto', c.limitePorMinuto, 1, 10000)}</div>
      <div class="field"><label class="field__label" for="ig-sec">Nombre de la variable del secreto</label><input class="input mono" id="ig-sec" name="secretoRef" type="text" value="${c.secretoRef ?? ''}" placeholder="TE_API_KEY" autocomplete="off" spellcheck="false" /><p class="field__hint">Mayúsculas, números y guion bajo. Nunca pegues aquí el valor del secreto.</p></div>`,
    confirmar: 'Guardar configuración',
    alEnviar: (form) => {
      const v = (n) => form.elements.namedItem(n).value.trim();
      return apiPut(`/proveedor/integraciones/${entidad}`, {
        modo: v('modo'),
        vigenciaDias: Number(v('vigenciaDias')),
        timeoutMs: Number(v('timeoutMs')),
        maxIntentos: Number(v('maxIntentos')),
        limitePorMinuto: Number(v('limitePorMinuto')),
        secretoRef: v('secretoRef'),
      });
    },
  });
  if (ok) toast({ titulo: 'Conector actualizado', texto: c.nombre, tono: 'success' });
  return Boolean(ok);
}

async function probar(entidad, boton) {
  boton.setAttribute('aria-busy', 'true');
  let r;
  try {
    r = await apiPost(`/proveedor/integraciones/${entidad}/probar`);
  } finally {
    boton.removeAttribute('aria-busy');
  }
  const titulo = r.ejecutada
    ? r.aprobada
      ? 'Prueba aprobada'
      : 'Prueba con diferencias'
    : 'No se ejecutó';
  await abrirDialogo({
    titulo: `Prueba de ${entidad}`,
    descripcion: r.nota,
    ancho: '38rem',
    confirmar: null,
    cancelar: 'Cerrar',
    cuerpo: h`<p class="banner ${r.aprobada ? '' : 'banner--warning'}" role="status">${icono(r.aprobada ? 'check-circle' : 'alert')}<span><strong>${titulo}</strong> · modo ${r.modo}. Valores sintéticos: no deja consultas ni toca expedientes.</span></p>
      ${r.casos?.length ? h`<ul class="intentos">${r.casos.map((c) => h`<li data-ok="${String(c.correcto)}"><span class="intento__n">${icono(c.correcto ? 'check' : 'x', 'i--sm')}</span><span class="intento__txt"><strong>${c.caso}</strong><small>Esperado ${c.esperado} · obtenido ${c.obtenido} · ${c.resultadoTecnico}</small></span></li>`)}</ul>` : ''}`,
  });
}

function pintar(cont, lista) {
  montar(
    cont,
    h`<div class="stack" style="--stack: 1.1rem">
    <p class="banner banner--warning" role="note">${icono('alert')}<span>Los conectores son configuración técnica, no interpretación legal. En producción un resultado SIMULADO bloquea la aprobación del expediente.</span></p>
    <div class="comps">${lista.map(tarjeta)}</div></div>`,
  );
}

export function iniciarIntegraciones(zona) {
  const cargar = crearCargador(zona, {
    esqueleto: () => esqueletoLista(3),
    titulo: 'No pudimos cargar las integraciones',
  });
  const k = { lista: [] };
  const recargar = () =>
    cargar(
      () => apiGet('/proveedor/integraciones'),
      (lista) => {
        k.lista = lista;
        pintar(zona, lista);
      },
    );
  zona.addEventListener('click', async (ev) => {
    const t = ev.target instanceof Element ? ev.target : null;
    const ed = t?.closest('[data-editar]');
    const pr = t?.closest('[data-probar]');
    try {
      if (ed && (await editar(k, ed.dataset.editar))) recargar();
      if (pr) await probar(pr.dataset.probar, pr);
    } catch (e) {
      manejarError(e);
    }
  });
  recargar();
}
