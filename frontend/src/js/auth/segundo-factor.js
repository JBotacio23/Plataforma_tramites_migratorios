// A01 · segundo factor OBLIGATORIO tras la clave: activar (QR + códigos) o verificar (código o recuperación).
import { ApiError, apiPost } from '../core/api.js';
import { bloqueCodigos, bloqueQr, iniciarCodigos } from '../components/codigos-recuperacion.js';
import { mensajeDe } from '../components/errores.js';
import { montar } from '../core/html.js';

const MODOS = {
  app: {
    operacion: 'verificar',
    etiqueta: 'Código de 6 dígitos',
    ayuda: 'Ábrelo en tu aplicación de autenticación.',
    cambiar: 'Usar un código de recuperación',
    modo: 'numeric',
    largo: 6,
    autocompletar: 'one-time-code',
  },
  recuperacion: {
    operacion: 'recuperar',
    etiqueta: 'Código de recuperación',
    ayuda: 'Uno de los códigos que guardaste al activar. Quedará usado.',
    cambiar: 'Usar el código de la aplicación',
    modo: 'text',
    largo: 20,
    autocompletar: 'off',
  },
};

const paso = (nombre) => document.querySelector(`[data-paso="${nombre}"]`);
const cajaDe = (form) => form.closest('[data-paso]').querySelector('[data-alerta-2fa]');

/** Muestra el paso del código con las etiquetas del modo (app o recuperación). */
function aplicarModo(modo) {
  const m = MODOS[modo];
  const raiz = paso('codigo');
  const campo = raiz.querySelector('input[name="codigo"]');
  raiz.querySelector('[data-codigo-etiqueta]').textContent = m.etiqueta;
  raiz.querySelector('[data-codigo-ayuda]').textContent = m.ayuda;
  raiz.querySelector('[data-cambiar-modo]').textContent = m.cambiar;
  campo.inputMode = m.modo;
  campo.maxLength = m.largo;
  campo.autocomplete = m.autocompletar;
  campo.value = '';
  cajaDe(campo.form).hidden = true;
  campo.focus({ preventScroll: true });
}

/** Estado pendiente caducado o invalidado: vuelta a la clave. */
function caducado(ui) {
  ui.reiniciar({
    tono: 'info',
    titulo: 'La verificación caducó',
    texto: 'Escribe de nuevo tu correo y tu clave.',
  });
}

function fallo(ui, err, form, boton) {
  if (!(err instanceof ApiError)) throw err;
  if (err.status === 401) return caducado(ui);
  const caja = cajaDe(form);
  const campo = form.elements.namedItem('codigo');
  campo.value = '';
  ui.sacudir();
  if (err.codigo === 'INTENTOS_EXCEDIDOS' || err.codigo === 'LIMITE_EXCEDIDO') {
    ui.bloqueo(err, caja, boton);
  } else {
    ui.alerta(caja, { tono: 'danger', titulo: 'No pudimos verificarlo', texto: mensajeDe(err) });
    campo.focus();
  }
  return undefined;
}

/** Envía el código del formulario a `/auth/2fa/<operacion>` y llama a `alExito` con la respuesta. */
function enviarCodigo(ui, form, operacion, alExito) {
  const boton = form.querySelector('[type="submit"]');
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (boton.getAttribute('aria-busy') === 'true' || boton.disabled) return;
    const campo = form.elements.namedItem('codigo');
    const codigo = campo.value.replace(/\s+/g, '');
    if (!codigo) {
      campo.focus();
      return;
    }
    boton.setAttribute('aria-busy', 'true');
    try {
      alExito(await apiPost(`/auth/2fa/${operacion()}`, { codigo }, { publico: true }));
    } catch (err) {
      fallo(ui, err, form, boton);
    } finally {
      boton.removeAttribute('aria-busy');
    }
  });
}

/** Casilla «ya los guardé» que habilita el botón de entrar. */
function enlazarGuardados(ui) {
  const guardados = paso('codigos').querySelector('[data-guardados]');
  const continuar = paso('codigos').querySelector('[data-continuar]');
  guardados.addEventListener('change', () => {
    continuar.disabled = !guardados.checked;
  });
  continuar.addEventListener('click', () => ui.entrar());
}

/** Abandonar el inicio de sesión pendiente. */
function enlazarCancelar(ui) {
  document.querySelectorAll('[data-cancelar-2fa]').forEach((b) =>
    b.addEventListener('click', async () => {
      try {
        await apiPost('/auth/2fa/cancelar', undefined, { publico: true });
      } catch {
        /* aunque falle, el estado pendiente caduca solo */
      }
      ui.reiniciar(null);
    }),
  );
}

/**
 * @param {{ irAPaso: (n: string) => void, alerta: (caja: Element, o: object) => void, sacudir: () => void,
 *   bloqueo: (err: ApiError, caja: Element, boton: HTMLButtonElement) => void, entrar: () => void,
 *   reiniciar: (aviso: object) => void }} ui
 */
export function iniciarSegundoFactor(ui) {
  if (!paso('codigo')) return { abrir: () => {} };
  let modo = 'app';

  enviarCodigo(
    ui,
    paso('codigo').querySelector('form'),
    () => MODOS[modo].operacion,
    () => ui.entrar(),
  );
  enviarCodigo(
    ui,
    paso('enrolar').querySelector('form'),
    () => 'activar',
    (r) => {
      montar(paso('codigos').querySelector('[data-codigos-zona]'), bloqueCodigos(r.codigos));
      ui.irAPaso('codigos');
    },
  );
  iniciarCodigos(paso('codigos'));
  enlazarGuardados(ui);
  enlazarCancelar(ui);

  paso('codigo')
    .querySelector('[data-cambiar-modo]')
    .addEventListener('click', () => {
      modo = modo === 'app' ? 'recuperacion' : 'app';
      aplicarModo(modo);
    });

  return {
    /** Abre el paso que corresponde tras una clave correcta. */
    async abrir(enrolar) {
      if (!enrolar) {
        modo = 'app';
        ui.irAPaso('codigo');
        aplicarModo(modo);
        return;
      }
      const r = await apiPost('/auth/2fa/enrolar', undefined, { publico: true });
      montar(paso('enrolar').querySelector('[data-qr-zona]'), bloqueQr(r));
      paso('enrolar').querySelector('input[name="codigo"]').value = '';
      ui.irAPaso('enrolar');
    },
  };
}
