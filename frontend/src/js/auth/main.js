// Paginas publicas de acceso conectadas a la API (A01 login, A02 recuperar, A03 invitacion).
import { ApiError, apiGet, apiPost } from '../core/api.js';
import { iniciarSegundoFactor } from './segundo-factor.js';
import { manejarError, mensajeDe } from '../components/errores.js';
import {
  iniciarMedidor,
  iniciarMostrarClave,
  validarAlSalir,
  validarFormulario,
} from '../components/formulario.js';
import { h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';
import { destinoSeguro, tokenDeEnlace } from '../core/navegacion.js';
import { ROLES } from '../core/sesion.js';
import { aplicarMovimiento } from '../motion/movimiento.js';
import { iniciarSpeedInsights } from '../core/speed-insights.js';

document.documentElement.classList.add('js');
document.documentElement.dataset.js = 'listo';
aplicarMovimiento();
iniciarSpeedInsights();

iniciarMostrarClave();

const parametros = new URLSearchParams(globalThis.location.search);
const tarjeta = document.querySelector('[data-tarjeta]');

/** Muestra un paso del flujo (data-paso) y oculta los demas. */
function irAPaso(nombre) {
  const raiz = document.querySelector('[data-pasos]');
  if (!raiz) return;
  raiz.querySelectorAll('[data-paso]').forEach((p) => {
    p.hidden = p.dataset.paso !== nombre;
  });
  const visible = raiz.querySelector(`[data-paso="${nombre}"]`);
  const destino = visible?.querySelector('input:not([type="hidden"]), h1[tabindex]');
  destino?.focus({ preventScroll: true });
}

/** Sacudida breve de la tarjeta ante un error (se anula con movimiento reducido). */
function sacudir() {
  if (!tarjeta) return;
  tarjeta.classList.remove('is-shake');
  void tarjeta.offsetWidth; // reinicia la animacion
  tarjeta.classList.add('is-shake');
}

const ICONO_ALERTA = {
  danger: 'x-circle',
  warning: 'clock',
  info: 'info',
  success: 'check-circle',
};

/**
 * Aviso de la tarjeta (role=alert): tono, titulo, detalle y, si hay espera, cuenta regresiva.
 * @param {HTMLElement} caja
 * @param {{ tono: 'danger'|'warning'|'info'|'success', titulo: string, texto?: string, ref?: string }} o
 */
function alerta(caja, { tono, titulo, texto = '', ref = '' }) {
  caja.dataset.tone = tono;
  montar(
    caja,
    h`<span class="auth-alert__ico">${icono(ICONO_ALERTA[tono])}</span>
    <div class="auth-alert__txt"><strong>${titulo}</strong>${texto ? h`<span>${texto}</span>` : ''}${ref ? h`<small>Referencia de soporte: ${ref}</small>` : ''}<span class="auth-alert__cuenta" data-cuenta hidden></span></div>`,
  );
  caja.hidden = false;
}

/** Cuenta regresiva mm:ss; devuelve la funcion que la cancela. */
function cuentaRegresiva(caja, segundos, alTerminar) {
  const salida = caja.querySelector('[data-cuenta]');
  const fin = Date.now() + segundos * 1000;
  let temporizador = null;
  const pintar = () => {
    const restante = Math.max(0, Math.ceil((fin - Date.now()) / 1000));
    if (restante === 0) {
      clearInterval(temporizador);
      alTerminar();
      return;
    }
    const m = String(Math.floor(restante / 60)).padStart(2, '0');
    const s = String(restante % 60).padStart(2, '0');
    if (salida) {
      salida.hidden = false;
      salida.textContent = `Podrás intentarlo de nuevo en ${m}:${s}`;
    }
  };
  pintar();
  temporizador = setInterval(pintar, 1000);
  return () => clearInterval(temporizador);
}

function ocupado(boton, valor) {
  if (valor) boton?.setAttribute('aria-busy', 'true');
  else boton?.removeAttribute('aria-busy');
}

/* ---------------------------- A01 · login ---------------------------- */
const AVISOS_RETORNO = {
  'clave=restablecida': {
    tono: 'success',
    titulo: 'Clave actualizada',
    texto: 'Ya puedes iniciar sesión con tu nueva clave.',
  },
  'cuenta=creada': {
    tono: 'success',
    titulo: 'Cuenta creada',
    texto:
      'Inicia sesión con tu correo y tu clave. Después activarás la verificación en dos pasos.',
  },
  'sesion=caducada': {
    tono: 'info',
    titulo: 'Tu sesión terminó',
    texto: 'Por seguridad se cierra tras un rato sin actividad. Ingresa de nuevo.',
  },
  'sesion=cerrada': { tono: 'info', titulo: 'Sesión cerrada', texto: 'Hasta pronto.' },
};

/** Muestra el aviso de otros flujos (clave restablecida, cuenta creada, sesion terminada). */
function mostrarAvisoDeRetorno(caja) {
  if (!caja) return;
  for (const [par, aviso] of Object.entries(AVISOS_RETORNO)) {
    const [k, v] = par.split('=');
    if (parametros.get(k) === v) alerta(caja, aviso);
  }
}

function avisoPorBloqueo(codigo) {
  const bloqueo = codigo === 'INTENTOS_EXCEDIDOS';
  return {
    tono: 'warning',
    titulo: bloqueo ? 'Acceso bloqueado temporalmente' : 'Demasiados intentos seguidos',
    texto: bloqueo
      ? 'Hubo varios intentos fallidos. Por seguridad esperamos un poco antes de dejarte intentar otra vez.'
      : 'Espera un momento antes de volver a intentarlo.',
  };
}

/** Bloqueo o limite: aviso y cuenta regresiva que reactiva el boton. Devuelve la funcion que la cancela. */
function manejarBloqueo(err, caja, boton) {
  alerta(caja, avisoPorBloqueo(err.codigo));
  if (!err.retryAfter) return null;
  boton.disabled = true;
  return cuentaRegresiva(caja, err.retryAfter, () => {
    boton.disabled = false;
    alerta(caja, { tono: 'info', titulo: 'Ya puedes intentarlo de nuevo' });
  });
}

/** Errores del login que no son bloqueo. */
function manejarFalloLogin(err, { caja, form, clave }) {
  if (err.codigo === 'CREDENCIALES_INVALIDAS') {
    alerta(caja, {
      tono: 'danger',
      titulo: 'Correo o clave incorrectos',
      texto: 'Revísalos e inténtalo de nuevo. Si no recuerdas tu clave, puedes recuperarla.',
    });
    clave.focus();
  } else if (err.campos.length) {
    manejarError(err, { form });
  } else {
    alerta(caja, {
      tono: 'danger',
      titulo: err.status === 0 ? 'Sin conexión' : 'No pudimos iniciar tu sesión',
      texto: mensajeDe(err),
      ref: err.correlacion.slice(0, 8),
    });
  }
}

const esBloqueo = (err) => err.codigo === 'INTENTOS_EXCEDIDOS' || err.codigo === 'LIMITE_EXCEDIDO';

const entrar = () => globalThis.location.assign(destinoSeguro(parametros.get('volver')));

/** Envia la clave; el segundo factor es obligatorio, asi que siempre sigue un paso mas. */
async function enviarLogin(form, clave, segundoFactor) {
  const respuesta = await apiPost(
    '/auth/login',
    { email: form.elements.namedItem('email').value.trim(), clave: clave.value },
    { publico: true },
  );
  clave.value = '';
  if (respuesta?.requiere2fa) await segundoFactor.abrir(respuesta.enrolar);
  else entrar();
}

function iniciarLogin(form) {
  const caja = document.querySelector('[data-alerta]');
  const boton = form.querySelector('[type="submit"]');
  const clave = form.elements.namedItem('clave');
  let cancelarCuenta = null;
  mostrarAvisoDeRetorno(caja);
  const segundoFactor = iniciarSegundoFactor({
    irAPaso,
    alerta,
    sacudir,
    bloqueo: manejarBloqueo,
    entrar,
    reiniciar: (aviso) => {
      irAPaso('credenciales');
      if (aviso && caja) alerta(caja, aviso);
      else if (caja) caja.hidden = true;
    },
  });

  async function alEnviar(e) {
    e.preventDefault();
    if (boton?.getAttribute('aria-busy') === 'true' || boton?.disabled) return;
    if (!validarFormulario(form)) return;
    cancelarCuenta?.();
    if (caja) caja.hidden = true;
    ocupado(boton, true);
    try {
      await enviarLogin(form, clave, segundoFactor);
    } catch (err) {
      if (!(err instanceof ApiError)) throw err;
      clave.value = '';
      sacudir();
      if (esBloqueo(err)) cancelarCuenta = manejarBloqueo(err, caja, boton);
      else manejarFalloLogin(err, { caja, form, clave });
      caja?.focus({ preventScroll: true });
    } finally {
      ocupado(boton, false);
    }
  }
  form.addEventListener('submit', alEnviar);
}

/* ---------------------------- A02 · recuperar ---------------------------- */
function iniciarRecuperar(form) {
  const boton = form.querySelector('[type="submit"]');
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (boton?.getAttribute('aria-busy') === 'true') return;
    if (!validarFormulario(form)) return;
    ocupado(boton, true);
    try {
      const r = await apiPost(
        '/auth/recuperacion/solicitar',
        { email: form.elements.namedItem('email').value.trim() },
        { publico: true },
      );
      const msg = document.querySelector('[data-mensaje]');
      if (msg && r?.mensaje) msg.textContent = r.mensaje;
      irAPaso('enviado');
    } catch (err) {
      sacudir();
      manejarError(err, { form });
    } finally {
      ocupado(boton, false);
    }
  });
}

function iniciarNuevaClave(form, token) {
  const boton = form.querySelector('[type="submit"]');
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (boton?.getAttribute('aria-busy') === 'true') return;
    if (!validarFormulario(form)) return;
    ocupado(boton, true);
    try {
      await apiPost(
        '/auth/recuperacion/restablecer',
        { token, claveNueva: form.elements.namedItem('claveNueva').value },
        { publico: true },
      );
      globalThis.location.assign('/login?clave=restablecida');
    } catch (err) {
      if (err instanceof ApiError && err.codigo === 'ENLACE_INVALIDO') {
        irAPaso('invalido');
      } else {
        sacudir();
        manejarError(err, { form });
      }
    } finally {
      ocupado(boton, false);
    }
  });
}

/* ---------------------------- A03 · invitacion ---------------------------- */
async function iniciarInvitacion(form) {
  const token = tokenDeEnlace(globalThis.location.search, globalThis.location.pathname);
  if (!token) {
    irAPaso('invalida');
    return;
  }
  try {
    const inv = await apiGet(`/invitaciones/${encodeURIComponent(token)}`, { publico: true });
    document.querySelector('[data-bufete]').textContent = inv.bufete;
    document.querySelector('[data-correo]').textContent = inv.email;
    montar(
      document.querySelector('[data-roles]'),
      h`${(inv.roles ?? []).map(
        (r) =>
          h`<span class="chip" data-tone="${ROLES[r]?.tono ?? 'neutral'}">${icono(ROLES[r]?.icono ?? 'user', 'i--sm')}<span>${ROLES[r]?.texto ?? r}</span></span>`,
      )}`,
    );
    irAPaso('ok');
  } catch (err) {
    const msg = document.querySelector('[data-paso="invalida"] [data-mensaje]');
    if (msg && err instanceof ApiError && err.codigo !== 'INVITACION_INVALIDA') {
      msg.textContent = mensajeDe(err);
    }
    irAPaso('invalida');
    return;
  }

  const boton = form.querySelector('[type="submit"]');
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (boton?.getAttribute('aria-busy') === 'true') return;
    if (!validarFormulario(form)) return;
    ocupado(boton, true);
    try {
      await apiPost(
        `/invitaciones/${encodeURIComponent(token)}/aceptar`,
        {
          nombreCompleto: form.elements.namedItem('nombreCompleto').value.trim(),
          clave: form.elements.namedItem('clave').value,
        },
        { publico: true },
      );
      globalThis.location.assign('/login?cuenta=creada');
    } catch (err) {
      if (err instanceof ApiError && err.codigo === 'INVITACION_INVALIDA') {
        irAPaso('invalida');
      } else {
        sacudir();
        manejarError(err, { form });
      }
    } finally {
      ocupado(boton, false);
    }
  });
}

/* ---------------------------- arranque ---------------------------- */
document.querySelectorAll('form[data-form]').forEach((form) => {
  validarAlSalir(form);
  const tipo = form.dataset.form;
  if (tipo === 'login') iniciarLogin(form);
  else if (tipo === 'recuperar') iniciarRecuperar(form);
  else if (tipo === 'nueva-clave') iniciarNuevaClave(form, parametros.get('token') ?? '');
  else if (tipo === 'invitacion') iniciarInvitacion(form);
});

const medidor = document.querySelector('.strength');
const campoClave = document.getElementById('clave-nueva');
if (medidor && campoClave) {
  iniciarMedidor(campoClave, medidor, document.querySelector('[data-strength-txt]'));
}

// recuperar con enlace: salta directo a elegir la nueva clave
if (document.querySelector('form[data-form="nueva-clave"]') && parametros.get('token')) {
  irAPaso('nueva');
}

document.querySelectorAll('[data-ir-paso]').forEach((b) =>
  b.addEventListener('click', () => {
    irAPaso(b.getAttribute('data-ir-paso') ?? '');
  }),
);
