// P16 · Equipo: integrantes, invitaciones y matriz de permisos (EQP-03..15, AUT-07).
import { abrirDialogo, confirmarSensible, mostrarEnlaceUnico } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { iniciarTabs } from '../../components/tabs.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiDelete, apiGet, apiPatch, apiPost, apiPut } from '../../core/api.js';
import { formatearFecha, formatearFechaHora, haceCuanto } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { ROLES, sesion } from '../../core/sesion.js';
import { ROLES_ASIGNABLES, alternarRol, errorDeRoles } from '../roles.js';
import {
  barraHerramientas,
  cabeceraPagina,
  celdaPersona,
  filaBarra,
  tablaDensa,
} from '../lista.js';
import { chipsRoles, errorDeCarga, esqueletoLista, paginador, vacioIlustrado } from '../ui.js';

const TAMANO = 20;
const ESTADOS_INV = {
  PENDIENTE: { texto: 'Pendiente', tono: 'info', icono: 'clock' },
  ACEPTADA: { texto: 'Aceptada', tono: 'success', icono: 'check-circle' },
  CADUCADA: { texto: 'Caducada', tono: 'warning', icono: 'clock' },
  REVOCADA: { texto: 'Revocada', tono: 'neutral', icono: 'x-circle' },
};
const NIVELES = {
  P: { texto: 'Permitido', tono: 'success' },
  C: { texto: 'Condicionado', tono: 'info' },
  A: { texto: 'Acotado', tono: 'violet' },
  R: { texto: 'Restringido', tono: 'warning' },
  N: { texto: 'No permitido', tono: 'neutral' },
};

export function render() {
  return h`<div class="view__inner">
    ${cabeceraPagina({
      eyebrow: 'Administración',
      titulo: 'Equipo',
      texto: 'Quién trabaja en tu bufete y qué puede hacer. Los cambios quedan en la auditoría.',
      acciones: h`<button class="btn btn--primary" type="button" data-invitar data-testid="invitar">${icono('mail')}Invitar integrante</button>`,
    })}

    <div class="tabs tabs--line" role="tablist" aria-label="Secciones del equipo" data-tabs data-panel-compartido>
      <button type="button" role="tab" id="tab-miembros" aria-controls="panel-equipo" aria-selected="true">Integrantes</button>
      <button type="button" role="tab" id="tab-invitaciones" aria-controls="panel-equipo" aria-selected="false" tabindex="-1">Invitaciones</button>
      <button type="button" role="tab" id="tab-matriz" aria-controls="panel-equipo" aria-selected="false" tabindex="-1">Matriz de permisos</button>
    </div>
    <section id="panel-equipo" role="tabpanel" aria-labelledby="tab-miembros" data-panel class="panel-datos"></section>
  </div>`;
}

/* ------------------------------------------------------------------ */
/* Selector de roles reutilizable                                       */
/* ------------------------------------------------------------------ */

function selectorRoles(seleccion) {
  return h`<fieldset class="rolepicks" data-roles>
    <legend class="field__label">Roles</legend>
    ${ROLES_ASIGNABLES.map(
      ({ rol, texto }) => h`<label class="rolepick check">
        <input type="checkbox" name="rol" value="${rol}" ${seleccion.includes(rol) ? h`checked` : ''} />
        <span class="rolepick__txt"><strong>${ROLES[rol].texto}</strong><small>${texto}</small></span>
      </label>`,
    )}
    <p class="field__hint" data-roles-hint>Asistente y Auditor van solos; Revisor exige Abogado.</p>
  </fieldset>`;
}

function avisoRoles(form, mensaje) {
  const hint = form.querySelector('[data-roles-hint]');
  if (!hint) return;
  hint.textContent = mensaje;
  hint.classList.add('is-error');
}

function rolesMarcados(form) {
  return [...form.querySelectorAll('input[name="rol"]:checked')].map((i) => i.value);
}

function iniciarSelectorRoles(form) {
  form.addEventListener('change', (e) => {
    const input = e.target;
    if (!(input instanceof HTMLInputElement) || input.name !== 'rol') return;
    const nuevo = alternarRol(rolesMarcados(form), input.value, input.checked);
    form.querySelectorAll('input[name="rol"]').forEach((i) => {
      i.checked = nuevo.includes(i.value);
    });
    const hint = form.querySelector('[data-roles-hint]');
    if (hint) {
      hint.classList.remove('is-error');
      hint.textContent =
        input.checked && input.value === 'REVISOR'
          ? 'Revisor requiere el rol Abogado: lo marcamos por ti.'
          : 'Asistente y Auditor van solos; Revisor exige Abogado.';
    }
  });
}

/* ------------------------------------------------------------------ */
/* Pestañas                                                             */
/* ------------------------------------------------------------------ */

function chipEstadoMiembro(m) {
  if (!m.activo)
    return h`<span class="chip chip--sm" data-tone="neutral">${icono('lock', 'i--sm')}<span>Inactivo</span></span>`;
  if (m.bloqueado)
    return h`<span class="chip chip--sm" data-tone="danger">${icono('alert', 'i--sm')}<span>Bloqueado</span></span>`;
  return h`<span class="chip chip--sm" data-tone="success">${icono('check-circle', 'i--sm')}<span>Activo</span></span>`;
}

function chipIdoneidad(m) {
  if (!m.roles.includes('ABOGADO')) return h`<span class="text-3">—</span>`;
  if (m.idoneidadVigente) {
    return h`<span class="chip chip--sm" data-tone="success" title="${m.idoneidadRef ?? ''}">${icono('scale', 'i--sm')}<span>Vigente · ${formatearFecha(m.idoneidadVigenteHasta)}</span></span>`;
  }
  if (m.idoneidadRef) {
    return h`<span class="chip chip--sm" data-tone="danger">${icono('clock', 'i--sm')}<span>Vencida</span></span>`;
  }
  return h`<span class="chip chip--sm" data-tone="warning">${icono('alert', 'i--sm')}<span>Sin registrar</span></span>`;
}

function filaMiembro(m, yo) {
  return h`<tr data-id="${m.id}">
    <td data-label="Integrante">${celdaPersona({ nombre: m.nombre, sub: m.id === yo ? `${m.email} · tú` : m.email })}</td>
    <td data-label="Roles">${chipsRoles(m.roles)}</td>
    <td data-label="Estado">${chipEstadoMiembro(m)}</td>
    <td data-label="Idoneidad">${chipIdoneidad(m)}</td>
    <td data-label="Último acceso" class="cell-fecha"><span title="${formatearFechaHora(m.ultimoAcceso)}">${haceCuanto(m.ultimoAcceso)}</span></td>
    <td data-label="" class="cell-fin"><button class="btn btn--secondary btn--sm" type="button" data-gestionar="${m.id}" aria-label="Gestionar a ${m.nombre}">${icono('sliders', 'i--sm')}Gestionar</button></td>
  </tr>`;
}

function tablaMiembros(pagina, yo) {
  if (pagina.items.length === 0) {
    return vacioIlustrado({
      icono: 'users',
      titulo: 'Aún no hay integrantes',
      texto:
        'Invita a tu equipo y asigna roles. La matriz de permisos explica qué puede hacer cada uno.',
      accion: { texto: 'Invitar integrante', atributo: 'data-invitar', icono: 'mail' },
    });
  }
  return tablaDensa({
    caption: 'Integrantes del bufete',
    testid: 'tabla-miembros',
    columnas: [
      { texto: 'Integrante' },
      { texto: 'Roles' },
      { texto: 'Estado' },
      { texto: 'Idoneidad' },
      { texto: 'Último acceso' },
      { texto: 'Acciones', oculto: true },
    ],
    filas: pagina.items.map((m) => filaMiembro(m, yo)),
    pie: pagina.total > TAMANO ? paginador(pagina) : '',
  });
}

function filaInvitacion(i) {
  const e = ESTADOS_INV[i.estado] ?? ESTADOS_INV.PENDIENTE;
  return h`<tr>
    <td data-label="Correo">${celdaPersona({ nombre: i.email })}</td>
    <td data-label="Roles">${chipsRoles(i.roles)}</td>
    <td data-label="Estado"><span class="chip chip--sm" data-tone="${e.tono}">${icono(e.icono, 'i--sm')}<span>${e.texto}</span></span></td>
    <td data-label="Creada" class="cell-fecha">${formatearFechaHora(i.creadaEn)}</td>
    <td data-label="Vence" class="cell-fecha">${i.estado === 'ACEPTADA' ? h`Aceptada ${formatearFecha(i.aceptadaEn)}` : formatearFechaHora(i.expiraEn)}</td>
    <td data-label="" class="cell-fin">${i.estado === 'PENDIENTE' ? h`<button class="btn btn--ghost btn--sm" type="button" data-revocar="${i.id}" data-correo="${i.email}">${icono('x-circle', 'i--sm')}Revocar</button>` : ''}</td>
  </tr>`;
}

function tablaInvitaciones(lista, estado) {
  const filtros = Object.entries(ESTADOS_INV).map(
    ([clave, e]) =>
      h`<button type="button" class="chip-filter" data-filtro="${clave}" aria-pressed="${String(clave === estado)}">${e.texto}</button>`,
  );
  const contenido =
    lista.length === 0
      ? vacioIlustrado({
          icono: 'mail',
          titulo: `Sin invitaciones ${ESTADOS_INV[estado].texto.toLowerCase()}s`,
          texto:
            estado === 'PENDIENTE'
              ? 'Cuando invites a alguien, su invitación aparecerá aquí hasta que la acepte o venza.'
              : 'No hay invitaciones en este estado.',
          accion:
            estado === 'PENDIENTE'
              ? { texto: 'Invitar integrante', atributo: 'data-invitar', icono: 'mail' }
              : undefined,
        })
      : tablaDensa({
          caption: `Invitaciones ${ESTADOS_INV[estado].texto.toLowerCase()}s`,
          columnas: [
            { texto: 'Correo' },
            { texto: 'Roles' },
            { texto: 'Estado' },
            { texto: 'Creada' },
            { texto: 'Vence' },
            { texto: 'Acciones', oculto: true },
          ],
          filas: lista.map(filaInvitacion),
        });
  return h`<div class="eq-pasos">
    ${barraHerramientas(filaBarra(h`<div class="chips-row" role="group" aria-label="Filtrar invitaciones por estado">${filtros}</div>`))}
    <p class="eq-nota">${icono('lock', 'i--sm')}<span>El enlace de una invitación solo se muestra al crearla. Si se perdió, revócala y crea otra.</span></p>
    ${contenido}</div>`;
}

function tablaMatriz(m) {
  const leyenda = Object.entries(m.leyenda ?? {}).map(
    ([k, v]) => h`<li><span class="nivel" data-nivel="${k}">${k}</span><span>${v}</span></li>`,
  );
  return h`<ul class="legend" aria-label="Leyenda de niveles">${leyenda}</ul>
    <div class="table-wrap table-wrap--matriz" data-testid="matriz">
      <table class="table table--matriz">
        <caption class="sr-only">Matriz de permisos por rol y operación</caption>
        <thead><tr><th scope="col">Operación</th>${m.roles.map((r) => h`<th scope="col">${ROLES[r]?.texto ?? r}</th>`)}</tr></thead>
        <tbody>${m.operaciones.map(
          (o) =>
            h`<tr><th scope="row" data-label="" class="matriz__op">${o.operacion}</th>${m.roles.map(
              (r) => {
                const n = o.niveles[r] ?? 'N';
                return h`<td data-label="${ROLES[r]?.texto ?? r}"><span class="nivel" data-nivel="${n}" title="${NIVELES[n]?.texto ?? n}"><b>${n}</b><span class="sr-only"> ${NIVELES[n]?.texto ?? n}</span></span></td>`;
              },
            )}</tr>`,
        )}</tbody>
      </table>
    </div>`;
}

/* ------------------------------------------------------------------ */
/* Controlador                                                          */
/* ------------------------------------------------------------------ */

export function iniciar(raiz) {
  const panel = raiz.querySelector('[data-panel]');
  const yo = sesion()?.usuarioId;
  const estado = { tab: 'miembros', page: 0, inv: 'PENDIENTE', miembros: null };
  let carga = 0;

  async function cargar() {
    const mia = ++carga;
    montar(panel, esqueletoLista(5));
    try {
      let contenido;
      if (estado.tab === 'miembros') {
        estado.miembros = await apiGet('/equipo/miembros', {
          params: { page: estado.page, size: TAMANO },
        });
        contenido = tablaMiembros(estado.miembros, yo);
      } else if (estado.tab === 'invitaciones') {
        contenido = tablaInvitaciones(
          await apiGet('/equipo/invitaciones', { params: { estado: estado.inv } }),
          estado.inv,
        );
      } else {
        contenido = tablaMatriz(await apiGet('/equipo/matriz-permisos'));
      }
      if (mia !== carga) return;
      montar(panel, contenido);
    } catch (e) {
      if (mia !== carga) return;
      montar(panel, errorDeCarga(e, 'No pudimos cargar el equipo'));
    }
  }

  /* --- acciones --- */
  async function invitar() {
    const enlace = await abrirDialogo({
      titulo: 'Invitar integrante',
      descripcion: 'Le generamos un enlace de un solo uso para que cree su cuenta y su clave.',
      confirmar: 'Crear invitación',
      cuerpo: h`<div class="field">
          <label class="field__label" for="inv-email">Correo electrónico</label>
          <input class="input" id="inv-email" name="email" type="email" inputmode="email" autocomplete="off" autocapitalize="none" spellcheck="false" placeholder="nombre@bufete.com.pa" data-validate="requerido correo" required />
        </div>
        ${selectorRoles(['ABOGADO'])}`,
      alAbrir: (form) => iniciarSelectorRoles(form),
      alEnviar: async (form) => {
        const roles = rolesMarcados(form);
        const problema = errorDeRoles(roles);
        if (problema) {
          avisoRoles(form, problema);
          return false;
        }
        return apiPost('/equipo/invitaciones', {
          email: form.elements.namedItem('email').value.trim(),
          roles,
        });
      },
    });
    if (!enlace || enlace === true) return;
    await mostrarEnlaceUnico({
      titulo: 'Invitación creada',
      descripcion: `Comparte este enlace con ${enlace.email}. Cuando lo abra, podrá crear su cuenta.`,
      enlace: enlace.enlace,
      expiraEn: enlace.expiraEn,
      etiqueta: 'Enlace de invitación',
    });
    if (estado.tab === 'invitaciones') estado.inv = 'PENDIENTE';
    cargar();
  }

  async function editarRoles(m) {
    const ok = await abrirDialogo({
      titulo: 'Cambiar roles',
      descripcion: `${m.nombre} · ${m.email}. Al guardar se cierran sus sesiones para que los nuevos roles apliquen.`,
      cuerpo: selectorRoles(m.roles),
      alAbrir: (form) => iniciarSelectorRoles(form),
      alEnviar: async (form) => {
        const roles = rolesMarcados(form);
        const problema = errorDeRoles(roles);
        if (problema) {
          avisoRoles(form, problema);
          return false;
        }
        try {
          return await apiPut(`/equipo/miembros/${m.id}/roles`, { roles, revision: m.revision });
        } catch (e) {
          if (e instanceof ApiError && e.codigo === 'CONFLICTO_REVISION') cargar();
          throw e;
        }
      },
    });
    if (ok) {
      toast({ titulo: 'Roles actualizados', texto: m.nombre, tono: 'success' });
      cargar();
    }
  }

  async function editarIdoneidad(m) {
    const ok = await abrirDialogo({
      titulo: 'Idoneidad profesional',
      descripcion: `${m.nombre}. Déjalos en blanco para limpiar el registro.`,
      cuerpo: h`<div class="field">
          <label class="field__label" for="idon-ref">Referencia</label>
          <input class="input" id="idon-ref" name="referencia" type="text" value="${m.idoneidadRef ?? ''}" placeholder="Idoneidad N.º 123" />
        </div>
        <div class="field">
          <label class="field__label" for="idon-fecha">Vigente hasta</label>
          <input class="input" id="idon-fecha" name="vigenteHasta" type="date" value="${m.idoneidadVigenteHasta ?? ''}" />
        </div>`,
      alEnviar: async (form) => {
        const referencia = form.elements.namedItem('referencia').value.trim();
        const vigenteHasta = form.elements.namedItem('vigenteHasta').value;
        return apiPatch(`/equipo/miembros/${m.id}/idoneidad`, {
          referencia: referencia || null,
          vigenteHasta: vigenteHasta || null,
        });
      },
    });
    if (ok) {
      toast({ titulo: 'Idoneidad actualizada', texto: m.nombre, tono: 'success' });
      cargar();
    }
  }

  async function desactivar(m) {
    const ok = await abrirDialogo({
      titulo: 'Desactivar integrante',
      descripcion: `${m.nombre} dejará de poder ingresar y se cerrarán sus sesiones. Podrás reactivarlo después.`,
      confirmar: 'Desactivar',
      tono: 'danger',
      cuerpo: h`<div class="field">
        <label class="field__label" for="des-motivo">Motivo (opcional)</label>
        <textarea class="textarea" id="des-motivo" name="motivo" rows="3" maxlength="500" placeholder="Queda en la auditoría"></textarea>
      </div>`,
      alEnviar: (form) => {
        const motivo = form.elements.namedItem('motivo').value.trim();
        return apiPost(`/equipo/miembros/${m.id}/desactivar`, motivo ? { motivo } : undefined);
      },
    });
    if (ok) {
      toast({ titulo: 'Integrante desactivado', texto: m.nombre, tono: 'success' });
      cargar();
    }
  }

  async function reactivar(m) {
    try {
      await apiPost(`/equipo/miembros/${m.id}/reactivar`);
      toast({ titulo: 'Integrante reactivado', texto: m.nombre, tono: 'success' });
      cargar();
    } catch (e) {
      manejarError(e);
    }
  }

  async function enlaceRecuperacion(m) {
    const si = await confirmarSensible({
      titulo: 'Generar enlace de recuperación',
      mensaje:
        'El enlace vale 30 minutos y un solo uso. Quien lo tenga podrá fijar una clave nueva para esta cuenta.',
      hechos: [
        ['Integrante', m.nombre],
        ['Correo', m.email],
      ],
      confirmar: 'Generar enlace',
      tono: 'primary',
    });
    if (!si) return;
    try {
      const r = await apiPost(`/equipo/miembros/${m.id}/enlace-recuperacion`);
      await mostrarEnlaceUnico({
        titulo: 'Enlace de recuperación',
        descripcion: `Entrégaselo a ${m.nombre} por un canal seguro.`,
        enlace: r.url,
        expiraEn: r.expiraEn,
        etiqueta: 'Enlace de recuperación',
      });
    } catch (e) {
      manejarError(e);
    }
  }

  async function restablecerDosFactores(m) {
    const ok = await abrirDialogo({
      titulo: 'Restablecer verificación en dos pasos',
      descripcion: `${m.nombre}. Hazlo solo tras comprobar su identidad. Se cierran sus sesiones y deberá activarla de nuevo.`,
      confirmar: 'Restablecer',
      tono: 'danger',
      cuerpo: h`<div class="field">
          <label class="field__label" for="r2-motivo">Motivo</label>
          <input class="input" id="r2-motivo" name="motivo" type="text" maxlength="300" placeholder="Perdió el teléfono" data-validate="requerido" required />
        </div>
        <div class="field">
          <label class="field__label" for="r2-evidencia">Cómo verificaste su identidad</label>
          <textarea class="textarea" id="r2-evidencia" name="evidencia" rows="3" maxlength="300" placeholder="Videollamada con documento de identidad. Queda en la auditoría" data-validate="requerido" required></textarea>
        </div>`,
      alEnviar: async (form) => {
        await apiPost(`/equipo/miembros/${m.id}/restablecer-2fa`, {
          motivo: form.elements.namedItem('motivo').value.trim(),
          evidencia: form.elements.namedItem('evidencia').value.trim(),
        });
        return true;
      },
    });
    if (ok) {
      toast({ titulo: 'Verificación restablecida', texto: m.nombre, tono: 'success' });
      cargar();
    }
  }

  async function gestionar(m) {
    const esYo = m.id === yo;
    let elegido = null;
    const acciones = [
      {
        id: 'roles',
        icono: 'key',
        titulo: 'Cambiar roles',
        texto: 'Qué puede hacer en el portal.',
      },
      ...(m.roles.includes('ABOGADO')
        ? [
            {
              id: 'idoneidad',
              icono: 'scale',
              titulo: 'Idoneidad profesional',
              texto: 'Referencia y vigencia.',
            },
          ]
        : []),
      ...(m.activo
        ? [
            {
              id: 'recuperacion',
              icono: 'link',
              titulo: 'Enlace de recuperación',
              texto: 'Para restablecer su clave.',
            },
          ]
        : []),
      ...(m.mfaActivo && !esYo
        ? [
            {
              id: 'dosfa',
              icono: 'shield',
              titulo: 'Restablecer dos pasos',
              texto: 'Si perdió su teléfono y sus códigos.',
            },
          ]
        : []),
      m.activo
        ? {
            id: 'desactivar',
            icono: 'x-circle',
            titulo: 'Desactivar',
            texto: esYo
              ? 'No puedes desactivarte a ti mismo.'
              : 'Bloquea el ingreso y cierra sesiones.',
            peligro: true,
            bloqueada: esYo,
          }
        : {
            id: 'reactivar',
            icono: 'refresh',
            titulo: 'Reactivar',
            texto: 'Vuelve a permitirle ingresar.',
          },
    ];
    await abrirDialogo({
      titulo: m.nombre,
      descripcion: m.email,
      confirmar: null,
      cancelar: 'Cerrar',
      cuerpo: h`<ul class="manage-list">${acciones.map(
        (
          a,
        ) => h`<li><button type="button" class="manage-item ${a.peligro ? 'is-danger' : ''}" data-accion="${a.id}" ${a.bloqueada ? h`disabled` : ''}>
          <span class="orb orb--sm">${icono(a.icono)}</span>
          <span class="manage-item__txt"><strong>${a.titulo}</strong><small>${a.texto}</small></span>
          ${icono('chevron-right', 'i--sm')}
        </button></li>`,
      )}</ul>`,
      alAbrir: (form, d) => {
        form.addEventListener('click', (e) => {
          const b = e.target instanceof Element ? e.target.closest('[data-accion]') : null;
          if (!b || b.disabled) return;
          elegido = b.dataset.accion;
          d.close();
        });
      },
    });
    if (!elegido) return;
    const acciones_ = {
      roles: editarRoles,
      idoneidad: editarIdoneidad,
      desactivar,
      reactivar,
      recuperacion: enlaceRecuperacion,
      dosfa: restablecerDosFactores,
    };
    await acciones_[elegido](m);
  }

  async function revocar(id, correo) {
    const si = await confirmarSensible({
      titulo: 'Revocar invitación',
      mensaje:
        'El enlace dejará de funcionar. Si cambias de idea, tendrás que crear otra invitación.',
      hechos: [['Correo', correo]],
      confirmar: 'Revocar',
    });
    if (!si) return;
    try {
      await apiDelete(`/equipo/invitaciones/${id}`);
      toast({ titulo: 'Invitación revocada', texto: correo, tono: 'success' });
      cargar();
    } catch (e) {
      manejarError(e);
      cargar();
    }
  }

  /* --- eventos --- */
  raiz.addEventListener('click', (e) => {
    const t = e.target instanceof Element ? e.target : null;
    if (!t) return;
    if (t.closest('[data-invitar]')) return void invitar();
    if (t.closest('[data-reintentar]')) return void cargar();
    const g = t.closest('[data-gestionar]');
    if (g) {
      const m = estado.miembros?.items.find((x) => x.id === g.dataset.gestionar);
      if (m) gestionar(m);
      return;
    }
    const r = t.closest('[data-revocar]');
    if (r) return void revocar(r.dataset.revocar, r.dataset.correo);
    const f = t.closest('[data-filtro]');
    if (f) {
      estado.inv = f.dataset.filtro;
      return void cargar();
    }
    const p = t.closest('[data-pag]');
    if (p) {
      estado.page += p.dataset.pag === 'next' ? 1 : -1;
      cargar();
    }
  });

  const lista = raiz.querySelector('[data-tabs]');
  iniciarTabs(lista);
  lista.addEventListener('tm:tab', () => {
    estado.tab = lista.querySelector('[aria-selected="true"]').id.replace('tab-', '');
    estado.tab =
      { miembros: 'miembros', invitaciones: 'invitaciones', matriz: 'matriz' }[estado.tab] ??
      'miembros';
    cargar();
  });
  cargar();
}
