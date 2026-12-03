// P17 · Perfil del bufete (EQP-01, EQP-02).
import { manejarError } from '../../components/errores.js';
import { limpiarErrores, validarAlSalir, validarFormulario } from '../../components/formulario.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet, apiPut } from '../../core/api.js';
import { estatico, h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { nivel } from '../../core/sesion.js';
import { errorDeCarga } from '../ui.js';

export function render() {
  return h`<div class="view__inner">
    <header class="view-head">
      <div class="view-head__txt">
        <span class="eyebrow">Administración</span>
        <h1 tabindex="-1" data-testid="titulo-vista">Perfil del bufete</h1>
        <p class="text-2">Razón social, datos de contacto y los plazos que usa el portal para avisarte.</p>
      </div>
    </header>
    <div data-contenido aria-live="polite"></div>
  </div>`;
}

function campo({
  id,
  nombre,
  etiqueta,
  valor,
  tipo = 'text',
  ayuda = '',
  validar = '',
  extra = '',
  editable,
}) {
  return h`<div class="field">
    <label class="field__label" for="${id}">${etiqueta}</label>
    <input class="input" id="${id}" name="${nombre}" type="${tipo}" value="${valor ?? ''}" ${validar ? h`data-validate="${validar}"` : ''} ${editable ? '' : h`readonly`} ${extra ? estatico(extra) : ''} />
    ${ayuda ? h`<p class="field__hint">${ayuda}</p>` : ''}
  </div>`;
}

function formulario(b, editable) {
  return h`<form class="bufete-form" data-form="bufete" novalidate>
    <div class="form-summary" data-resumen role="alert" tabindex="-1" hidden></div>
    <div data-conflicto class="banner banner--warning" role="alert" hidden>
      ${icono('alert')}<span><strong>Otra persona cambió este perfil.</strong> Carga la versión vigente para no pisar sus cambios. <button class="link-arrow" type="button" data-recargar>Cargar versión vigente</button></span>
    </div>
    <section class="panel" aria-labelledby="h-bf-datos">
    <div class="panel__head"><h2 id="h-bf-datos">Datos del bufete</h2><span class="ico-chip ico-chip--sm">${icono('building', 'i--sm')}</span></div>
    <div class="form-grid">
      ${campo({ id: 'bf-razon', nombre: 'razonSocial', etiqueta: 'Razón social', valor: b.razonSocial, validar: 'requerido', editable, extra: 'required autocomplete="organization"' })}
      ${campo({ id: 'bf-contacto', nombre: 'contactoNombre', etiqueta: 'Persona de contacto', valor: b.contactoNombre, editable, extra: 'autocomplete="name"' })}
      ${campo({ id: 'bf-correo', nombre: 'contactoEmail', etiqueta: 'Correo de contacto', valor: b.contactoEmail, tipo: 'email', validar: 'correo', editable, extra: 'inputmode="email" autocapitalize="none" spellcheck="false" autocomplete="email"' })}
      ${campo({ id: 'bf-tel', nombre: 'contactoTelefono', etiqueta: 'Teléfono de contacto', valor: b.contactoTelefono, tipo: 'tel', editable, extra: 'inputmode="tel" autocomplete="tel" placeholder="+507 …"' })}
    </div>
    </section>
    <section class="panel" aria-labelledby="h-bf-plazos">
    <div class="panel__head"><h2 id="h-bf-plazos">Alertas y plazos</h2><span class="ico-chip ico-chip--sm" data-tone="warning">${icono('clock', 'i--sm')}</span></div>
    <div class="form-grid">
      ${campo({ id: 'bf-umbral', nombre: 'umbralAlertaDias', etiqueta: 'Aviso de plazo (días antes)', valor: b.umbralAlertaDias, tipo: 'number', ayuda: 'Cuántos días antes de un vencimiento te avisamos.', editable, extra: 'inputmode="numeric" min="1" max="60"' })}
      ${campo({ id: 'bf-plazo', nombre: 'plazoDerechosDiasHabiles', etiqueta: 'Plazo para solicitudes de derechos (días hábiles)', valor: b.plazoDerechosDiasHabiles, tipo: 'number', ayuda: 'Se usa para controlar la respuesta a solicitudes de privacidad.', editable, extra: 'inputmode="numeric" min="1" max="90"' })}
    </div>
    </section>
    ${
      editable
        ? h`<div class="bufete-form__acc"><span class="text-3">Los cambios quedan registrados en la auditoría.</span><button class="btn btn--primary" type="submit" data-testid="guardar-bufete">Guardar cambios</button></div>`
        : h`<p class="note">${icono('lock', 'i--sm')}<span>Solo el administrador del bufete puede editar estos datos.</span></p>`
    }
  </form>`;
}

function resumen(b) {
  const demo = b.modo === 'DEMOSTRACION';
  return h`<aside class="surface-3 bufete-side" aria-label="Estado del bufete">
    <span class="ico-chip bufete-side__ico">${icono('building', 'i--lg')}</span>
    <strong class="bufete-side__name">${b.razonSocial}</strong>
    <span class="bufete-side__chips">
      <span class="chip" data-tone="${b.activo ? 'success' : 'neutral'}">${icono(b.activo ? 'check-circle' : 'lock', 'i--sm')}<span>${b.activo ? 'Activo' : 'Inactivo'}</span></span>
      <span class="chip" data-tone="${demo ? 'info' : 'violet'}">${icono(demo ? 'stamp' : 'shield', 'i--sm')}<span>${demo ? 'Demostración' : 'Producción'}</span></span>
    </span>
    <p class="bufete-side__txt">${demo ? 'Entorno de demostración: los datos son ficticios y las comprobaciones, simuladas.' : 'Entorno de producción.'}</p>
  </aside>`;
}

export function iniciar(raiz) {
  const cont = raiz.querySelector('[data-contenido]');
  const editable = nivel('GESTIONAR_EQUIPO') === 'P';
  let revision = 0;

  async function cargar() {
    montar(
      cont,
      h`<div class="bufete-grid" aria-busy="true" data-testid="estado-carga"><div class="card"><span class="skel skel--title"></span><span class="skel skel--block" style="margin-top: 1rem"></span><span class="skel skel--block" style="margin-top: 1rem"></span></div><div class="card"><span class="skel skel--circle"></span><span class="skel" style="margin-top: 1rem"></span></div></div>`,
    );
    try {
      const b = await apiGet('/bufete');
      revision = b.revision;
      montar(cont, h`<div class="bufete-grid">${formulario(b, editable)}${resumen(b)}</div>`);
      conectar();
    } catch (e) {
      montar(cont, errorDeCarga(e, 'No pudimos cargar el perfil'));
    }
  }

  function conectar() {
    const form = cont.querySelector('form');
    validarAlSalir(form);
    form.querySelector('[data-recargar]')?.addEventListener('click', cargar);
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!editable) return;
      const boton = form.querySelector('[type="submit"]');
      if (boton.getAttribute('aria-busy') === 'true' || !validarFormulario(form)) return;
      limpiarErrores(form);
      form.querySelector('[data-conflicto]').hidden = true;
      boton.setAttribute('aria-busy', 'true');
      const val = (n) => form.elements.namedItem(n).value.trim();
      const num = (n) => (val(n) === '' ? null : Number(val(n)));
      try {
        const b = await apiPut('/bufete', {
          razonSocial: val('razonSocial'),
          contactoNombre: val('contactoNombre'),
          contactoEmail: val('contactoEmail'),
          contactoTelefono: val('contactoTelefono'),
          umbralAlertaDias: num('umbralAlertaDias'),
          plazoDerechosDiasHabiles: num('plazoDerechosDiasHabiles'),
          revision,
        });
        revision = b.revision;
        montar(cont, h`<div class="bufete-grid">${formulario(b, editable)}${resumen(b)}</div>`);
        conectar();
        toast({
          titulo: 'Perfil guardado',
          texto: 'Los cambios quedaron registrados en la auditoría.',
          tono: 'success',
        });
      } catch (err) {
        if (err instanceof ApiError && err.codigo === 'CONFLICTO_REVISION') {
          form.querySelector('[data-conflicto]').hidden = false;
          form.querySelector('[data-conflicto]').focus?.();
        } else {
          manejarError(err, { form });
        }
      } finally {
        boton.removeAttribute('aria-busy');
      }
    });
  }

  raiz.addEventListener('click', (e) => {
    if (e.target instanceof Element && e.target.closest('[data-reintentar]')) cargar();
  });
  cargar();
}
