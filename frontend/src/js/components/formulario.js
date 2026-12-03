import { h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';
import { coincide, correo, fortalezaClave, longitudMinima, requerido } from '../core/validate.js';

/**
 * Reglas declarativas en data-validate: requerido | correo | min:N | coincide:#idOtro (separadas por espacio).
 * @param {HTMLInputElement} campo
 * @returns {string|null}
 */
export function validarCampo(campo) {
  const reglas = (campo.dataset.validate ?? '').split(/\s+/).filter(Boolean);
  for (const regla of reglas) {
    let msg = null;
    if (regla === 'requerido') msg = requerido(campo.value);
    else if (regla === 'correo') msg = correo(campo.value);
    else if (regla.startsWith('min:'))
      msg = campo.value ? longitudMinima(campo.value, Number(regla.slice(4))) : null;
    else if (regla.startsWith('coincide:')) {
      const otro = campo.form?.querySelector(regla.slice(9));
      msg = otro && campo.value ? coincide(campo.value, otro.value) : null;
    }
    if (msg) return msg;
  }
  return null;
}

export function pintarError(campo, mensaje) {
  const envoltorio = campo.closest('.field');
  if (!envoltorio) return;
  let zona = envoltorio.querySelector('.field__error');
  if (!mensaje) {
    zona?.remove();
    envoltorio.classList.remove('field--error');
    campo.removeAttribute('aria-invalid');
    return;
  }
  if (!zona) {
    zona = document.createElement('p');
    zona.className = 'field__error';
    zona.id = `${campo.id}-err`;
    envoltorio.append(zona);
    const previo = campo.getAttribute('aria-describedby');
    campo.setAttribute('aria-describedby', previo ? `${previo} ${zona.id}` : zona.id);
  }
  montar(zona, h`${icono('alert', 'i--sm')}<span>${mensaje}</span>`);
  envoltorio.classList.add('field--error');
  campo.setAttribute('aria-invalid', 'true');
}

/**
 * Valida un formulario: marca errores por campo, muestra un resumen enfocable y devuelve si es valido.
 * @param {HTMLFormElement} form
 */
export function validarFormulario(form) {
  const campos = [...form.querySelectorAll('[data-validate]')];
  const errores = [];
  for (const c of campos) {
    const msg = validarCampo(c);
    pintarError(c, msg);
    if (msg) errores.push({ campo: c, msg });
  }
  const resumen = form.querySelector('[data-resumen]');
  if (resumen) {
    if (errores.length === 0) {
      resumen.hidden = true;
    } else {
      montar(
        resumen,
        h`<strong>Revisa ${errores.length === 1 ? 'este campo' : 'estos campos'}:</strong><ul>${errores.map(
          ({ campo, msg }) => {
            const etiqueta =
              form.querySelector(`label[for="${campo.id}"]`)?.firstChild?.textContent?.trim() ??
              campo.name;
            return h`<li>${etiqueta}: ${msg}</li>`;
          },
        )}</ul>`,
      );
      resumen.hidden = false;
      resumen.focus();
    }
  }
  if (errores.length && !resumen) errores[0].campo.focus();
  return errores.length === 0;
}

/** Quita los errores de campo y el resumen de un formulario. */
export function limpiarErrores(form) {
  form.querySelectorAll('.field--error').forEach((f) => {
    f.classList.remove('field--error');
    f.querySelector('.field__error')?.remove();
    f.querySelector('[aria-invalid]')?.removeAttribute('aria-invalid');
  });
  const resumen = form.querySelector('[data-resumen]');
  if (resumen) resumen.hidden = true;
}

/** Valida cada campo al salir de el y limpia el error al corregirlo. */
export function validarAlSalir(form) {
  form.addEventListener('focusout', (e) => {
    const c = e.target;
    if (c instanceof HTMLInputElement && c.dataset.validate && c.value !== '')
      pintarError(c, validarCampo(c));
  });
  form.addEventListener('input', (e) => {
    const c = e.target;
    if (c instanceof HTMLInputElement && c.closest('.field--error'))
      pintarError(c, validarCampo(c));
  });
}

/** Boton "mostrar/ocultar" de un campo de clave. */
export function iniciarMostrarClave(raiz = document) {
  raiz.querySelectorAll('[data-toggle-pass]').forEach((boton) => {
    const campo = document.getElementById(boton.getAttribute('data-toggle-pass') ?? '');
    if (!campo) return;
    boton.addEventListener('click', () => {
      const visible = campo.type === 'text';
      campo.type = visible ? 'password' : 'text';
      boton.setAttribute('aria-pressed', String(!visible));
      boton.setAttribute('aria-label', visible ? 'Mostrar clave' : 'Ocultar clave');
      montar(boton, icono(visible ? 'eye' : 'x'));
    });
  });
}

/** Medidor de fortaleza (solo orientativo; la politica real la valida el servidor). */
export function iniciarMedidor(campo, medidor, texto) {
  const etiquetas = ['', 'Débil', 'Aceptable', 'Buena', 'Fuerte'];
  campo.addEventListener('input', () => {
    const n = fortalezaClave(campo.value);
    medidor.dataset.level = String(n);
    if (texto)
      texto.textContent = campo.value
        ? `Fortaleza: ${etiquetas[n]}`
        : 'Usa 12 caracteres o más, con mayúsculas, números y símbolos.';
  });
}

/** OTP de 6 cajas: avance automatico, retroceso y pegado de codigo completo. */
export function iniciarOtp(contenedor) {
  const cajas = [...contenedor.querySelectorAll('input')];
  cajas.forEach((c, i) => {
    c.addEventListener('input', () => {
      c.value = c.value.replace(/\D/g, '').slice(-1);
      if (c.value && cajas[i + 1]) cajas[i + 1].focus();
    });
    c.addEventListener('keydown', (e) => {
      if (e.key === 'Backspace' && !c.value && cajas[i - 1]) cajas[i - 1].focus();
      if (e.key === 'ArrowLeft' && cajas[i - 1]) cajas[i - 1].focus();
      if (e.key === 'ArrowRight' && cajas[i + 1]) cajas[i + 1].focus();
    });
    c.addEventListener('paste', (e) => {
      const digitos = (e.clipboardData?.getData('text') ?? '').replace(/\D/g, '').slice(0, 6);
      if (!digitos) return;
      e.preventDefault();
      cajas.forEach((x, k) => {
        x.value = digitos[k] ?? '';
      });
      cajas[Math.min(digitos.length, 5)].focus();
    });
  });
}
