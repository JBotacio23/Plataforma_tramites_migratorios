// Pestaña Documentos de la ficha del cliente (DOC-06, 07, 09, 15): repositorio reutilizable con estado, versiones y subida.
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { iniciarSubida, zonaSubida } from '../../components/subida.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet, apiPatch, apiSubir } from '../../core/api.js';
import { formatearFecha } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { puede } from '../../core/sesion.js';
import { limitesDocumentos, tiposDocumento } from '../datos.js';
import { botonDescarga, chipsDeArchivo, enlazarDescargas, metaArchivo } from '../documentos-ui.js';
import { paginador, retardar, selector, vacioIlustrado } from '../ui.js';

const TAM = 8;

function filaDocumento(d, i) {
  return h`<li class="archivo archivo--fila" data-doc="${d.id}" data-reveal="soft" style="--i: ${Math.min(i, 6)}">
    <span class="orb orb--sm">${icono('doc', 'i--sm')}</span>
    <span class="archivo__txt"><strong>${d.nombreOriginal}</strong><small>${d.tipo.nombre} · ${metaArchivo(d)}</small></span>
    <span class="archivo__chips">${chipsDeArchivo(d)}${d.usos > 0 ? h`<span class="chip chip--sm" data-tone="violet" title="Adjuntado en expedientes"><span>${d.usos} uso${d.usos === 1 ? '' : 's'}</span></span>` : ''}</span>
    <span class="archivo__acciones">
      ${botonDescarga(`/documentos/${d.id}/contenido`, d.nombreOriginal, d)}
      <button class="btn btn--ghost btn--sm" type="button" data-versiones="${d.id}">${icono('history', 'i--sm')}Versiones</button>
      <button class="btn btn--ghost btn--sm" type="button" data-editar-doc="${d.id}">${icono('pen', 'i--sm')}Fechas</button>
    </span>
    ${d.estadoSeguridad === 'CUARENTENA' ? h`<p class="archivo__nota" data-tone="warning">${icono('shield', 'i--sm')}<span>En cuarentena, pendiente de revisión del administrador.</span></p>` : ''}
    ${d.estadoSeguridad === 'RECHAZADO' && d.motivoRechazo ? h`<p class="archivo__nota" data-tone="danger">${icono('x-circle', 'i--sm')}<span>Rechazado: ${d.motivoRechazo}</span></p>` : ''}
  </li>`;
}

function lista(pagina, hayFiltro) {
  if (pagina.items.length === 0) {
    return vacioIlustrado({
      icono: 'doc',
      titulo: hayFiltro ? 'Ningún documento coincide' : 'Sin documentos todavía',
      texto: hayFiltro
        ? 'Prueba con otro tipo, estado o texto.'
        : 'Los archivos que subas aquí se pueden reutilizar en cualquier expediente de este cliente.',
    });
  }
  return h`<ul class="lista-archivos">${pagina.items.map(filaDocumento)}</ul>${pagina.total > TAM ? paginador(pagina) : ''}`;
}

async function verVersiones(id, nombre) {
  const versiones = await apiGet(`/documentos/${id}/versiones`);
  await abrirDialogo({
    titulo: 'Versiones y usos',
    descripcion: nombre,
    confirmar: null,
    cancelar: 'Cerrar',
    cuerpo: h`<ol class="versiones-doc">${versiones.map(
      (
        v,
      ) => h`<li><div class="versiones-doc__cab"><strong>Versión ${v.documento.versionDoc}</strong>${chipsDeArchivo(v.documento)}<span class="text-3">${v.documento.nombreOriginal}</span></div>
      ${v.usos.length ? h`<ul>${v.usos.map((u) => h`<li>${icono('folder', 'i--sm')}<span>${u.expedienteCodigo} · versión ${u.versionNumero} (${u.versionEstado.toLowerCase().replaceAll('_', ' ')})${u.remitidaEn ? ` · remitida ${formatearFecha(u.remitidaEn)}` : ''}</span>${chipEstadoSeguro(u.estadoAdjunto)}</li>`)}</ul>` : h`<p class="text-3">Sin usos en expedientes.</p>`}</li>`,
    )}</ol>`,
  });
}

async function editarFechas(d, tipos) {
  return abrirDialogo({
    titulo: 'Fechas y tipo del documento',
    descripcion: d.nombreOriginal,
    cuerpo: h`${selector({ id: 'ed-tipo', nombre: 'tipoDocumento', etiqueta: 'Tipo', opciones: tipos.map((t) => [t.codigo, t.nombre]), valor: d.tipo.codigo, ayuda: 'No se puede cambiar el tipo mientras el documento está adjunto a un expediente.' })}
      <div class="form-grid2">
        <div class="field"><label class="field__label" for="ed-em">Emitido el</label><input class="input" id="ed-em" name="emitidoEn" type="date" value="${d.emitidoEn ?? ''}" /></div>
        <div class="field"><label class="field__label" for="ed-ve">Vence el</label><input class="input" id="ed-ve" name="venceEn" type="date" value="${d.venceEn ?? ''}" /></div>
      </div>
      ${d.venceEn ? h`<label class="check"><input type="checkbox" name="limpiarVence" /><span>Quitar la fecha de vencimiento</span></label>` : ''}`,
    confirmar: 'Guardar',
    alEnviar: (form) => {
      const v = (n) => form.elements.namedItem(n)?.value || undefined;
      return apiPatch(`/documentos/${d.id}`, {
        tipoDocumento: v('tipoDocumento') === d.tipo.codigo ? undefined : v('tipoDocumento'),
        emitidoEn: v('emitidoEn'),
        venceEn: v('venceEn'),
        limpiarVence: form.elements.namedItem('limpiarVence')?.checked || undefined,
      });
    },
  });
}

function panelSubida(tipos, limites) {
  return h`<section class="panel" data-subir-panel hidden aria-labelledby="h-sub">
    <div class="panel__head"><h2 id="h-sub">Subir al repositorio del cliente</h2></div>
    ${selector({ id: 'rp-tipo', nombre: 'tipoDocumento', etiqueta: 'Tipo de documento', opciones: tipos.map((t) => [t.codigo, t.nombre]), requerido: true, vacio: 'Elige el tipo' })}
    ${zonaSubida({ id: 'rp-archivo', titulo: 'Arrastra el archivo aquí', limites })}
  </section>`;
}

/** @param {any} k controlador de la ficha del cliente */
export async function cargar(k) {
  const [tipos, limites] = await Promise.all([tiposDocumento(), limitesDocumentos()]);
  const clienteId = k.c.clienteId;
  const puedeSubir =
    k.c.estado === 'ACTIVO' &&
    ['TITULAR', 'DELEGADO'].includes(k.c.nivel) &&
    puede('ADJUNTAR_DOCUMENTOS');
  const frag = h`<div class="stack" style="--stack: 1.1rem">
    <div class="barra-pestana">
      <p class="text-2">Repositorio del cliente: lo que subas se puede reutilizar en sus expedientes sin volver a cargarlo.</p>
      ${puedeSubir ? h`<button class="btn btn--primary btn--sm" type="button" data-abrir-subida aria-expanded="false">${icono('upload', 'i--sm')}Subir documento</button>` : ''}
    </div>
    ${puedeSubir ? panelSubida(tipos, limites) : ''}
    <form class="toolbar filtros-doc" data-filtros-doc role="group" aria-label="Filtrar documentos" novalidate>
      <div class="field field--search"><label class="sr-only" for="fd-q">Buscar documentos</label><div class="input-icon">${icono('search')}<input class="input" id="fd-q" name="q" type="search" placeholder="Buscar por nombre de archivo" autocomplete="off" /></div></div>
      <div class="toolbar__row">
        <label class="sr-only" for="fd-tipo">Tipo</label><select class="select select--chico" id="fd-tipo" name="tipo"><option value="">Todos los tipos</option>${tipos.map((t) => h`<option value="${t.codigo}">${t.nombre}</option>`)}</select>
        <label class="sr-only" for="fd-estado">Estado</label><select class="select select--chico" id="fd-estado" name="estado"><option value="">Todos los estados</option><option value="DISPONIBLE">Disponible</option><option value="CUARENTENA">En cuarentena</option><option value="RECHAZADO">Rechazado</option></select>
      </div>
    </form>
    <div data-lista-docs aria-live="polite"></div>
  </div>`;
  return {
    frag,
    alMontar(panel) {
      const zona = panel.querySelector('[data-lista-docs]');
      const form = panel.querySelector('[data-filtros-doc]');
      const estado = { page: 0, items: [] };
      const cargarLista = async () => {
        const f = new FormData(form);
        const params = {
          q: f.get('q') || undefined,
          tipo: f.get('tipo') || undefined,
          estado: f.get('estado') || undefined,
          page: estado.page,
          size: TAM,
        };
        const pagina = await apiGet(`/clientes/${clienteId}/documentos`, { params });
        estado.items = pagina.items;
        montar(zona, lista(pagina, Boolean(params.q || params.tipo || params.estado)));
        zona.querySelectorAll('[data-reveal]').forEach((el) => el.classList.add('is-in'));
      };
      const recargar = () => cargarLista().catch((e) => manejarError(e));
      form.addEventListener('submit', (e) => e.preventDefault());
      form.addEventListener(
        'input',
        retardar(() => {
          estado.page = 0;
          recargar();
        }, 300),
      );
      form.addEventListener('change', () => {
        estado.page = 0;
        recargar();
      });
      enlazarDescargas(panel);

      const zonaSub = panel.querySelector('[data-subida]');
      if (zonaSub) {
        iniciarSubida(zonaSub, {
          limites,
          alSubir: (archivo, extra, alProgreso) => {
            const tipo = panel.querySelector('[name="tipoDocumento"]');
            if (!tipo.value) {
              tipo.focus();
              return Promise.reject(
                new ApiError({
                  status: 422,
                  codigo: 'VALIDACION',
                  detail: 'Elige primero el tipo de documento.',
                }),
              );
            }
            const fd = new FormData();
            fd.append('archivo', archivo);
            fd.append('tipoDocumento', tipo.value);
            if (extra.emitidoEn) fd.append('emitidoEn', extra.emitidoEn);
            if (extra.venceEn) fd.append('venceEn', extra.venceEn);
            return apiSubir(`/clientes/${clienteId}/documentos`, fd, { alProgreso });
          },
          alTerminar: () => {
            toast({ titulo: 'Documento guardado en el repositorio', tono: 'success' });
            panel.querySelector('[data-subir-panel]').hidden = true;
            panel.querySelector('[data-abrir-subida]')?.setAttribute('aria-expanded', 'false');
            k.pestana('documentos', true);
          },
        });
      }
      panel.addEventListener('click', async (ev) => {
        const t = ev.target instanceof Element ? ev.target : null;
        try {
          const abrir = t?.closest('[data-abrir-subida]');
          if (abrir) {
            const p = panel.querySelector('[data-subir-panel]');
            p.hidden = !p.hidden;
            abrir.setAttribute('aria-expanded', String(!p.hidden));
          }
          const ver = t?.closest('[data-versiones]');
          if (ver)
            await verVersiones(
              ver.dataset.versiones,
              estado.items.find((d) => d.id === ver.dataset.versiones)?.nombreOriginal ?? '',
            );
          const ed = t?.closest('[data-editar-doc]');
          const doc = ed && estado.items.find((d) => d.id === ed.dataset.editarDoc);
          if (doc && (await editarFechas(doc, tipos))) {
            toast({ titulo: 'Documento actualizado', tono: 'success' });
            recargar();
          }
          const pag = t?.closest('[data-pag]');
          if (pag) {
            estado.page += pag.dataset.pag === 'next' ? 1 : -1;
            recargar();
          }
        } catch (e) {
          manejarError(e);
        }
      });
      recargar();
    },
  };
}
