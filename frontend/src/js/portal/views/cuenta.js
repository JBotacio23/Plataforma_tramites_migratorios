// P19 · Seguridad de la cuenta: perfil, apariencia, cambio de clave y sesiones activas (AUT-14..16).
import { bloqueCodigos, bloqueQr, iniciarCodigos } from '../../components/codigos-recuperacion.js';
import { abrirDialogo, confirmarSensible } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { iniciarMedidor, iniciarMostrarClave } from '../../components/formulario.js';
import { toast } from '../../components/toast.js';
import { apiDelete, apiGet, apiPost } from '../../core/api.js';
import { contar, formatearFechaHora, haceCuanto, iniciales } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { sesion } from '../../core/sesion.js';
import { fijarReduccion, movimientoReducido } from '../../motion/movimiento.js';
import { chipsRoles, errorDeCarga, esqueletoLista } from '../ui.js';

export function render() {
  const s = sesion();
  return h`<div class="view__inner">
    <header class="view-head">
      <div class="view-head__txt">
        <span class="eyebrow">Mi cuenta</span>
        <h1 tabindex="-1" data-testid="titulo-vista">Seguridad de la cuenta</h1>
        <p class="text-2">Tu clave, tus sesiones abiertas y la apariencia del portal.</p>
      </div>
    </header>

    <div class="cuenta">
      <div class="cuenta__main">
        <section class="panel" aria-labelledby="h-seg">
          <div class="panel__head"><h2 id="h-seg">Acceso y verificación</h2></div>
          <div class="setting">
            <span class="ico-chip">${icono('key', 'i--sm')}</span>
            <div><strong>Clave</strong><p class="text-3">Cámbiala si sospechas que alguien más la conoce. Al hacerlo se cierran tus demás sesiones.</p></div>
            <button class="btn btn--secondary btn--sm" type="button" data-cambiar-clave data-testid="cambiar-clave">Cambiar clave</button>
          </div>
          <div class="setting">
            <span class="ico-chip">${icono('shield', 'i--sm')}</span>
            <div><strong>Verificación en dos pasos</strong><p class="text-3">Es obligatoria: al ingresar se pide un código de tu aplicación de autenticación.</p></div>
            <span class="chip chip--sm" data-tone="success">${icono('check-circle', 'i--sm')}<span>Activa</span></span>
          </div>
          <div class="setting">
            <span class="ico-chip" data-tone="neutral">${icono('key', 'i--sm')}</span>
            <div><strong>Códigos de recuperación</strong><p class="text-3">Genera 10 nuevos si usaste varios o no sabes dónde están. Los anteriores dejan de servir.</p></div>
            <button class="btn btn--secondary btn--sm" type="button" data-codigos-nuevos data-testid="2fa-codigos-nuevos">Generar nuevos</button>
          </div>
          <div class="setting">
            <span class="ico-chip" data-tone="neutral">${icono('refresh', 'i--sm')}</span>
            <div><strong>Cambiar de dispositivo</strong><p class="text-3">Registra otra aplicación o teléfono. El actual sirve hasta que confirmes el nuevo.</p></div>
            <button class="btn btn--secondary btn--sm" type="button" data-cambiar-dispositivo data-testid="2fa-cambiar-dispositivo">Cambiar</button>
          </div>
        </section>

        <section class="panel" aria-labelledby="h-ses" id="sesiones">
          <div class="panel__head">
            <h2 id="h-ses">Sesiones activas</h2>
            <button class="btn btn--ghost btn--sm" type="button" data-cerrar-otras hidden>${icono('log-out', 'i--sm')}Cerrar las demás</button>
          </div>
          <div data-sesiones aria-live="polite"></div>
          <p class="text-3 cuenta__nota">La sesión se cierra tras 15 minutos sin actividad y, como máximo, a las 8 horas.</p>
        </section>
      </div>

      <aside class="cuenta__lado" aria-label="Perfil y apariencia">
        <section class="surface-3 account-card" aria-label="Tu cuenta">
          <span class="avatar avatar--lg">${iniciales(s.nombre)}</span>
          <div class="account-card__txt">
            <strong data-testid="cuenta-nombre">${s.nombre}</strong>
            <span class="text-3">${s.email}</span>
            <span class="account-card__chips">${chipsRoles(s.roles)}${s.bufete ? h`<span class="chip" data-tone="neutral">${icono('building', 'i--sm')}<span>${s.bufete.razonSocial}</span></span>` : ''}</span>
          </div>
        </section>

        <section class="panel" aria-labelledby="h-apariencia">
          <div class="panel__head"><h2 id="h-apariencia">Apariencia</h2></div>
          <div class="setting setting--fila">
            <div><strong>Reducir animaciones</strong><p class="text-3">Quita el movimiento sin cambiar el contenido. También se respeta la preferencia del sistema.</p></div>
            <label class="switch"><input type="checkbox" data-reducir ${movimientoReducido() ? 'checked' : ''} /><span class="sr-only">Reducir animaciones</span></label>
          </div>
        </section>
      </aside>
    </div>
  </div>`;
}

const campoCodigo = (id, etiqueta) => h`<div class="field">
    <label class="field__label" for="${id}">${etiqueta}</label>
    <input class="input input--codigo" id="${id}" name="codigo" type="text" inputmode="numeric" autocomplete="one-time-code" maxlength="6" data-validate="requerido" required />
  </div>`;

const camposReautenticacion = () => h`<div class="field">
    <label class="field__label" for="ra-clave">Clave</label>
    <div class="input-end">
      <input class="input" id="ra-clave" name="clave" type="password" autocomplete="current-password" data-validate="requerido" required style="padding-inline-end: 3.25rem" />
      <button class="btn-icon" type="button" data-toggle-pass="ra-clave" aria-label="Mostrar clave" aria-pressed="false">${icono('eye')}</button>
    </div>
  </div>
  ${campoCodigo('ra-codigo', 'Código de 6 dígitos')}`;

const reautenticacion = (form) => ({
  clave: form.elements.namedItem('clave').value,
  codigo: form.elements.namedItem('codigo').value.trim(),
});

function filaSesion(s) {
  return h`<li class="session ${s.actual ? 'is-current' : ''}" data-sesion="${s.id}">
    <span class="orb orb--sm">${icono(s.actual ? 'globe' : 'user')}</span>
    <span class="grow">
      <span class="main">${s.actual ? 'Este navegador' : 'Otra sesión'}</span>
      <span class="sub">Iniciada ${formatearFechaHora(s.creadaEn)} · activa ${haceCuanto(s.ultimoAcceso).toLowerCase()}</span>
      <span class="sub">Vence ${formatearFechaHora(s.expiraEn)}</span>
    </span>
    ${s.actual ? h`<span class="chip" data-tone="success">${icono('check-circle', 'i--sm')}<span>Sesión actual</span></span>` : ''}
    <button class="btn btn--ghost btn--sm" type="button" data-cerrar-sesion="${s.id}" data-actual="${String(s.actual)}">${s.actual ? 'Cerrar esta' : 'Cerrar'}</button>
  </li>`;
}

/** @param {HTMLElement} raiz */
export function iniciar(raiz) {
  const zona = raiz.querySelector('[data-sesiones]');
  const otras = raiz.querySelector('[data-cerrar-otras]');
  let sesiones = [];

  async function cargarSesiones() {
    montar(zona, esqueletoLista(2));
    try {
      sesiones = await apiGet('/auth/sesiones');
      otras.hidden = sesiones.filter((s) => !s.actual).length === 0;
      montar(
        zona,
        h`<ul class="rowlist sessions" data-testid="sesiones">${sesiones.map(filaSesion)}</ul>`,
      );
    } catch (e) {
      montar(zona, errorDeCarga(e, 'No pudimos cargar tus sesiones'));
    }
  }

  async function cambiarClave() {
    const ok = await abrirDialogo({
      titulo: 'Cambiar clave',
      descripcion: 'Al guardarla se cierran tus demás sesiones abiertas.',
      confirmar: 'Guardar clave',
      cuerpo: h`<div class="field">
          <label class="field__label" for="cc-actual">Clave actual</label>
          <div class="input-end">
            <input class="input" id="cc-actual" name="claveActual" type="password" autocomplete="current-password" data-validate="requerido" required style="padding-inline-end: 3.25rem" />
            <button class="btn-icon" type="button" data-toggle-pass="cc-actual" aria-label="Mostrar clave" aria-pressed="false">${icono('eye')}</button>
          </div>
        </div>
        <div class="field">
          <label class="field__label" for="cc-nueva">Clave nueva</label>
          <div class="input-end">
            <input class="input" id="cc-nueva" name="claveNueva" type="password" autocomplete="new-password" data-validate="requerido min:12" required style="padding-inline-end: 3.25rem" />
            <button class="btn-icon" type="button" data-toggle-pass="cc-nueva" aria-label="Mostrar clave" aria-pressed="false">${icono('eye')}</button>
          </div>
          <div class="strength" data-level="0" aria-hidden="true"><i></i><i></i><i></i><i></i></div>
          <p class="field__hint" data-strength-txt>Usa 12 caracteres o más, con letras y números.</p>
        </div>
        <div class="field">
          <label class="field__label" for="cc-repite">Repite la clave nueva</label>
          <input class="input" id="cc-repite" name="repite" type="password" autocomplete="new-password" data-validate="requerido coincide:#cc-nueva" required />
        </div>`,
      alAbrir: (form) => {
        iniciarMostrarClave(form);
        iniciarMedidor(
          form.querySelector('#cc-nueva'),
          form.querySelector('.strength'),
          form.querySelector('[data-strength-txt]'),
        );
      },
      alEnviar: (form) =>
        apiPost('/auth/clave', {
          claveActual: form.elements.namedItem('claveActual').value,
          claveNueva: form.elements.namedItem('claveNueva').value,
        }),
    });
    if (ok) {
      toast({
        titulo: 'Clave actualizada',
        texto: 'Cerramos tus demás sesiones por seguridad.',
        tono: 'success',
      });
      cargarSesiones();
    }
  }

  async function codigosNuevos() {
    const r = await abrirDialogo({
      titulo: 'Generar códigos nuevos',
      descripcion: 'Confirma que eres tú. Los códigos anteriores dejarán de servir.',
      confirmar: 'Generar códigos',
      cuerpo: camposReautenticacion(),
      alAbrir: (form) => iniciarMostrarClave(form),
      alEnviar: (form) => apiPost('/auth/2fa/codigos', reautenticacion(form)),
    });
    if (r) await mostrarCodigos(r.codigos);
  }

  async function cambiarDispositivo() {
    const qr = await abrirDialogo({
      titulo: 'Cambiar de dispositivo',
      descripcion: 'Confirma que eres tú con tu clave y el código del dispositivo actual.',
      confirmar: 'Continuar',
      cuerpo: camposReautenticacion(),
      alAbrir: (form) => iniciarMostrarClave(form),
      alEnviar: (form) => apiPost('/auth/2fa/dispositivo/enrolar', reautenticacion(form)),
    });
    if (!qr) return;
    const r = await abrirDialogo({
      titulo: 'Registra el dispositivo nuevo',
      descripcion: 'Escanea el código y escribe el que te muestre la aplicación nueva.',
      confirmar: 'Confirmar cambio',
      cuerpo: h`${bloqueQr(qr)}${campoCodigo('cd-nuevo', 'Código del dispositivo nuevo')}`,
      alEnviar: (form) =>
        apiPost('/auth/2fa/dispositivo/activar', {
          codigo: form.elements.namedItem('codigo').value.trim(),
        }),
    });
    if (!r) return;
    toast({
      titulo: 'Dispositivo cambiado',
      texto: 'Cerramos tus demás sesiones.',
      tono: 'success',
    });
    cargarSesiones();
    await mostrarCodigos(r.codigos);
  }

  async function mostrarCodigos(codigos) {
    await abrirDialogo({
      titulo: 'Tus códigos de recuperación',
      descripcion: 'Guárdalos ahora: no volverán a mostrarse.',
      confirmar: null,
      cancelar: 'Ya los guardé',
      cuerpo: bloqueCodigos(codigos),
      alAbrir: (form) => iniciarCodigos(form),
    });
  }

  async function cerrarSesion(id, actual) {
    if (actual) {
      const si = await confirmarSensible({
        titulo: 'Cerrar esta sesión',
        mensaje: 'Saldrás del portal en este navegador y volverás a la pantalla de ingreso.',
        confirmar: 'Cerrar sesión',
        tono: 'primary',
      });
      if (!si) return;
    }
    try {
      await apiDelete(`/auth/sesiones/${id}`);
      if (actual) {
        globalThis.location.assign('/login?sesion=cerrada');
        return;
      }
      toast({ titulo: 'Sesión cerrada', tono: 'success' });
      cargarSesiones();
    } catch (e) {
      manejarError(e);
      cargarSesiones();
    }
  }

  async function cerrarOtras() {
    const ajenas = sesiones.filter((s) => !s.actual);
    otras.setAttribute('aria-busy', 'true');
    try {
      for (const s of ajenas) await apiDelete(`/auth/sesiones/${s.id}`);
      toast({
        titulo: 'Sesiones cerradas',
        texto: `${contar(ajenas.length, 'sesión cerrada', 'sesiones cerradas')}.`,
        tono: 'success',
      });
    } catch (e) {
      manejarError(e);
    } finally {
      otras.removeAttribute('aria-busy');
      cargarSesiones();
    }
  }

  raiz.addEventListener('click', (e) => {
    const t = e.target instanceof Element ? e.target : null;
    if (!t) return;
    if (t.closest('[data-cambiar-clave]')) return void cambiarClave();
    if (t.closest('[data-codigos-nuevos]')) return void codigosNuevos();
    if (t.closest('[data-cambiar-dispositivo]')) return void cambiarDispositivo();
    if (t.closest('[data-cerrar-otras]')) return void cerrarOtras();
    if (t.closest('[data-reintentar]')) return void cargarSesiones();
    const c = t.closest('[data-cerrar-sesion]');
    if (c) cerrarSesion(c.dataset.cerrarSesion, c.dataset.actual === 'true');
  });

  raiz.querySelector('[data-reducir]')?.addEventListener('change', (e) => {
    fijarReduccion(e.target.checked);
    toast({
      titulo: e.target.checked ? 'Animaciones reducidas' : 'Animaciones activadas',
      tono: 'success',
    });
  });
  cargarSesiones();
}
