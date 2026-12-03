// P08 · Documentos: historial de archivos autorizados (DOC-11) y, para el administrador, la bandeja de cuarentena (DOC-13/14).
import { manejarError } from '../../components/errores.js';
import { toast } from '../../components/toast.js';
import { apiGet, apiPost } from '../../core/api.js';
import { formatearBytes } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { esAdministracion } from '../../core/sesion.js';
import { iniciarReveal } from '../../motion/reveal.js';
import { tiposDocumento } from '../datos.js';
import { botonDescarga, chipsDeArchivo, enlazarDescargas } from '../documentos-ui.js';
import {
  barraHerramientas,
  cabeceraPagina,
  chipMini,
  fechaRelativa,
  filaBarra,
  selectorBarra,
  tablaDensa,
} from '../lista.js';
import {
  campoBusqueda,
  crearCargador,
  esqueletoLista,
  paginador,
  retardar,
  vacioIlustrado,
} from '../ui.js';

const TAM = 14;

export function render() {
  const admin = esAdministracion();
  return h`<div class="view__inner">
    ${cabeceraPagina({
      eyebrow: admin ? 'Seguridad de archivos' : 'Biblioteca',
      titulo: admin ? 'Cuarentena de documentos' : 'Documentos',
      texto: admin
        ? 'Archivos que el análisis no pudo dar por seguros. Sin nombre, cliente ni contenido: solo lo necesario para decidir.'
        : 'Archivos de los casos que puedes ver, con su estado de seguridad, vigencia y huella.',
    })}
    <div class="lista-v2" data-docs aria-live="polite"></div>
  </div>`;
}

/* ------------------------------ cuarentena (administrador) ------------------------------ */

const nombreTipo = (t) =>
  t
    .replaceAll('_', ' ')
    .toLowerCase()
    .replace(/^./, (x) => x.toUpperCase());

function filaCuarentena(d) {
  const enCuarentena = d.estado === 'CUARENTENA';
  return h`<tr data-doc-q="${d.documentoId}">
    <td><span class="cell-persona"><span class="ico-chip ico-chip--sm" data-tone="${enCuarentena ? 'warning' : 'danger'}">${icono(enCuarentena ? 'shield' : 'x-circle', 'i--sm')}</span><span><span class="cell-main">${nombreTipo(d.tipoDocumento)}</span><span class="cell-sub">Subido por ${d.subidoPor.nombre}</span></span></span></td>
    <td>${chipMini(d.estado)}</td>
    <td class="cell-motivo">${d.motivo ?? '—'}</td>
    <td class="cell-num">${formatearBytes(d.tamanoBytes)}</td>
    <td class="cell-codigo mono" title="Huella parcial del archivo">${d.huellaParcial}…</td>
    <td class="cell-fecha">${fechaRelativa(d.analizadoEn)}<span class="cell-sub"> · ${d.analizador}</span></td>
    <td class="cell-fin">${enCuarentena ? h`<button class="btn btn--secondary btn--sm" type="button" data-reanalizar="${d.documentoId}">${icono('refresh', 'i--sm')}Volver a analizar</button>` : h`<span class="cell-muted">Sin contenido guardado</span>`}</td>
  </tr>`;
}

function avisoReanalisis(estado, motivo) {
  const mapa = {
    CUARENTENA: ['Sigue en cuarentena', 'warning'],
    RECHAZADO: ['Archivo rechazado', 'danger'],
  };
  const [titulo, tono] = mapa[estado] ?? ['Archivo liberado', 'success'];
  toast({ titulo, texto: motivo ?? 'El nuevo análisis no encontró problemas.', tono });
}

async function reanalizar(boton, recargar) {
  boton.setAttribute('aria-busy', 'true');
  try {
    const r = await apiPost(`/documentos/${boton.dataset.reanalizar}/reanalizar`);
    avisoReanalisis(r?.estado, r?.motivo);
    recargar();
  } catch (e) {
    manejarError(e);
  } finally {
    boton.removeAttribute('aria-busy');
  }
}

function pintarCuarentena(cont, bruta, recargar) {
  const orden = (d) => (d.estado === 'CUARENTENA' ? 0 : 1);
  const items = [...bruta.items].sort((a, b) => orden(a) - orden(b));
  const q = items.filter((d) => d.estado === 'CUARENTENA').length;
  const r = items.length - q;
  montar(
    cont,
    h`<div class="resumen-chips" aria-label="Resumen">
        <span class="chip" data-tone="warning">${icono('shield', 'i--sm')}<span><b>${q}</b> en cuarentena</span></span>
        <span class="chip" data-tone="danger">${icono('x-circle', 'i--sm')}<span><b>${r}</b> rechazado${r === 1 ? '' : 's'}</span></span>
        <span class="resumen-chips__nota">${icono('lock', 'i--sm')}Un archivo en cuarentena nunca se descarga</span>
      </div>
      ${
        items.length
          ? tablaDensa({
              caption: 'Archivos en cuarentena o rechazados',
              columnas: [
                { texto: 'Documento' },
                { texto: 'Estado' },
                { texto: 'Motivo' },
                { texto: 'Tamaño', clase: 'col-num' },
                { texto: 'Huella' },
                { texto: 'Analizado' },
                { texto: 'Acción', oculto: true },
              ],
              filas: items.map(filaCuarentena),
            })
          : vacioIlustrado({
              icono: 'shield',
              titulo: 'Cuarentena vacía',
              texto: 'Ningún archivo está pendiente de revisión. Los dudosos aparecerán aquí.',
            })
      }`,
  );
  cont
    .querySelectorAll('[data-reanalizar]')
    .forEach((b) => b.addEventListener('click', () => reanalizar(b, recargar)));
}

/* ------------------------------ historial (abogado, asistente, revisor) ------------------------------ */

function filaHistorial(d) {
  return h`<tr>
    <td><span class="cell-persona"><span class="ico-chip ico-chip--sm">${icono('doc', 'i--sm')}</span><span><span class="cell-main" title="SHA-256 ${d.sha256 ?? ''}">${d.nombreOriginal}</span><span class="cell-sub">${d.tipo.nombre}${d.versionDoc > 1 ? ` · versión ${d.versionDoc}` : ''}${d.usos > 0 ? ` · ${d.usos} uso${d.usos === 1 ? '' : 's'}` : ''}</span></span></span></td>
    <td><a class="cell-enlace" href="/app/clientes/${d.clienteId}?tab=documentos" data-link>${d.clienteNombre}</a></td>
    <td><span class="cell-chips">${chipsDeArchivo(d)}</span></td>
    <td class="cell-fecha">${d.venceEn ? fechaRelativa(d.venceEn) : h`<span class="cell-muted">Sin vencimiento</span>`}</td>
    <td class="cell-num">${formatearBytes(d.tamanoBytes)}</td>
    <td class="cell-fecha" title="Subido por ${d.subidoPor?.nombre ?? ''}">${fechaRelativa(d.subidoEn)}</td>
    <td class="cell-fin">${botonDescarga(`/documentos/${d.id}/contenido`, d.nombreOriginal, d)}</td>
  </tr>`;
}

function marcoHistorial(tipos) {
  return h`${barraHerramientas(
    filaBarra(
      campoBusqueda({
        id: 'hd-q',
        etiqueta: 'Buscar documentos',
        placeholder: 'Buscar por nombre de archivo',
      }),
      h`<form class="listbar__row" data-filtros role="group" aria-label="Filtrar documentos" novalidate>
          ${selectorBarra({ id: 'hd-tipo', nombre: 'tipo', etiqueta: 'Tipo de documento', opciones: tipos.map((t) => [t.codigo, t.nombre]), vacio: 'Todos los tipos' })}
          ${selectorBarra({
            id: 'hd-estado',
            nombre: 'estado',
            etiqueta: 'Estado de seguridad',
            opciones: [
              ['DISPONIBLE', 'Disponible'],
              ['CUARENTENA', 'En cuarentena'],
              ['RECHAZADO', 'Rechazado'],
            ],
            vacio: 'Todos los estados',
          })}
        </form>`,
    ),
  )}
    <p class="resumen-lista" data-resumen role="status" aria-live="polite"></p>
    <div data-resultado aria-live="polite"></div>`;
}

function listaHistorial(pagina, filtrado) {
  if (pagina.items.length === 0) {
    return vacioIlustrado({
      icono: 'doc',
      titulo: filtrado ? 'Ningún documento coincide' : 'Sin documentos todavía',
      texto: filtrado
        ? 'Prueba con otro tipo, estado o texto.'
        : 'Los archivos que adjuntes a un expediente aparecerán aquí, con su huella y su estado.',
    });
  }
  return tablaDensa({
    caption: 'Historial de documentos',
    testid: 'tabla-documentos',
    columnas: [
      { texto: 'Archivo' },
      { texto: 'Cliente' },
      { texto: 'Estado' },
      { texto: 'Vence' },
      { texto: 'Tamaño', clase: 'col-num' },
      { texto: 'Subido' },
      { texto: 'Descargar', oculto: true },
    ],
    filas: pagina.items.map(filaHistorial),
    pie: pagina.total > TAM ? paginador(pagina) : '',
  });
}

async function iniciarHistorial(cont) {
  montar(cont, marcoHistorial(await tiposDocumento()));
  const form = cont.querySelector('[data-filtros]');
  const entrada = cont.querySelector('[data-buscar-vista]');
  const zona = cont.querySelector('[data-resultado]');
  const resumen = cont.querySelector('[data-resumen]');
  const estado = { page: 0 };
  const cargar = async () => {
    const params = {
      q: entrada.value.trim() || undefined,
      tipo: form.elements.namedItem('tipo').value || undefined,
      estado: form.elements.namedItem('estado').value || undefined,
      page: estado.page,
      size: TAM,
    };
    const pagina = await apiGet('/documentos', { params });
    montar(
      resumen,
      h`<strong>${pagina.total}</strong> ${pagina.total === 1 ? 'documento' : 'documentos'}`,
    );
    montar(zona, listaHistorial(pagina, Boolean(params.q || params.tipo || params.estado)));
    iniciarReveal(zona);
  };
  const recargar = () => cargar().catch((e) => manejarError(e));
  const reiniciar = () => {
    estado.page = 0;
    recargar();
  };
  form.addEventListener('submit', (e) => e.preventDefault());
  entrada.addEventListener('input', retardar(reiniciar, 300));
  form.addEventListener('change', reiniciar);
  zona.addEventListener('click', (ev) => {
    const pag = ev.target instanceof Element ? ev.target.closest('[data-pag]') : null;
    if (!pag) return;
    estado.page += pag.dataset.pag === 'next' ? 1 : -1;
    recargar();
  });
  enlazarDescargas(cont);
  await cargar();
}

export function iniciar(raiz) {
  const cont = raiz.querySelector('[data-docs]');
  const cargar = crearCargador(cont, {
    esqueleto: () => esqueletoLista(5),
    titulo: 'No pudimos cargar los documentos',
  });
  if (esAdministracion()) {
    const recargar = () =>
      cargar(
        () => apiGet('/documentos/cuarentena'),
        (p) => pintarCuarentena(cont, p, recargar),
      );
    recargar();
    return;
  }
  cargar(
    () => tiposDocumento(),
    () => iniciarHistorial(cont).catch((e) => manejarError(e)),
  );
}
