// P24 · Consola del proveedor, tramo de catalogo (CAT-06..11): versiones, edicion de metadatos, publicar y retirar.
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { toast } from '../../components/toast.js';
import { apiGet, apiPost, apiPut } from '../../core/api.js';
import { formatearFecha, formatearFechaHora } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { modalidades, olvidarCatalogo } from '../datos.js';
import { hoyPanama } from '../dominio.js';
import {
  avisoValidar,
  cabecera,
  chipsFiltro,
  crearCargador,
  esqueletoLista,
  marcarChips,
  vacioIlustrado,
} from '../ui.js';
import { verRequisitos } from './catalogo.js';
import { iniciarIntegraciones } from './proveedor-integraciones.js';

function seccionDe(ctx) {
  return ctx?.consulta?.get('seccion') === 'integraciones' ? 'integraciones' : 'catalogo';
}

function selectorSeccion(actual) {
  return h`<nav class="segmented segmented--enlaces" aria-label="Secciones de la consola">
    <a href="/app/proveedor" data-link aria-pressed="${String(actual === 'catalogo')}">${icono('layers', 'i--sm')} Catálogo</a>
    <a href="/app/proveedor?seccion=integraciones" data-link aria-pressed="${String(actual === 'integraciones')}" data-testid="seccion-integraciones">${icono('plug', 'i--sm')} Integraciones</a>
  </nav>`;
}

export function render(ctx) {
  if (seccionDe(ctx) === 'integraciones') {
    return h`<div class="view__inner">
    ${cabecera({
      eyebrow: 'Consola del proveedor',
      titulo: 'Integraciones con entidades',
      texto:
        'Modo, vigencia, tiempos y límites de los conectores al Tribunal Electoral, la Caja de Seguro Social y el Registro Público. El secreto nunca se muestra.',
      acciones: selectorSeccion('integraciones'),
    })}
    <div data-integraciones aria-live="polite"></div>
  </div>`;
  }
  return h`<div class="view__inner">
    ${cabecera({
      eyebrow: 'Consola del proveedor',
      titulo: 'Catálogo de trámites',
      texto:
        'Publica versiones con fuente, fecha de revisión y aprobador. Publicar una versión nueva no altera los expedientes ya abiertos: conservan la suya.',
      acciones: selectorSeccion('catalogo'),
    })}
    ${avisoValidar('Mientras no se cargue la ficha oficial vigente, el contenido debe seguir marcado «A validar».')}
    <div data-modalidades></div>
    <div class="panel-datos" data-versiones aria-live="polite"></div>
  </div>`;
}

function filaVersion(v, m) {
  const acciones = [];
  if (v.estado === 'BORRADOR_A_VALIDAR') {
    acciones.push(
      ['editar', 'pen', 'Editar datos', 'btn--secondary'],
      ['publicar', 'check-circle', 'Publicar', 'btn--primary'],
    );
  }
  if (v.estado === 'PUBLICADA') {
    acciones.push(['requisitos', 'list', 'Requisitos', 'btn--secondary']);
  }
  acciones.push(['cambios', 'history', 'Cambios', 'btn--ghost']);
  // la accion destructiva va al final y separada del resto
  if (v.estado === 'PUBLICADA')
    acciones.push(['retirar', 'archive', 'Retirar', 'btn--ghost btn--peligro']);
  return h`<li class="version" data-reveal="soft" data-version="${v.id}">
    <span class="version__txt">
      <strong>Versión ${v.numero} ${chipEstadoSeguro(v.estado)} ${v.aValidar ? chipEstadoSeguro('A_VALIDAR') : ''}</strong>
      <small>${v.fuente ?? 'Sin fuente'} · revisada ${v.fechaRevision ? formatearFecha(v.fechaRevision) : '—'} · ${v.aprobador ?? 'sin aprobador'}</small>
    </span>
    <span class="version__acciones">${acciones.map(([a, ic, t, c]) => h`<button class="btn ${c} btn--sm" type="button" data-v-accion="${a}" data-id="${v.id}" data-modalidad="${m.id}">${icono(ic, 'i--sm')}${t}</button>`)}</span>
  </li>`;
}

function panelVersiones(m, versiones) {
  return h`<section class="panel" aria-labelledby="h-vers">
    <div class="panel__head"><h2 id="h-vers">${m.nombre}</h2>
      <button class="btn btn--primary btn--sm" type="button" data-nueva data-modalidad="${m.id}">${icono('plus', 'i--sm')}Nueva versión (copia de la vigente)</button></div>
    ${versiones.length ? h`<ul class="versiones">${versiones.map((v) => filaVersion(v, m))}</ul>` : vacioIlustrado({ icono: 'layers', titulo: 'Sin versiones', texto: 'Crea la primera versión como borrador.' })}
  </section>`;
}

function camposPublicacion(v) {
  return h`<div class="field"><label class="field__label" for="pv-fuente">Fuente oficial</label><input class="input" id="pv-fuente" name="fuente" type="text" value="${v.fuente ?? ''}" data-validate="requerido" required /></div>
    <div class="field"><label class="field__label" for="pv-url">Enlace a la fuente (opcional)</label><input class="input" id="pv-url" name="fuenteUrl" type="url" value="${v.fuenteUrl ?? ''}" placeholder="https://" /></div>
    <div class="form-grid">
      <div class="field"><label class="field__label" for="pv-fecha">Fecha de revisión</label><input class="input" id="pv-fecha" name="fechaRevision" type="date" max="${hoyPanama()}" value="${v.fechaRevision ?? ''}" data-validate="requerido" required /></div>
      <div class="field"><label class="field__label" for="pv-apr">Aprobador</label><input class="input" id="pv-apr" name="aprobador" type="text" value="${v.aprobador ?? ''}" data-validate="requerido" required /></div>
    </div>
    <label class="check"><input type="checkbox" name="aValidar" ${v.aValidar ? h`checked` : ''} /><span>Mantener como «A validar» (sin revisión profesional todavía)</span></label>`;
}

function leerPublicacion(form) {
  const v = (n) => form.elements.namedItem(n).value.trim();
  return {
    fuente: v('fuente'),
    fuenteUrl: v('fuenteUrl') || null,
    fechaRevision: v('fechaRevision'),
    aprobador: v('aprobador'),
    aValidar: form.elements.namedItem('aValidar').checked,
  };
}

/* ------------------------------ acciones ------------------------------ */

async function nuevaVersion(k, modalidadId) {
  const vigente = k.versiones.find((v) => v.estado === 'PUBLICADA');
  await apiPost(`/proveedor/catalogo/modalidades/${modalidadId}/versiones`, {
    copiarDeVersionId: vigente?.id ?? null,
  });
  toast({
    titulo: 'Borrador creado',
    texto: 'Edítalo y publícalo cuando esté listo.',
    tono: 'success',
  });
}

async function editar(k, v) {
  const ok = await abrirDialogo({
    titulo: `Editar versión ${v.numero}`,
    descripcion:
      'Datos de la fuente. El contenido (campos y requisitos) se copia de la versión vigente.',
    cuerpo: camposPublicacion(v),
    alEnviar: (form) => apiPut(`/proveedor/catalogo/versiones/${v.id}`, leerPublicacion(form)),
  });
  if (ok) toast({ titulo: 'Borrador actualizado', tono: 'success' });
  return Boolean(ok);
}

async function publicar(k, v) {
  const ok = await abrirDialogo({
    titulo: `Publicar versión ${v.numero}`,
    descripcion: 'Retira la versión vigente. Los expedientes ya abiertos no cambian.',
    cuerpo: camposPublicacion(v),
    confirmar: 'Publicar',
    alEnviar: (form) =>
      apiPost(`/proveedor/catalogo/versiones/${v.id}/publicar`, leerPublicacion(form)),
  });
  if (ok) {
    olvidarCatalogo();
    toast({ titulo: 'Versión publicada', texto: `Versión ${v.numero}`, tono: 'success' });
  }
  return Boolean(ok);
}

async function retirar(k, v) {
  const ok = await abrirDialogo({
    titulo: `Retirar versión ${v.numero}`,
    descripcion:
      'Los bufetes dejarán de poder abrir expedientes con ella. Los expedientes existentes la conservan.',
    cuerpo: h`<div class="field"><label class="field__label" for="rt-m">Motivo</label><textarea class="textarea" id="rt-m" name="motivo" rows="3" maxlength="500" data-validate="requerido" required></textarea></div>`,
    confirmar: 'Retirar',
    tono: 'danger',
    alEnviar: (form) =>
      apiPost(`/proveedor/catalogo/versiones/${v.id}/retirar`, {
        motivo: form.elements.namedItem('motivo').value.trim(),
      }),
  });
  if (ok) {
    olvidarCatalogo();
    toast({ titulo: 'Versión retirada', tono: 'success' });
  }
  return Boolean(ok);
}

async function cambios(k, v) {
  const lista = await apiGet(`/proveedor/catalogo/versiones/${v.id}/cambios`);
  await abrirDialogo({
    titulo: `Cambios de la versión ${v.numero}`,
    confirmar: null,
    cancelar: 'Cerrar',
    cuerpo: lista.length
      ? h`<ol class="historial">${lista.map((c) => h`<li data-tipo="${c.accion}"><span class="historial__titulo">${c.accion}</span><span class="historial__meta">${formatearFechaHora(c.creadoEn)}</span>${c.detalle ? h`<span class="historial__motivo">${c.detalle}</span>` : ''}</li>`)}</ol>`
      : h`<p class="text-2">Sin cambios registrados.</p>`,
  });
  return false;
}

async function requisitos(k, v, m) {
  await verRequisitos(m);
  return false;
}

const ACCIONES = { editar, publicar, retirar, cambios, requisitos };

/* ------------------------------ controlador ------------------------------ */

export function iniciar(raiz, ctx) {
  if (seccionDe(ctx) === 'integraciones') {
    iniciarIntegraciones(raiz.querySelector('[data-integraciones]'));
    return;
  }
  const zonaMods = raiz.querySelector('[data-modalidades]');
  const zonaVers = raiz.querySelector('[data-versiones]');
  const cargarMods = crearCargador(zonaMods, {
    esqueleto: () => esqueletoLista(2),
    titulo: 'No pudimos cargar el catálogo',
  });
  const cargarVers = crearCargador(zonaVers, {
    esqueleto: () => esqueletoLista(3),
    titulo: 'No pudimos cargar las versiones',
  });
  const k = { mods: [], mod: null, versiones: [] };

  const recargarVersiones = () =>
    cargarVers(
      () => apiGet(`/catalogo/modalidades/${k.mod.id}/versiones`),
      (versiones) => {
        k.versiones = versiones;
        montar(zonaVers, panelVersiones(k.mod, versiones));
      },
    );

  cargarMods(modalidades, (mods) => {
    k.mods = mods;
    k.mod = mods[0];
    montar(
      zonaMods,
      chipsFiltro({
        nombre: 'modalidad',
        etiqueta: 'Modalidad',
        opciones: mods.map((m) => [String(m.id), m.nombre]),
        valor: String(k.mod.id),
      }),
    );
    recargarVersiones();
  });

  zonaMods.addEventListener('click', (ev) => {
    const b = ev.target instanceof Element ? ev.target.closest('[data-valor]') : null;
    if (!b) return;
    k.mod = k.mods.find((m) => String(m.id) === b.dataset.valor);
    marcarChips(zonaMods.querySelector('[data-chips]'), b.dataset.valor);
    recargarVersiones();
  });

  zonaVers.addEventListener('click', async (ev) => {
    const t = ev.target instanceof Element ? ev.target : null;
    const nueva = t?.closest('[data-nueva]');
    const accion = t?.closest('[data-v-accion]');
    try {
      if (nueva) {
        await nuevaVersion(k, nueva.dataset.modalidad);
        recargarVersiones();
      } else if (accion) {
        const v = k.versiones.find((x) => x.id === accion.dataset.id);
        const cambio = await ACCIONES[accion.dataset.vAccion](k, v, k.mod);
        if (cambio) {
          recargarVersiones();
          const refrescada = await modalidades().catch(() => null);
          if (refrescada) k.mods = refrescada;
        }
      }
    } catch (e) {
      manejarError(e);
    }
  });
}
