// P03 · Nuevo cliente y edicion (CLI-01, CLI-04, CLI-06): aviso de duplicado en vivo, control de revision (409) y cambios sin guardar.
import { manejarError } from '../../components/errores.js';
import {
  limpiarErrores,
  pintarError,
  validarAlSalir,
  validarFormulario,
} from '../../components/formulario.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet, apiPost, apiPut } from '../../core/api.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { esAdministracion } from '../../core/sesion.js';
import { aOpciones, nacionalidades, selectorPersonas } from '../datos.js';
import { cabeceraPagina } from '../lista.js';
import { crearCargador, esqueletoLista, retardar, selector } from '../ui.js';

export function render({ parametros }) {
  const editando = parametros.length > 0;
  return h`<div class="view__inner view__inner--flujo">
    ${cabeceraPagina({
      eyebrow: editando ? 'Ficha del cliente' : 'Nuevo en la cartera',
      titulo: editando ? 'Editar cliente' : 'Nuevo cliente',
      texto: editando
        ? 'Cada cambio queda registrado en la auditoría.'
        : 'El cliente no necesita cuenta. Avisamos si ya está en el bufete mientras escribes el pasaporte.',
    })}
    <div data-form-zona></div>
  </div>`;
}

function campo({
  id,
  nombre,
  etiqueta,
  valor,
  tipo = 'text',
  requerido = false,
  extra = '',
  ayuda = '',
}) {
  return h`<div class="field">
    <label class="field__label" for="${id}">${etiqueta}${requerido ? h`<span class="text-3" aria-hidden="true">Obligatorio</span>` : ''}</label>
    <input class="input" id="${id}" name="${nombre}" type="${tipo}" value="${valor ?? ''}" ${requerido ? h`data-validate="requerido" required` : ''} ${extra} />
    ${ayuda ? h`<p class="field__hint">${ayuda}</p>` : ''}
  </div>`;
}

const REQUERIDOS = [
  ['nombres', 'Nombres'],
  ['apellidos', 'Apellidos'],
  ['fechaNacimiento', 'Fecha de nacimiento'],
  ['nacionalidadId', 'Nacionalidad'],
  ['pasaporte', 'Pasaporte'],
];

function seccion(n, titulo, sub, cuerpo, id) {
  return h`<section class="fsec" aria-labelledby="${id}">
    <header class="fsec__head"><span class="fsec__n" aria-hidden="true">${n}</span><div><h2 id="${id}">${titulo}</h2><p>${sub}</p></div></header>
    <div class="fsec__body">${cuerpo}</div>
  </section>`;
}

function formulario({ c, paises, abogados, editando }) {
  const admin = esAdministracion();
  const conTitular = admin && !editando;
  return h`<form class="flujo" data-form novalidate>
    <div class="flujo__main">
      <div class="form-summary" data-resumen role="alert" tabindex="-1" hidden></div>
      <div class="banner banner--warning" data-conflicto role="alert" hidden>
        ${icono('alert')}<span><strong>Otra persona cambió esta ficha.</strong> Carga la versión vigente para no pisar sus cambios. <button class="link-arrow" type="button" data-recargar>Cargar versión vigente</button></span>
      </div>
      ${seccion(
        1,
        'Identidad',
        'Tal como figura en el pasaporte.',
        h`<div class="form-grid">
          ${campo({ id: 'cl-nombres', nombre: 'nombres', etiqueta: 'Nombres', valor: c.nombres, requerido: true, extra: h`autocomplete="off"` })}
          ${campo({ id: 'cl-apellidos', nombre: 'apellidos', etiqueta: 'Apellidos', valor: c.apellidos, requerido: true, extra: h`autocomplete="off"` })}
          ${campo({ id: 'cl-nac', nombre: 'fechaNacimiento', etiqueta: 'Fecha de nacimiento', valor: c.fechaNacimiento, tipo: 'date', requerido: true })}
          ${selector({ id: 'cl-pais', nombre: 'nacionalidadId', etiqueta: 'Nacionalidad', opciones: paises.map((p) => [p.id, p.nombre]), valor: c.nacionalidadId ?? '', vacio: 'Elige un país', requerido: true })}
          ${campo({ id: 'cl-pasaporte', nombre: 'pasaporte', etiqueta: 'Pasaporte', valor: c.pasaporte, requerido: true, extra: h`autocapitalize="characters" autocomplete="off" spellcheck="false"` })}
          ${editando ? '' : campo({ id: 'cl-ruex', nombre: 'ruex', etiqueta: 'RUEX (opcional)', valor: '', extra: h`autocapitalize="characters" autocomplete="off" spellcheck="false" maxlength="30"`, ayuda: 'Solo si el cliente ya lo tiene; nunca se inventa.' })}
        </div>
        <div data-duplicado aria-live="polite"></div>`,
        'h-id',
      )}
      ${seccion(
        2,
        'Contacto en Panamá',
        'Opcional. Sirve para avisos y para el expediente.',
        h`<div class="form-grid">
          ${campo({ id: 'cl-tel', nombre: 'telefono', etiqueta: 'Teléfono', valor: c.telefono, tipo: 'tel', extra: h`inputmode="tel" autocomplete="off" placeholder="+507 6000-0000"` })}
          ${campo({ id: 'cl-mail', nombre: 'emailContacto', etiqueta: 'Correo de contacto', valor: c.emailContacto, tipo: 'email', extra: h`inputmode="email" autocapitalize="none" spellcheck="false" autocomplete="off"` })}
        </div>
        ${campo({ id: 'cl-dir', nombre: 'direccionPa', etiqueta: 'Dirección en Panamá', valor: c.direccionPa, extra: h`autocomplete="off"` })}`,
        'h-contacto',
      )}
      ${
        conTitular
          ? seccion(
              3,
              'Abogado titular',
              'Quien responde por el cliente en el bufete.',
              selector({
                id: 'cl-titular',
                nombre: 'abogadoTitularId',
                etiqueta: 'Titular del cliente',
                opciones: aOpciones(abogados),
                vacio: 'Elige un abogado',
                requerido: true,
                ayuda: 'Solo abogados con idoneidad vigente.',
              }),
              'h-titular',
            )
          : ''
      }
    </div>
    <aside class="flujo__side" aria-label="Progreso del formulario">
      <section class="panel surface-3 flujo__guia">
        <span class="eyebrow">Antes de guardar</span>
        <ul class="flujo__lista" data-progreso>
          ${REQUERIDOS.map(([n, t]) => h`<li data-campo="${n}" data-ok="false"><i aria-hidden="true">${icono('check', 'i--sm')}</i><span>${t}</span></li>`)}
        </ul>
        <div class="progress" aria-hidden="true"><i data-barra></i></div>
        <p class="flujo__nota" data-estado-form>${editando ? 'Sin cambios' : 'Borrador sin guardar'}</p>
      </section>
      <div class="flujo__acciones">
        <button class="btn btn--primary" type="submit" data-testid="guardar-cliente">${icono('check')}${editando ? 'Guardar cambios' : 'Crear cliente'}</button>
        <button class="btn btn--ghost" type="button" data-cancelar>Cancelar</button>
      </div>
    </aside>
  </form>`;
}

/** Marca como completos los campos obligatorios y llena la barra de progreso. */
function vigilarProgreso(form) {
  const lista = form.querySelector('[data-progreso]');
  const barra = form.querySelector('[data-barra]');
  const calcular = () => {
    let ok = 0;
    for (const [nombre] of REQUERIDOS) {
      const lleno = Boolean(form.elements.namedItem(nombre)?.value.trim());
      lista.querySelector(`[data-campo="${nombre}"]`).dataset.ok = String(lleno);
      if (lleno) ok += 1;
    }
    barra.style.width = `${Math.round((ok / REQUERIDOS.length) * 100)}%`;
  };
  form.addEventListener('input', calcular);
  form.addEventListener('change', calcular);
  calcular();
}

function leerCuerpo(form, editando) {
  const v = (n) => form.elements.namedItem(n)?.value.trim() ?? '';
  const cuerpo = {
    nombres: v('nombres'),
    apellidos: v('apellidos'),
    fechaNacimiento: v('fechaNacimiento'),
    nacionalidadId: Number(v('nacionalidadId')),
    pasaporte: v('pasaporte'),
    telefono: v('telefono') || null,
    emailContacto: v('emailContacto') || null,
    direccionPa: v('direccionPa') || null,
  };
  if (!editando) cuerpo.ruex = v('ruex') || null;
  if (form.elements.namedItem('abogadoTitularId')) cuerpo.abogadoTitularId = v('abogadoTitularId');
  return cuerpo;
}

/** Aviso de duplicado en vivo (CLI-06) mientras se escribe nacionalidad + pasaporte. */
function vigilarDuplicado(form, zona, idPropio) {
  const comprobar = async () => {
    const nacionalidad = form.elements.namedItem('nacionalidadId').value;
    const pasaporte = form.elements.namedItem('pasaporte').value.trim();
    if (!nacionalidad || pasaporte.length < 4) {
      montar(zona, h``);
      return;
    }
    try {
      const r = await apiGet('/clientes/duplicado', { params: { nacionalidad, pasaporte } });
      if (!r.duplicado || r.clienteId === idPropio) {
        montar(zona, h``);
        return;
      }
      montar(
        zona,
        h`<p class="aviso-duplicado" role="status">${icono('alert')}<span>${r.mensaje}${r.accesible ? h` <a href="/app/clientes/${r.clienteId}" data-link>Abrir a ${r.nombreCompleto}</a>` : ''}</span></p>`,
      );
    } catch {
      montar(zona, h``);
    }
  };
  const diferido = retardar(comprobar, 450);
  form.elements.namedItem('pasaporte').addEventListener('input', diferido);
  form.elements.namedItem('nacionalidadId').addEventListener('change', comprobar);
}

/** Marca cambios sin guardar y avisa al cerrar la pestana. */
function vigilarCambios(form, etiqueta) {
  const estado = { sucio: false };
  const alterar = () => {
    if (estado.sucio) return;
    estado.sucio = true;
    etiqueta.textContent = 'Cambios sin guardar';
  };
  form.addEventListener('input', alterar);
  form.addEventListener('change', alterar);
  const avisar = (e) => {
    if (estado.sucio) e.preventDefault();
  };
  globalThis.addEventListener('beforeunload', avisar);
  return {
    limpiar() {
      estado.sucio = false;
      globalThis.removeEventListener('beforeunload', avisar);
    },
    get sucio() {
      return estado.sucio;
    },
  };
}

function irA(destino) {
  document.dispatchEvent(new CustomEvent('tm:ir', { detail: destino }));
}

async function guardar(form, k) {
  const { editando, id, cliente } = k;
  const cuerpo = leerCuerpo(form, editando);
  try {
    const r = editando
      ? await apiPut(`/clientes/${id}`, { ...cuerpo, revision: cliente.revision })
      : await apiPost('/clientes', cuerpo);
    k.cambios.limpiar();
    toast({
      titulo: editando ? 'Cambios guardados' : 'Cliente creado',
      texto: r.nombreCompleto,
      tono: 'success',
    });
    irA(`/app/clientes/${r.clienteId}`);
  } catch (e) {
    if (e instanceof ApiError && e.codigo === 'CONFLICTO_REVISION') {
      form.querySelector('[data-conflicto]').hidden = false;
      form.querySelector('[data-conflicto]').focus?.();
      return;
    }
    if (e instanceof ApiError && e.codigo === 'IDENTIDAD_DUPLICADA') {
      pintarError(
        form.elements.namedItem('pasaporte'),
        e.detail || 'Ya existe un cliente con esta identidad.',
      );
      form.elements.namedItem('pasaporte').focus();
      return;
    }
    manejarError(e, { form });
  }
}

function montarFormulario(k, datos) {
  const { zona, editando } = k;
  montar(zona, formulario({ ...datos, editando }));
  const form = zona.querySelector('[data-form]');
  validarAlSalir(form);
  vigilarProgreso(form);
  vigilarDuplicado(form, form.querySelector('[data-duplicado]'), k.id);
  k.cambios = vigilarCambios(form, form.querySelector('[data-estado-form]'));
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    limpiarErrores(form);
    if (!validarFormulario(form)) return;
    const boton = form.querySelector('[type="submit"]');
    boton.setAttribute('aria-busy', 'true');
    try {
      await guardar(form, k);
    } finally {
      boton.removeAttribute('aria-busy');
    }
  });
  form.querySelector('[data-cancelar]').addEventListener('click', () => {
    if (
      k.cambios.sucio &&
      !globalThis.confirm('Tienes cambios sin guardar. ¿Salir de todos modos?')
    )
      return;
    k.cambios.limpiar();
    irA(editando ? `/app/clientes/${k.id}` : '/app/clientes');
  });
  form.querySelector('[data-recargar]')?.addEventListener('click', () => {
    k.cambios.limpiar();
    k.cargar();
  });
}

export function iniciar(raiz, { parametros }) {
  const zona = raiz.querySelector('[data-form-zona]');
  const k = {
    zona,
    id: parametros[0],
    editando: parametros.length > 0,
    cliente: {},
    cambios: null,
  };
  const cargador = crearCargador(zona, {
    esqueleto: () => esqueletoLista(4),
    titulo: 'No pudimos preparar el formulario',
  });
  k.cargar = () =>
    cargador(
      async () => {
        const [paises, abogados, cliente] = await Promise.all([
          nacionalidades(),
          esAdministracion() ? selectorPersonas({ rol: 'ABOGADO', idoneos: true }) : [],
          k.editando ? apiGet(`/clientes/${k.id}`) : {},
        ]);
        return { paises, abogados, cliente };
      },
      ({ paises, abogados, cliente }) => {
        k.cliente = cliente;
        montarFormulario(k, { c: cliente, paises, abogados });
      },
    );
  k.cargar();
}
