// P25 · Catalogo de tramites (CAT-01, CAT-02): modalidades con insignias y requisitos con su fuente y fecha de revision.
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { apiGet } from '../../core/api.js';
import { formatearFecha } from '../../core/format.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { esAbogado } from '../../core/sesion.js';
import { modalidades } from '../datos.js';
import { iniciarReveal } from '../../motion/reveal.js';
import {
  barraHerramientas,
  cabeceraPagina,
  chipsConConteo,
  filaBarra,
  pintarConteos,
} from '../lista.js';
import {
  avisoValidar,
  campoBusqueda,
  crearCargador,
  esqueletoLista,
  marcarChips,
  retardar,
  vacioIlustrado,
} from '../ui.js';

export const ICONOS_MODALIDAD = {
  MATRIMONIO: 'users',
  PENSIONADO: 'card',
  EDUCACION: 'doc',
  SOLVENCIA: 'building',
  VISA_TURISTA: 'globe',
  DEPENDIENTE_RESIDENTE_PERM: 'users',
  PERSONAL_PANAMA_PACIFICO: 'briefcase',
};

const FILTROS = [
  ['', 'Todas'],
  ['NUCLEO', 'Núcleo'],
  ['AMPLIACION', 'Ampliación'],
];

export function render() {
  return h`<div class="view__inner">
    ${cabeceraPagina({
      eyebrow: 'Biblioteca',
      titulo: 'Catálogo de trámites',
      texto:
        'Modalidades que el portal sabe preparar, con la fuente y fecha de revisión de cada requisito.',
    })}
    <div class="lista-v2">
      ${barraHerramientas(
        filaBarra(
          campoBusqueda({
            id: 'q-cat',
            etiqueta: 'Buscar modalidades',
            placeholder: 'Buscar modalidad',
          }),
          chipsConConteo({
            nombre: 'alcance',
            etiqueta: 'Filtrar por alcance',
            opciones: FILTROS,
            valor: '',
          }),
        ),
      )}
      <p class="banner banner--warning" role="note" data-fijo>${icono('alert')}<span><strong>Todo está «A validar».</strong> Hasta que el proveedor cargue la ficha oficial vigente del SNM, valida cada requisito antes de presentar. No es interpretación legal.</span></p>
      <div data-lista></div>
    </div>
  </div>`;
}

export function tarjetaModalidad(m) {
  const nucleo = m.alcance === 'NUCLEO';
  return h`<li class="cat-card" data-reveal="soft">
    <div class="cat-card__top">
      <span class="ico-chip">${icono(ICONOS_MODALIDAD[m.codigo] ?? 'doc')}</span>
      <span class="cat-card__tags">${nucleo ? chipEstadoSeguro('NUCLEO') : chipEstadoSeguro('AMPLIACION')}${(m.insignias ?? []).filter((i) => i !== 'AMPLIACION' && i !== 'NUCLEO').map((i) => chipEstadoSeguro(i))}</span>
    </div>
    <h2>${m.nombre}</h2>
    <p>${m.descripcion ?? ''}</p>
    ${m.esResidencia === false ? h`<span class="chip chip--sm" data-tone="neutral"><span>No es residencia</span></span>` : ''}
    <div class="cat-card__pie">
      <span>${m.versionPublicadaNumero ? `Versión ${m.versionPublicadaNumero} publicada` : 'Sin versión publicada'}</span>
      <span class="cluster" style="--gap: 0.4rem">
        <button class="btn btn--secondary btn--sm" type="button" data-ver="${m.id}">${icono('list', 'i--sm')}Requisitos</button>
        ${esAbogado() && m.creable ? h`<a class="btn btn--primary btn--sm" href="/app/expedientes/nuevo?modalidad=${m.codigo}" data-link>${icono('plus', 'i--sm')}Abrir</a>` : ''}
      </span>
    </div>
  </li>`;
}

function filaRequisito(r) {
  const detalle = [
    r.tipo === 'VERIFICACION'
      ? `Consulta a ${r.entidad ?? 'la entidad'}`
      : (r.tipoDocumentoNombre ?? 'Documento'),
    r.exigeVigencia ? 'exige vigencia' : null,
    r.obligatorio ? 'obligatorio' : 'opcional',
  ]
    .filter(Boolean)
    .join(' · ');
  return h`<li>
    <span class="orb">${icono(r.tipo === 'VERIFICACION' ? 'shield' : 'doc', 'i--sm')}</span>
    <span class="reqs__txt"><strong>${r.nombre}</strong><small>${detalle}${r.aplicaSi ? ' · aplica según una opción del formulario' : ''}</small></span>
    ${r.aValidar ? chipEstadoSeguro('A_VALIDAR') : ''}
  </li>`;
}

function contenidoDetalle(d) {
  const v = d.version;
  const docs = d.requisitos.filter((r) => r.tipo !== 'VERIFICACION');
  const verifs = d.requisitos.filter((r) => r.tipo === 'VERIFICACION');
  return h`<div class="stack" style="--stack: 1rem">
    <div class="fuente">
      <strong>${v?.fuente ?? 'Sin fuente registrada'}</strong>
      <span class="text-2">Revisada el ${v?.fechaRevision ? formatearFecha(v.fechaRevision) : '—'} · Aprobó: ${v?.aprobador ?? '—'} · Versión ${v?.numero ?? '—'}</span>
    </div>
    ${d.aviso ? avisoValidar(d.aviso) : ''}
    ${docs.length ? h`<div class="cat-grupo"><h3>Documentos</h3><ul class="reqs">${docs.map(filaRequisito)}</ul></div>` : ''}
    ${verifs.length ? h`<div class="cat-grupo"><h3>Verificaciones con entidades</h3><ul class="reqs">${verifs.map(filaRequisito)}</ul></div>` : ''}
  </div>`;
}

export async function verRequisitos(m) {
  const d = await apiGet(`/catalogo/modalidades/${m.id}`);
  await abrirDialogo({
    titulo: m.nombre,
    descripcion: 'Requisitos de la versión publicada.',
    cuerpo: contenidoDetalle(d),
    confirmar: null,
    cancelar: 'Cerrar',
    ancho: '40rem',
  });
}

export function iniciar(raiz) {
  const lista = raiz.querySelector('[data-lista]');
  const chips = raiz.querySelector('[data-chips="alcance"]');
  const entrada = raiz.querySelector('[data-buscar-vista]');
  const cargar = crearCargador(lista, {
    esqueleto: () => esqueletoLista(4),
    titulo: 'No pudimos cargar el catálogo',
  });
  let datos = [];
  const f = { q: '', alcance: '' };
  const pintar = () => {
    const q = f.q.trim().toLowerCase();
    const vis = datos.filter(
      (m) =>
        (!f.alcance || m.alcance === f.alcance) &&
        (!q || `${m.nombre} ${m.descripcion ?? ''}`.toLowerCase().includes(q)),
    );
    montar(
      lista,
      vis.length
        ? h`<ul class="cat-grid">${vis.map(tarjetaModalidad)}</ul>`
        : vacioIlustrado({
            icono: 'layers',
            titulo: datos.length ? 'Ninguna modalidad coincide' : 'Sin modalidades',
            texto: datos.length
              ? 'Prueba con otro texto o quita el filtro de alcance.'
              : 'El proveedor aún no publicó el catálogo.',
          }),
    );
    iniciarReveal(lista);
  };
  cargar(modalidades, (mods) => {
    datos = mods;
    pintarConteos(chips, {
      '': mods.length,
      NUCLEO: mods.filter((m) => m.alcance === 'NUCLEO').length,
      AMPLIACION: mods.filter((m) => m.alcance !== 'NUCLEO').length,
    });
    pintar();
  });
  entrada.addEventListener(
    'input',
    retardar(() => {
      f.q = entrada.value;
      pintar();
    }, 150),
  );
  chips.addEventListener('click', (ev) => {
    const b = ev.target instanceof Element ? ev.target.closest('[data-valor]') : null;
    if (!b) return;
    f.alcance = b.dataset.valor;
    marcarChips(chips, f.alcance);
    pintar();
  });
  lista.addEventListener('click', (ev) => {
    const b = ev.target instanceof Element ? ev.target.closest('[data-ver]') : null;
    if (!b) return;
    const m = datos.find((x) => String(x.id) === b.dataset.ver);
    verRequisitos(m).catch((e) => manejarError(e));
  });
}
