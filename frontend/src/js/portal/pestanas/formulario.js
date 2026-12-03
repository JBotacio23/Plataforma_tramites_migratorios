// Pestaña Formulario del expediente (FRM-01..04): campos por modalidad con condiciones, validación en vivo y borrador con control de revisión.
import { pintarError } from '../../components/formulario.js';
import { manejarError } from '../../components/errores.js';
import { ayuda } from '../../components/popovers.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet, apiPost, apiPut } from '../../core/api.js';
import { formatearFecha, haceCuanto } from '../../core/format.js';
import { formatoCorreo } from '../../core/validate.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { hoyPanama } from '../dominio.js';
import { nacionalidades } from '../datos.js';
import { evaluar } from '../condiciones.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { ponerGuardia } from '../guardia.js';

const ESPERA_VALIDAR = 550;
const ESPERA_AUTOGUARDAR = 2600;
const ANCHOS = new Set(['TEXTO_LARGO', 'MULTISELECCION']);

/* ------------------------------ lógica pura ------------------------------ */

const sinValor = (v) =>
  v === undefined || v === null || v === '' || (Array.isArray(v) && v.length === 0);

/** Al salir de la pestaña: hay cambios que se pueden guardar ya (sin errores locales ni guardado en curso). */
export const debeVaciar = (ctx) =>
  ctx.estado === 'sucio' && !ctx.guardando && (ctx.erroresLocales?.size ?? 0) === 0;

/** Cambios que no se guardarán solos: con errores o en conflicto con otra revisión. */
export const retieneCambios = (ctx) => ['invalido', 'conflicto'].includes(ctx.estado);

/** Campos de todas las secciones en orden. */
export const camposDe = (f) => f.secciones.flatMap((s) => s.campos);

/**
 * Estado derivado de los valores: visibilidad (a punto fijo, un campo oculto no alimenta a otros),
 * obligatoriedad efectiva y requisitos que aplican.
 */
export function derivar(f, datos) {
  const campos = camposDe(f);
  let visibles = new Set(campos.map((c) => c.clave));
  for (let pasada = 0; pasada < 4; pasada += 1) {
    const vistos = Object.fromEntries(Object.entries(datos).filter(([k]) => visibles.has(k)));
    const siguiente = new Set(
      campos.filter((c) => !c.visibleSi || evaluar(c.visibleSi, vistos)).map((c) => c.clave),
    );
    const igual = siguiente.size === visibles.size && [...siguiente].every((k) => visibles.has(k));
    visibles = siguiente;
    if (igual) break;
  }
  const vistos = Object.fromEntries(Object.entries(datos).filter(([k]) => visibles.has(k)));
  const requeridos = new Set(
    campos
      .filter(
        (c) =>
          visibles.has(c.clave) &&
          (c.requerido || (c.requeridoSi && evaluar(c.requeridoSi, vistos))),
      )
      .map((c) => c.clave),
  );
  const aplican = new Map(
    f.requisitos.map((r) => [r.requisitoId, r.aplicaSi ? evaluar(r.aplicaSi, vistos) : r.aplica]),
  );
  return { visibles, requeridos, vistos, aplican };
}

/** Valores a enviar: solo campos visibles y con valor (PUT reemplaza todo; vacío = ausente). */
export function cargaUtil(f, datos) {
  const { visibles } = derivar(f, datos);
  const salida = {};
  for (const [k, v] of Object.entries(datos)) {
    if (visibles.has(k) && !sinValor(v)) salida[k] = v;
  }
  return salida;
}

/** Avance: obligatorios visibles con valor frente al total de obligatorios visibles. */
export function avance(f, datos) {
  const { requeridos, vistos } = derivar(f, datos);
  const hechos = [...requeridos].filter((k) => !sinValor(vistos[k])).length;
  return {
    hechos,
    total: requeridos.size,
    falta: [...requeridos].filter((k) => sinValor(vistos[k])),
  };
}

/** Comprobación inmediata en el navegador; la definitiva es la del servidor. */
export function errorLocal(campo, valor) {
  if (sinValor(valor)) return null;
  const v = String(valor);
  if (campo.tipo === 'EMAIL' && !formatoCorreo(v))
    return 'Revisa el formato del correo (nombre@dominio.com).';
  if (['NUMERO', 'MONEDA'].includes(campo.tipo) && !/^-?\d+([.,]\d+)?$/.test(v)) {
    return 'Escribe solo números (usa punto o coma para decimales).';
  }
  if (campo.tipo === 'FECHA') {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(v)) return 'Fecha no válida (use el formato AAAA-MM-DD).';
    if (campo.reglaFecha === 'NO_FUTURA' && v > hoyPanama()) return 'La fecha no puede ser futura.';
    if (campo.reglaFecha === 'FUTURA' && v <= hoyPanama())
      return 'La fecha debe ser posterior a hoy.';
  }
  return null;
}

/* ------------------------------ marcado de campos ------------------------------ */

const AYUDAS = {
  TELEFONO: 'Con código de país, por ejemplo +507 6000-0000.',
  MONEDA: 'Importe en números, sin símbolos.',
};

function ayudaDe(c) {
  if (c.reglaFecha === 'NO_FUTURA') return 'No puede ser una fecha futura.';
  if (c.reglaFecha === 'FUTURA') return 'Debe ser posterior a hoy.';
  return AYUDAS[c.tipo] ?? '';
}

function controlTexto(c, id, valor, ro) {
  const tipos = { EMAIL: 'email', TELEFONO: 'tel', FECHA: 'date' };
  const modo = ['NUMERO', 'MONEDA'].includes(c.tipo) ? 'decimal' : undefined;
  return h`<input class="input" id="${id}" name="${c.clave}" type="${tipos[c.tipo] ?? 'text'}" value="${valor ?? ''}" ${modo ? h`inputmode="${modo}"` : ''} autocomplete="off" ${ro ? h`disabled` : ''} />`;
}

function controlSeleccion(c, id, valor, ro) {
  const ops = c.opciones ?? [];
  if (ops.length > 0 && ops.length <= 3) {
    return h`<div class="pills" role="radiogroup" aria-labelledby="${id}-l" id="${id}">
      ${ops.map((o, i) => h`<label class="pill"><input type="radio" name="${c.clave}" value="${o.valor}" data-pill ${String(valor) === String(o.valor) ? h`checked` : ''} ${ro ? h`disabled` : ''} ${i === 0 ? '' : ''} /><span>${o.etiqueta}</span></label>`)}
    </div>`;
  }
  return h`<select class="select" id="${id}" name="${c.clave}" ${ro ? h`disabled` : ''}>
    <option value="">Elige una opción</option>
    ${ops.map((o) => h`<option value="${o.valor}" ${String(valor) === String(o.valor) ? h`selected` : ''}>${o.etiqueta}</option>`)}
  </select>`;
}

function controlMulti(c, id, valor, ro) {
  const sel = new Set(Array.isArray(valor) ? valor.map(String) : []);
  return h`<div class="checks" role="group" aria-labelledby="${id}-l" id="${id}">
    ${(c.opciones ?? []).map((o) => h`<label class="check"><input type="checkbox" name="${c.clave}" value="${o.valor}" ${sel.has(String(o.valor)) ? h`checked` : ''} ${ro ? h`disabled` : ''} /><span>${o.etiqueta}</span></label>`)}
  </div>`;
}

function controlPais(c, id, valor, ro, paises) {
  return h`<select class="select" id="${id}" name="${c.clave}" ${ro ? h`disabled` : ''}>
    <option value="">Elige un país</option>
    ${paises.map((p) => h`<option value="${p.iso3}" ${String(valor) === p.iso3 ? h`selected` : ''}>${p.nombre}</option>`)}
  </select>`;
}

function controlDe(c, valor, ro, paises) {
  const id = `c-${c.clave}`;
  switch (c.tipo) {
    case 'TEXTO_LARGO':
      return h`<textarea class="textarea" id="${id}" name="${c.clave}" rows="3" ${ro ? h`disabled` : ''}>${valor ?? ''}</textarea>`;
    case 'SELECCION':
      return controlSeleccion(c, id, valor, ro);
    case 'MULTISELECCION':
      return controlMulti(c, id, valor, ro);
    case 'PAIS':
      return controlPais(c, id, valor, ro, paises);
    case 'BOOLEANO':
      return h`<label class="check check--switch"><input type="checkbox" name="${c.clave}" id="${id}" role="switch" ${valor === true ? h`checked` : ''} ${ro ? h`disabled` : ''} /><span>Sí</span></label>`;
    default:
      return controlTexto(c, id, valor, ro);
  }
}

function campoHtml(c, valor, ro, paises) {
  const id = `c-${c.clave}`;
  const ayuda = ayudaDe(c);
  return h`<div class="cond ${ANCHOS.has(c.tipo) ? 'cond--ancho' : ''}" id="campo-${c.clave}" data-campo="${c.clave}" data-oculto="false">
    <div class="cond__in"><div class="field">
      <label class="field__label" id="${id}-l" for="${id}"><span>${c.etiqueta}<i class="req-marca" aria-hidden="true" title="Obligatorio">*</i></span></label>
      ${controlDe(c, valor, ro, paises)}
      ${ayuda ? h`<p class="field__hint">${ayuda}</p>` : ''}
    </div></div>
  </div>`;
}

function seccionHtml(s, datos, ro, paises) {
  return h`<section class="panel form-sec" id="sec-${s.codigo}" aria-labelledby="h-${s.codigo}" data-sec="${s.codigo}">
    <div class="panel__head"><h2 id="h-${s.codigo}">${s.titulo}</h2><span class="chip" data-tone="neutral" data-sec-prog><span></span></span></div>
    <div class="campos-grid">${s.campos.map((c) => campoHtml(c, datos[c.clave], ro, paises))}</div>
  </section>`;
}

/* ------------------------------ lectura de controles ------------------------------ */

function leerControl(panel, c) {
  const els = [...panel.querySelectorAll(`[name="${CSS.escape(c.clave)}"]`)];
  if (els.length === 0) return undefined;
  if (c.tipo === 'BOOLEANO') return els[0].checked ? true : undefined;
  if (c.tipo === 'MULTISELECCION') return els.filter((e) => e.checked).map((e) => e.value);
  if (c.tipo === 'SELECCION' && els[0].type === 'radio')
    return els.find((e) => e.checked)?.value ?? '';
  return els[0].value.trim();
}

function leerTodo(panel, f) {
  const datos = {};
  for (const c of camposDe(f)) {
    const v = leerControl(panel, c);
    if (!sinValor(v)) datos[c.clave] = v;
  }
  return datos;
}

/* ------------------------------ vista derivada ------------------------------ */

const TEXTO_ESTADO = {
  limpio: ['check-circle', 'Todo guardado'],
  sucio: ['pen', 'Cambios sin guardar'],
  guardando: ['refresh', 'Guardando borrador…'],
  guardado: ['check-circle', 'Borrador guardado'],
  conflicto: ['alert', 'Hay una versión más reciente'],
  invalido: ['alert', 'Corrige los campos marcados para guardar'],
};

function pintarEstado(ctx) {
  const [ic, txt] = TEXTO_ESTADO[ctx.estado];
  const hora =
    ctx.guardadoEn && ['limpio', 'guardado'].includes(ctx.estado)
      ? ` · ${haceCuanto(ctx.guardadoEn)}`
      : '';
  ctx.raiz.querySelectorAll('[data-estado-form]').forEach((el) => {
    el.dataset.estadoForm = ctx.estado;
    montar(el, h`${icono(ic, 'i--sm')}<span>${txt}${hora}</span>`);
  });
  const boton = ctx.raiz.querySelector('[data-guardar]');
  if (boton) {
    boton.disabled = ctx.estado === 'limpio' || ctx.estado === 'guardando';
    boton.toggleAttribute('aria-busy', ctx.estado === 'guardando');
  }
}

function pintarProgreso(ctx, d) {
  const a = avance(ctx.f, ctx.datos);
  const v = a.total ? a.hechos / a.total : 1;
  const barra = ctx.raiz.querySelector('[data-avance]');
  barra.setAttribute('aria-valuenow', String(a.hechos));
  barra.setAttribute('aria-valuemax', String(a.total));
  barra.firstElementChild.style.setProperty('--v', v.toFixed(3));
  ctx.raiz.querySelector('[data-avance-txt]').textContent = `${a.hechos} de ${a.total}`;
  ctx.raiz.querySelector('[data-pct]').textContent = `${Math.round(v * 100)} %`;
  for (const s of ctx.f.secciones) {
    const reqs = s.campos.filter((c) => d.requeridos.has(c.clave));
    const ok = reqs.filter((c) => !sinValor(d.vistos[c.clave])).length;
    const chip = ctx.raiz.querySelector(`[data-sec="${s.codigo}"] [data-sec-prog]`);
    const completa = reqs.length > 0 && ok === reqs.length;
    chip.dataset.tone = completa ? 'success' : 'neutral';
    chip.firstElementChild.textContent = reqs.length
      ? `${ok} de ${reqs.length} obligatorios`
      : 'Solo opcionales';
    const nav = ctx.raiz.querySelector(`[data-ir-sec="${CSS.escape(s.codigo)}"]`);
    if (nav) {
      nav.dataset.estado = completa || reqs.length === 0 ? 'ok' : 'pend';
      nav.querySelector('[data-nav-n]').textContent = reqs.length ? `${ok}/${reqs.length}` : '·';
    }
  }
  return a;
}

function pintarFaltantes(ctx, d, a) {
  const porClave = new Map(camposDe(ctx.f).map((c) => [c.clave, c]));
  const campos = a.falta.map((k) => porClave.get(k));
  const el = ctx.raiz.querySelector('[data-faltantes]');
  el.dataset.total = String(campos.length);
  montar(
    el,
    campos.length === 0
      ? h`<p class="faltantes__ok">${icono('check-circle')}<span>No falta ningún campo obligatorio.</span></p>`
      : h`<ul class="faltantes">
        ${campos.map((c) => h`<li><button type="button" class="faltante" data-ir-campo="${c.clave}">${icono('pen', 'i--sm')}<span>${c.etiqueta}</span></button></li>`)}
      </ul>`,
  );
}

function pintarRequisitos(ctx, d) {
  // Solo las filas de la lista de requisitos: la cabecera del caso («Próximo paso», «Para presentar») también usa
  // data-req para navegar y no tiene chip; tomarlas rompía la pestaña entera.
  ctx.raiz.querySelectorAll('li[data-req]').forEach((li) => {
    const chip = li.querySelector('[data-req-chip]');
    if (!chip) return;
    const aplica = d.aplican.get(li.dataset.req) !== false;
    li.dataset.aplica = String(aplica);
    const estado = li.dataset.estado;
    montar(chip, aplica ? chipEstadoSeguro(estado) : chipEstadoSeguro('NO_APLICA'));
  });
}

function aplicarCondiciones(ctx, d) {
  for (const c of camposDe(ctx.f)) {
    const caja = ctx.raiz.querySelector(`#campo-${CSS.escape(c.clave)}`);
    if (!caja) continue;
    const visible = d.visibles.has(c.clave);
    caja.dataset.oculto = String(!visible);
    caja.toggleAttribute('inert', !visible);
    caja.dataset.requerido = String(d.requeridos.has(c.clave));
  }
}

function pintarErrores(ctx) {
  for (const c of camposDe(ctx.f)) {
    const caja = ctx.raiz.querySelector(`#campo-${CSS.escape(c.clave)}`);
    const control = caja?.querySelector('input, select, textarea');
    if (!control) continue;
    control.id ||= `${c.clave}-ctl`;
    const msg = ctx.erroresServidor.get(c.clave) ?? ctx.erroresLocales.get(c.clave) ?? null;
    if ((control.getAttribute('aria-invalid') === 'true') !== Boolean(msg) || msg)
      pintarError(control, msg);
  }
}

function refrescar(ctx) {
  const d = derivar(ctx.f, ctx.datos);
  aplicarCondiciones(ctx, d);
  const a = pintarProgreso(ctx, d);
  pintarFaltantes(ctx, d, a);
  pintarRequisitos(ctx, d);
  pintarErrores(ctx);
  pintarEstado(ctx);
}

/* ------------------------------ servidor ------------------------------ */

function huella(ctx) {
  return JSON.stringify(cargaUtil(ctx.f, ctx.datos));
}

async function validarEnServidor(ctx) {
  const turno = ++ctx.turnoValidar;
  try {
    const r = await apiPost(`/expedientes/${ctx.id}/formulario/validar`, {
      datos: cargaUtil(ctx.f, ctx.datos),
    });
    if (turno !== ctx.turnoValidar || !ctx.panel.isConnected) return;
    ctx.erroresServidor = new Map((r.errores ?? []).map((e) => [e.campo, e.mensaje]));
    ctx.valido = (r.errores ?? []).length === 0;
    if (!ctx.valido && ctx.estado === 'sucio') ctx.estado = 'invalido';
    if (ctx.valido && ctx.estado === 'invalido') ctx.estado = 'sucio';
    refrescar(ctx);
    if (ctx.valido && ctx.estado === 'sucio') programarAutoguardado(ctx);
  } catch (e) {
    if (e instanceof ApiError && e.status === 0) return;
    manejarError(e, { silencioso: true });
  }
}

function marcarCambio(ctx) {
  ctx.datos = leerTodo(ctx.panel, ctx.f);
  ctx.erroresLocales = new Map();
  for (const c of camposDe(ctx.f)) {
    const msg = errorLocal(c, ctx.datos[c.clave]);
    if (msg) ctx.erroresLocales.set(c.clave, msg);
  }
  if (ctx.estado !== 'conflicto') ctx.estado = huella(ctx) === ctx.base ? 'limpio' : 'sucio';
  if (ctx.erroresLocales.size > 0 && ctx.estado === 'sucio') ctx.estado = 'invalido';
  refrescar(ctx);
  clearTimeout(ctx.tValidar);
  clearTimeout(ctx.tGuardar);
  if (ctx.estado === 'limpio') return;
  ctx.tValidar = setTimeout(() => validarEnServidor(ctx), ESPERA_VALIDAR);
}

function programarAutoguardado(ctx) {
  clearTimeout(ctx.tGuardar);
  ctx.tGuardar = setTimeout(() => {
    if (ctx.panel.isConnected && ctx.estado === 'sucio' && ctx.valido) guardar(ctx, true);
  }, ESPERA_AUTOGUARDAR);
}

function aceptarRespuesta(ctx, r) {
  ctx.f = r;
  ctx.base = huella(ctx);
  ctx.guardadoEn = new Date();
  ctx.estado = 'guardado';
  ctx.erroresServidor = new Map();
  ctx.raiz.querySelector('[data-rev]').textContent = `revisión ${r.version.revision}`;
  const sobrantes = r.descartados ?? [];
  if (sobrantes.length > 0) {
    const nombres = sobrantes.map((k) => camposDe(r).find((c) => c.clave === k)?.etiqueta ?? k);
    toast({
      titulo: 'Se descartaron valores que ya no aplican',
      texto: nombres.join(', '),
      tono: 'info',
    });
  }
  refrescar(ctx);
  ctx.k.avisarCambio?.(r);
}

function alConflicto(ctx, e) {
  ctx.estado = 'conflicto';
  ctx.revisionVigente = e.extra?.revisionVigente;
  ctx.raiz.querySelector('[data-conflicto]').hidden = false;
  refrescar(ctx);
}

async function guardar(ctx, silencioso = false) {
  if (ctx.guardando || ctx.estado === 'limpio') return;
  ctx.guardando = true;
  const previo = ctx.estado;
  ctx.estado = 'guardando';
  pintarEstado(ctx);
  try {
    const r = await apiPut(`/expedientes/${ctx.id}/formulario`, {
      datos: cargaUtil(ctx.f, ctx.datos),
      revision: ctx.revisionEnvio ?? ctx.f.version.revision,
    });
    ctx.revisionEnvio = undefined;
    aceptarRespuesta(ctx, r);
    if (!silencioso)
      toast({ titulo: 'Borrador guardado', texto: ctx.f.codigo, tono: 'success', duracion: 2600 });
  } catch (e) {
    ctx.estado = previo === 'guardando' ? 'sucio' : previo;
    tratarErrorGuardado(ctx, e, silencioso);
  } finally {
    ctx.guardando = false;
    pintarEstado(ctx);
  }
}

function tratarErrorGuardado(ctx, e, silencioso) {
  if (e instanceof ApiError && e.codigo === 'CONFLICTO_REVISION') return alConflicto(ctx, e);
  if (e instanceof ApiError && e.codigo === 'VERSION_NO_EDITABLE') {
    toast({ titulo: 'Este formulario ya no se puede editar', texto: e.detail, tono: 'warning' });
    return ctx.k.pestana('formulario', true);
  }
  if (e instanceof ApiError && e.status === 422 && e.campos.length > 0) {
    ctx.erroresServidor = new Map(e.campos.map((c) => [c.campo, c.mensaje]));
    ctx.estado = 'invalido';
    refrescar(ctx);
    ctx.raiz.querySelector('[aria-invalid="true"]')?.focus();
    return undefined;
  }
  return manejarError(e, {
    silencioso: silencioso && e.status === 0,
    titulo: 'No se pudo guardar el borrador',
  });
}

/**
 * El selector de fecha nativo muestra el formato del navegador (p. ej. 12/15/2025 en inglés): debajo se repite la
 * fecha en español para que no haya dudas de día y mes (S6-UI H-20).
 */
function ecoFecha(input) {
  let eco = input.parentElement?.querySelector(':scope > .field__eco');
  if (!eco) {
    eco = document.createElement('small');
    eco.className = 'field__eco';
    eco.setAttribute('aria-hidden', 'true'); // el lector ya anuncia la fecha del control
    input.after(eco);
  }
  eco.textContent = input.value ? formatearFecha(input.value) : '';
}

function ecoFechas(raiz) {
  raiz.querySelectorAll('input[type="date"]').forEach(ecoFecha);
}

/* ------------------------------ interacción ------------------------------ */

function irACampo(ctx, clave) {
  const caja = ctx.raiz.querySelector(`#campo-${CSS.escape(clave)}`);
  if (!caja) return;
  caja.scrollIntoView({ block: 'center', behavior: 'smooth' });
  caja.dataset.resalte = 'true';
  setTimeout(() => delete caja.dataset.resalte, 1600);
  caja.querySelector('input, select, textarea')?.focus({ preventScroll: true });
}

function irASeccion(ctx, codigo) {
  const sec = ctx.panel.querySelector(`#sec-${CSS.escape(codigo)}`);
  if (!sec) return;
  const suave = !globalThis.matchMedia('(prefers-reduced-motion: reduce)').matches;
  sec.scrollIntoView({ block: 'start', behavior: suave ? 'smooth' : 'auto' });
  sec
    .querySelector('input:not([disabled]), select:not([disabled]), textarea:not([disabled])')
    ?.focus({
      preventScroll: true,
    });
}

/** Marca en la navegación la sección que se está leyendo (IntersectionObserver, sin eventos de scroll). */
function vigilarSecciones(ctx) {
  if (!('IntersectionObserver' in globalThis)) return () => {};
  const secciones = [...ctx.panel.querySelectorAll('[data-sec]')];
  const visibles = new Set();
  const marcar = () => {
    const actual = [...secciones].reverse().find((s) => visibles.has(s)) ?? null;
    ctx.raiz.querySelectorAll('[data-ir-sec]').forEach((b) => {
      b.setAttribute('aria-current', String(actual?.dataset.sec === b.dataset.irSec));
    });
  };
  const obs = new IntersectionObserver(
    (entradas) => {
      for (const e of entradas) {
        if (e.isIntersecting) visibles.add(e.target);
        else visibles.delete(e.target);
      }
      marcar();
    },
    { rootMargin: '-160px 0px -55% 0px', threshold: 0 },
  );
  secciones.forEach((s) => obs.observe(s));
  return () => obs.disconnect();
}

async function cargarVigente(ctx) {
  ctx.raiz.querySelector('[data-conflicto]').hidden = true;
  await ctx.k.pestana('formulario', true);
}

function reintentarConMia(ctx) {
  if (ctx.revisionVigente) ctx.revisionEnvio = ctx.revisionVigente;
  ctx.raiz.querySelector('[data-conflicto]').hidden = true;
  ctx.estado = 'sucio';
  guardar(ctx);
}

function enlazar(ctx) {
  const { panel } = ctx;
  panel.addEventListener('input', (e) => {
    if (e.target instanceof HTMLElement && e.target.closest('[data-campo]')) marcarCambio(ctx);
  });
  panel.addEventListener('change', (e) => {
    if (e.target instanceof HTMLElement && e.target.closest('[data-campo]')) marcarCambio(ctx);
  });
  // pastilla ya elegida: pulsarla otra vez la quita
  const alPulsar = (e) => {
    const t = e.target instanceof Element ? e.target : null;
    const radio = t?.closest('.pill')?.querySelector('input[data-pill]');
    if (radio?.checked && !radio.disabled && ctx.f.editable && ctx.pillPrevio === radio) {
      radio.checked = false;
      marcarCambio(ctx);
    }
    ctx.pillPrevio = radio?.checked ? radio : null;
    const campo = t?.closest('[data-ir-campo]');
    if (campo) irACampo(ctx, campo.dataset.irCampo);
    const doc = t?.closest('[data-ir-doc]');
    if (doc) ctx.k.irADocumento(doc.dataset.irDoc);
    if (t?.closest('[data-guardar]')) guardar(ctx);
    if (t?.closest('[data-cargar-vigente]')) cargarVigente(ctx);
    if (t?.closest('[data-conservar]')) reintentarConMia(ctx);
    const sec = t?.closest('[data-ir-sec]');
    if (sec) irASeccion(ctx, sec.dataset.irSec);
  };
  ctx.raiz.addEventListener('click', alPulsar);
  panel.addEventListener('submit', (e) => {
    e.preventDefault();
    guardar(ctx);
  });
  const aviso = (e) => {
    if (ctx.panel.isConnected && ['sucio', 'invalido', 'conflicto'].includes(ctx.estado))
      e.preventDefault();
  };
  globalThis.addEventListener('beforeunload', aviso);
  const quitarGuardia = ponerGuardia(() => !retieneCambios(ctx));
  const vigilar = vigilarSecciones(ctx);
  ecoFechas(panel);
  panel.addEventListener('change', (e) => {
    if (e.target instanceof HTMLInputElement && e.target.type === 'date') ecoFecha(e.target);
  });
  return () => {
    ctx.raiz.removeEventListener('click', alPulsar);
    vigilar();
    globalThis.removeEventListener('beforeunload', aviso);
    quitarGuardia();
    clearTimeout(ctx.tValidar);
    clearTimeout(ctx.tGuardar);
    // lo pendiente de autoguardar se envía ya: cambiar de pestaña no debe perder lo escrito
    if (debeVaciar(ctx)) guardar(ctx, true);
  };
}

/* ------------------------------ pestaña ------------------------------ */

/** Tarjeta de avance en la columna derecha del caso, bajo «Próximo paso» (no hay un segundo lateral). */
function lateral(ro) {
  return h`<section class="panel form-avance" aria-labelledby="h-avance" data-lado-form>
    <div class="panel__head"><h2 id="h-avance">Formulario</h2><b class="pct" data-pct>0 %</b></div>
    <div class="progreso-linea">
      <div class="progreso-linea__txt"><span>Obligatorios completos</span><b data-avance-txt>0 de 0</b></div>
      <div class="progress" role="progressbar" aria-valuemin="0" aria-valuenow="0" aria-valuemax="0" aria-label="Campos obligatorios completos" data-avance><i style="--v: 0"></i></div>
    </div>
    <p class="estado-form" data-estado-form="limpio" role="status"></p>
    ${ro ? '' : h`<button class="btn btn--primary btn--block" type="button" data-guardar disabled>${icono('check', 'i--sm')}Guardar borrador</button>`}
    <div class="form-avance__falta"><span class="eyebrow">Campos que faltan</span><div data-faltantes></div></div>
    ${ro ? '' : h`<p class="field__hint">Se guarda solo al dejar de escribir. Puedes guardar el borrador aunque esté incompleto.</p>`}
  </section>`;
}

function navSecciones(f) {
  return h`<nav class="form-nav" aria-label="Secciones del formulario">
    ${f.secciones.map((s) => h`<button type="button" class="form-nav__item" data-ir-sec="${s.codigo}" data-estado="pend" aria-current="false"><span class="form-nav__marca" aria-hidden="true"></span><span class="form-nav__txt">${s.titulo}</span><span class="form-nav__n" data-nav-n>·</span></button>`)}
    <button type="button" class="form-nav__item" data-ir-sec="requisitos" data-estado="neutral" aria-current="false"><span class="form-nav__marca" aria-hidden="true"></span><span class="form-nav__txt">Requisitos</span><span class="form-nav__n">${f.requisitos.length}</span></button>
  </nav>`;
}

function panelRequisitos(f) {
  return h`<section class="panel form-sec" id="sec-requisitos" aria-labelledby="h-reqf" data-sec="requisitos">
    <div class="panel__head"><h2 id="h-reqf">Requisitos que aplican</h2><span class="panel__acc">${ayuda('Se recalculan al cambiar las respuestas que los condicionan. Los documentos se suben en la sección Documentos y las comprobaciones en Comprobaciones.', { titulo: 'Requisitos', etiqueta: 'Sobre los requisitos', alinear: 'end' })}</span></div>
    <ul class="reqs reqs--chicos">${f.requisitos.map((r) => h`<li data-req="${r.requisitoId}" data-estado="${r.estado}" data-aplica="${String(r.aplica)}"><span class="ico-chip ico-chip--sm">${icono(r.tipo === 'VERIFICACION' ? 'shield' : 'doc', 'i--sm')}</span><span class="reqs__txt"><strong>${r.nombre}</strong><small>${r.tipo === 'VERIFICACION' ? 'Verificación' : 'Documento'} · ${r.obligatorio ? 'Obligatorio' : 'Opcional'}</small></span><span data-req-chip></span></li>`)}</ul>
  </section>`;
}

function cabeceraForm(f, ro, motivoRo) {
  return h`<div class="form-cab">
    <div class="form-cab__chips">
      <span class="chip" data-tone="violet">${icono('file-check', 'i--sm')}<span>Formulario v${f.formulario.numero}</span></span>
      <span class="chip" data-tone="neutral"><span data-rev>revisión ${f.version.revision}</span></span>
      <span class="form-cab__fuente">Fuente: ${f.formulario.fuente} · revisada el ${formatearFecha(f.formulario.fechaRevision)}</span>
    </div>
    ${ro ? h`<p class="banner" role="note">${icono('lock')}<span>${motivoRo}</span></p>` : ''}
    <div class="banner banner--warning" data-conflicto role="alert" hidden>${icono('alert')}<span><strong>Otra persona guardó una versión más reciente.</strong> Tus cambios no se guardaron.</span>
      <span class="banner__acciones"><button class="btn btn--secondary btn--sm" type="button" data-cargar-vigente>Cargar la versión vigente</button><button class="btn btn--ghost btn--sm" type="button" data-conservar>Conservar lo mío y reintentar</button></span></div>
  </div>`;
}

function motivoSoloLectura(f, k) {
  if (k.x.nivel === 'REVISOR') return 'Como revisor puedes leer el formulario, pero no editarlo.';
  const estado = f.version.estado.toLowerCase().replaceAll('_', ' ');
  return `Esta versión de los datos está ${estado}: solo se puede consultar.`;
}

/** Inserta la tarjeta de avance en la columna «Próximo paso» del contenedor del caso. */
function montarLateral(k, ro) {
  const hueco = k.cont.querySelector('[data-lado-tab]');
  if (hueco) montar(hueco, lateral(ro));
}

/** @param {{ x: any, pestana: Function, irADocumento: Function }} k controlador del expediente */
export async function cargar(k) {
  const id = k.x.id;
  const [f, paises] = await Promise.all([
    apiGet(`/expedientes/${id}/formulario`),
    nacionalidades(),
  ]);
  const ro = !f.editable || k.x.nivel === 'REVISOR';
  const datos = f.datos ?? {};
  const frag = h`<form class="form-din stack" style="--stack: 1.1rem" novalidate data-form-din aria-label="Formulario del expediente">
    ${cabeceraForm(f, ro, motivoSoloLectura(f, k))}
    ${navSecciones(f)}
    ${f.secciones.map((s) => seccionHtml(s, datos, ro, paises))}
    ${panelRequisitos(f)}
  </form>`;
  return {
    frag,
    alMontar(panel) {
      montarLateral(k, ro);
      const ctx = {
        k,
        id,
        f,
        panel,
        raiz: k.cont,
        datos: { ...datos },
        estado: 'limpio',
        valido: true,
        guardando: false,
        erroresLocales: new Map(),
        erroresServidor: new Map(),
        turnoValidar: 0,
        guardadoEn: null,
      };
      ctx.datos = leerTodo(panel, f);
      ctx.base = huella(ctx);
      refrescar(ctx);
      const limpiar = enlazar(ctx);
      return () => {
        limpiar();
        const slot = k.cont.querySelector('[data-lado-tab]');
        if (slot) montar(slot, h``);
      };
    },
  };
}
