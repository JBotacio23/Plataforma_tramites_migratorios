import { h, montar } from '../core/html.js';
import { formatearFechaHora } from '../core/format.js';
import { icono } from '../core/iconos.js';
import { manejarError } from './errores.js';
import { validarAlSalir, validarFormulario } from './formulario.js';

function esperarCierre(dialogo) {
  return new Promise((resolve) => {
    dialogo.addEventListener('close', () => resolve(dialogo.returnValue), { once: true });
  });
}

/**
 * ConfirmSensible (HU-136, A27): muestra la persona y el caso afectados antes de una accion sensible.
 * Dialog nativo: foco atrapado y devolucion de foco al elemento que lo abrio.
 * @param {{ titulo: string, mensaje: string, hechos?: Array<[string, string]>, confirmar?: string, cancelar?: string, tono?: 'danger'|'primary' }} o
 * @returns {Promise<boolean>}
 */
export async function confirmarSensible({
  titulo,
  mensaje,
  hechos = [],
  confirmar = 'Confirmar',
  cancelar = 'Cancelar',
  tono = 'danger',
}) {
  const origen = document.activeElement;
  const d = document.createElement('dialog');
  d.className = 'dialog';
  d.setAttribute('aria-labelledby', 'dlg-titulo');
  d.setAttribute('aria-describedby', 'dlg-msg');
  montar(
    d,
    h`<form method="dialog" class="dialog__body">
      <h2 id="dlg-titulo">${titulo}</h2>
      <p id="dlg-msg" class="text-2">${mensaje}</p>
      ${
        hechos.length
          ? h`<dl class="dialog__facts">${hechos.map(([k, v]) => h`<div><dt>${k}</dt><dd>${v}</dd></div>`)}</dl>`
          : ''
      }
      <div class="dialog__foot">
        <button class="btn btn--ghost" value="no" autofocus>${cancelar}</button>
        <button class="btn ${tono === 'danger' ? 'btn--danger' : 'btn--primary'}" value="si" data-testid="confirmar-accion">${confirmar}</button>
      </div>
    </form>`,
  );
  document.body.append(d);
  d.showModal();
  const valor = await esperarCierre(d);
  d.remove();
  if (origen instanceof HTMLElement) origen.focus();
  return valor === 'si';
}

/**
 * Hoja inferior (A24): dialog con arrastre para cerrar (velocidad > 0,11 px/ms o 30 % de la altura).
 * @param {HTMLDialogElement} hoja
 */
export function hacerHojaArrastrable(hoja) {
  const asa = hoja.querySelector('.sheet__grab');
  if (!asa) return;
  let inicio = 0;
  let t0 = 0;
  let arrastrando = false;
  asa.addEventListener('pointerdown', (e) => {
    if (arrastrando) return;
    arrastrando = true;
    inicio = e.clientY;
    t0 = performance.now();
    asa.setPointerCapture(e.pointerId);
    hoja.style.transition = 'none';
  });
  asa.addEventListener('pointermove', (e) => {
    if (!arrastrando) return;
    const dy = e.clientY - inicio;
    const amortiguado = dy < 0 ? dy * 0.12 : dy;
    hoja.style.transform = `translateY(${amortiguado}px)`;
  });
  const soltar = (e) => {
    if (!arrastrando) return;
    arrastrando = false;
    const dy = e.clientY - inicio;
    const velocidad = dy / Math.max(1, performance.now() - t0);
    hoja.style.transition = '';
    hoja.style.transform = '';
    if (dy > hoja.offsetHeight * 0.3 || velocidad > 0.11) hoja.close();
  };
  asa.addEventListener('pointerup', soltar);
  asa.addEventListener('pointercancel', soltar);
}

/** Cierra un dialog al pulsar el fondo (backdrop). */
export function cerrarAlPulsarFondo(dialogo) {
  dialogo.addEventListener('click', (e) => {
    if (e.target === dialogo) dialogo.close();
  });
}

export function botonCerrar(etiqueta = 'Cerrar') {
  return h`<button class="btn-icon" type="button" data-cerrar aria-label="${etiqueta}">${icono('x')}</button>`;
}

let contadorDialogos = 0;

function crearDialogoForm({ n, titulo, descripcion, cuerpo, confirmar, cancelar, tono, ancho }) {
  const d = document.createElement('dialog');
  d.className = 'dialog dialog--form';
  if (ancho) d.style.setProperty('--dlg-w', ancho);
  d.setAttribute('aria-labelledby', `dlg-t-${n}`);
  if (descripcion) d.setAttribute('aria-describedby', `dlg-d-${n}`);
  montar(
    d,
    h`<form class="dialog__body" novalidate>
      <header class="dialog__head">
        <div>
          <h2 id="dlg-t-${n}">${titulo}</h2>
          ${descripcion ? h`<p id="dlg-d-${n}" class="text-2">${descripcion}</p>` : ''}
        </div>
        <button class="btn-icon" type="button" data-cerrar aria-label="Cerrar">${icono('x')}</button>
      </header>
      <div class="form-summary" data-resumen role="alert" tabindex="-1" hidden></div>
      <div class="dialog__fields">${cuerpo}</div>
      <div class="dialog__foot">
        ${cancelar === null ? '' : h`<button class="btn btn--ghost" type="button" data-cerrar>${cancelar}</button>`}
        ${confirmar === null ? '' : h`<button class="btn ${tono === 'danger' ? 'btn--danger' : 'btn--primary'}" type="submit">${confirmar}</button>`}
      </div>
    </form>`,
  );
  return d;
}

/** Cierre por Esc, fondo y botones [data-cerrar]; bloqueado mientras se envia. */
function enlazarCierre(d, estado) {
  d.addEventListener('cancel', (e) => {
    if (estado.ocupado) e.preventDefault();
  });
  d.addEventListener('click', (e) => {
    const pideCierre =
      e.target === d || (e.target instanceof Element && e.target.closest('[data-cerrar]'));
    if (pideCierre) estado.cerrar();
  });
}

/** Envio: valida, marca ocupado, delega en alEnviar y traduce errores del API a campos. */
function enlazarEnvio(d, form, alEnviar, estado) {
  const enviar = form.querySelector('[type="submit"]');
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (estado.ocupado || !alEnviar || !validarFormulario(form)) return;
    estado.ocupado = true;
    enviar?.setAttribute('aria-busy', 'true');
    try {
      const valor = await alEnviar(form, d);
      estado.ocupado = false;
      if (valor !== false) estado.cerrar(valor ?? true);
    } catch (err) {
      manejarError(err, { form });
    } finally {
      estado.ocupado = false;
      enviar?.removeAttribute('aria-busy');
    }
  });
}

/**
 * Dialogo con formulario (A27): cabecera, resumen de errores, campos, pie con acciones.
 * Se abre como modal nativo (hoja inferior en movil), valida, muestra estado ocupado y errores de campo del API
 * (ProblemDetail.campos -> junto a cada input por `name`). Se cierra con Esc, fondo, X o al terminar con exito.
 * @param {{ titulo: string, descripcion?: string, cuerpo?: import('../core/html.js').Fragmento, confirmar?: string, cancelar?: string|null, tono?: 'primary'|'danger', alAbrir?: (form: HTMLFormElement, d: HTMLDialogElement) => void, alEnviar?: (form: HTMLFormElement, d: HTMLDialogElement) => Promise<unknown>, ancho?: string }} o
 * @returns {Promise<unknown>} valor devuelto por alEnviar, o null si se cancela
 */
export function abrirDialogo({
  titulo,
  descripcion = '',
  cuerpo = h``,
  confirmar = 'Guardar',
  cancelar = 'Cancelar',
  tono = 'primary',
  alAbrir,
  alEnviar,
  ancho = '',
}) {
  const origen = document.activeElement;
  contadorDialogos += 1;
  const d = crearDialogoForm({
    n: contadorDialogos,
    titulo,
    descripcion,
    cuerpo,
    confirmar,
    cancelar,
    tono,
    ancho,
  });
  document.body.append(d);
  const form = d.querySelector('form');
  let resultado = null;
  const estado = {
    ocupado: false,
    cerrar(valor = null) {
      if (estado.ocupado) return;
      resultado = valor;
      d.close();
    },
  };
  enlazarCierre(d, estado);
  validarAlSalir(form);
  enlazarEnvio(d, form, alEnviar, estado);

  return new Promise((resolve) => {
    d.addEventListener(
      'close',
      () => {
        setTimeout(() => d.remove(), 320);
        if (origen instanceof HTMLElement && origen.isConnected)
          origen.focus({ preventScroll: true });
        resolve(resultado);
      },
      { once: true },
    );
    d.showModal();
    alAbrir?.(form, d);
    (form.querySelector('[autofocus]') ?? form.querySelector('input, select, textarea'))?.focus({
      preventScroll: true,
    });
  });
}

/**
 * Muestra un enlace de un solo uso (invitacion o recuperacion): el servidor no lo vuelve a entregar.
 * @param {{ titulo: string, descripcion: string, enlace: string, expiraEn?: string, etiqueta?: string }} o
 */
export function mostrarEnlaceUnico({ titulo, descripcion, enlace, expiraEn, etiqueta = 'Enlace' }) {
  return abrirDialogo({
    titulo,
    descripcion,
    confirmar: null,
    cancelar: 'Listo, ya lo copié',
    cuerpo: h`<div class="linkbox">
      <span class="banner banner--warning" role="note">${icono('alert')}<span><strong>Se muestra una sola vez.</strong> Cópialo ahora: al cerrar esta ventana no podrás volver a verlo.${expiraEn ? h` Caduca el ${formatearFechaHora(expiraEn)}.` : ''}</span></span>
      <label class="field__label" for="enlace-unico">${etiqueta}</label>
      <div class="linkbox__row">
        <input class="input" id="enlace-unico" type="text" readonly value="${enlace}" data-testid="enlace-unico" />
        <button class="btn btn--secondary" type="button" data-copiar>${icono('copy')}<span>Copiar</span></button>
      </div>
      <p class="field__hint" data-copiado role="status"></p>
    </div>`,
    alAbrir: (form) => {
      const campo = form.querySelector('#enlace-unico');
      const aviso = form.querySelector('[data-copiado]');
      const boton = form.querySelector('[data-copiar]');
      campo.addEventListener('focus', () => campo.select());
      boton.addEventListener('click', async () => {
        let ok = false;
        try {
          await navigator.clipboard.writeText(enlace);
          ok = true;
        } catch {
          campo.select();
          ok = document.execCommand?.('copy') ?? false;
        }
        aviso.textContent = ok
          ? 'Enlace copiado al portapapeles.'
          : 'No se pudo copiar automáticamente: selecciónalo y cópialo a mano.';
        boton.dataset.hecho = String(ok);
      });
    },
  });
}
