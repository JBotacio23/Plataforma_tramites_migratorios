/**
 * Paleta de comandos (Ctrl/⌘+K y "/"): busca clientes y expedientes en vivo y ofrece acciones y pantallas.
 * Sin animacion de apertura a proposito: es un atajo de teclado que se usa decenas de veces al dia.
 * Los resultados respetan los permisos: las consultas van a las mismas API que las listas.
 */
import { chipEstadoSeguro } from '../components/estados.js';
import { apiGet } from '../core/api.js';
import { h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';
import { veCartera } from '../core/sesion.js';
import { apareceEnMenu, puedeAbrir } from './acceso.js';
import { RUTAS } from './rutas.js';

const sinAcentos = (t) =>
  String(t ?? '')
    .normalize('NFD')
    .replaceAll(/[̀-ͯ]/g, '')
    .toLowerCase();

const ir = (destino) => document.dispatchEvent(new CustomEvent('tm:ir', { detail: destino }));

/** Plantilla de la paleta (se monta una sola vez en el shell). */
export function plantillaPaleta() {
  return h`<dialog class="palette" id="paleta" aria-label="Buscar y ejecutar comandos">
    <div class="palette__box">
      <div class="palette__bar">
        ${icono('search')}
        <label class="sr-only" for="paleta-q">Buscar clientes, expedientes o acciones</label>
        <input class="input" id="paleta-q" type="text" role="combobox" aria-expanded="true" aria-controls="paleta-lista" aria-autocomplete="list" autocomplete="off" spellcheck="false" placeholder="Buscar clientes, expedientes o acciones…" />
        <span class="kbd">Esc</span>
      </div>
      <div class="palette__list" id="paleta-lista" role="listbox" aria-label="Resultados"></div>
      <div class="palette__foot" aria-hidden="true">
        <span><span class="kbd">↑</span><span class="kbd">↓</span> moverse</span>
        <span><span class="kbd">↵</span> abrir</span>
        <span><span class="kbd">Esc</span> cerrar</span>
      </div>
    </div>
  </dialog>`;
}

/** Acciones y pantallas segun lo que el usuario puede abrir. */
function elementosEstaticos() {
  const ruta = (patron) => RUTAS.find((r) => r.patron === patron);
  const abrible = (patron) => {
    const r = ruta(patron);
    return Boolean(r && puedeAbrir(r));
  };
  const acciones = [];
  if (abrible('/app/expedientes/nuevo')) {
    acciones.push({
      id: 'a-exp',
      grupo: 'Acciones',
      icono: 'plus',
      titulo: 'Nuevo expediente',
      meta: 'Elige modalidad y cliente',
      extra: 'nuevo crear abrir tramite',
      alElegir: () => ir('/app/expedientes/nuevo'),
    });
  }
  if (abrible('/app/clientes/nuevo')) {
    acciones.push({
      id: 'a-cli',
      grupo: 'Acciones',
      icono: 'user-plus',
      titulo: 'Nuevo cliente',
      meta: 'Alta con aviso de duplicado',
      extra: 'crear alta',
      alElegir: () => ir('/app/clientes/nuevo'),
    });
  }
  const paginas = RUTAS.filter((r) => r.grupo && apareceEnMenu(r)).map((r) => ({
    id: `p-${r.patron}`,
    grupo: 'Ir a',
    icono: r.icono,
    titulo: r.titulo,
    meta: r.desc,
    extra: '',
    alElegir: () => ir(r.patron.replace('/*', '')),
  }));
  return [...acciones, ...paginas];
}

function filtrarEstaticos(todos, q) {
  const n = sinAcentos(q);
  if (!n)
    return todos
      .filter((x) => x.grupo === 'Acciones')
      .concat(todos.filter((x) => x.grupo === 'Ir a').slice(0, 5));
  return todos
    .filter((x) => sinAcentos(`${x.titulo} ${x.extra} ${x.meta}`).includes(n))
    .slice(0, 8);
}

async function buscarRemoto(q) {
  const [clientes, expedientes] = await Promise.all([
    apiGet('/clientes', { params: { q, size: 5 } }).catch(() => ({ items: [] })),
    apiGet('/expedientes', { params: { q, size: 5 } }).catch(() => ({ items: [] })),
  ]);
  return [
    ...clientes.items.map((c) => ({
      id: `c-${c.clienteId}`,
      grupo: 'Clientes',
      icono: 'user',
      titulo: c.nombreCompleto,
      meta: c.ruex ? `RUEX ${c.ruex}` : (c.nacionalidad ?? 'Cliente'),
      alElegir: () => ir(`/app/clientes/${c.clienteId}`),
    })),
    ...expedientes.items.map((e) => ({
      id: `e-${e.id}`,
      grupo: 'Expedientes',
      icono: 'folder',
      titulo: `${e.codigo} · ${e.clienteNombre}`,
      meta: e.modalidadNombre ?? e.modalidadCodigo,
      chip: e.fase,
      alElegir: () => ir(`/app/expedientes/${e.id}`),
    })),
  ];
}

function filaOpcion(it, i) {
  return h`<div class="palette__item" role="option" id="pal-${i}" data-i="${i}" aria-selected="false">
    <span class="ico-chip ico-chip--sm" data-tone="${it.grupo === 'Acciones' ? 'info' : ''}">${icono(it.icono, 'i--sm')}</span>
    <span class="palette__txt"><strong>${it.titulo}</strong><small>${it.meta ?? ''}</small></span>
    ${it.chip ? chipEstadoSeguro(it.chip) : ''}
    <span class="palette__hint">${icono('arrow-right', 'i--sm')}</span>
  </div>`;
}

function listaHtml(items, cargando) {
  if (items.length === 0 && !cargando) {
    return h`<p class="palette__vacio">Sin resultados. Prueba con otro nombre, RUEX o código de expediente.</p>`;
  }
  let ultimo = '';
  let i = -1;
  const filas = items.map((it) => {
    i += 1;
    const cabecera =
      it.grupo === ultimo ? '' : h`<p class="palette__group" role="presentation">${it.grupo}</p>`;
    ultimo = it.grupo;
    return h`${cabecera}${filaOpcion(it, i)}`;
  });
  return h`${filas}${cargando ? h`<p class="palette__group" role="presentation">Buscando clientes y expedientes…</p>` : ''}`;
}

/** Enlaza la paleta ya montada en el shell. Devuelve { abrir }. */
export function iniciarPaleta(raiz) {
  const dialogo = raiz.querySelector('#paleta');
  const campo = raiz.querySelector('#paleta-q');
  const lista = raiz.querySelector('#paleta-lista');
  const remoto = veCartera();
  let items = [];
  let activo = 0;
  let turno = 0;
  let temporizador = null;

  const marcar = (i) => {
    const filas = [...lista.querySelectorAll('[role="option"]')];
    if (filas.length === 0) return;
    activo = (i + filas.length) % filas.length;
    filas.forEach((f, k) => f.setAttribute('aria-selected', String(k === activo)));
    campo.setAttribute('aria-activedescendant', filas[activo].id);
    filas[activo].scrollIntoView({ block: 'nearest' });
  };

  const pintar = (cargando = false) => {
    montar(lista, listaHtml(items, cargando));
    activo = 0;
    marcar(0);
  };

  const actualizar = () => {
    const q = campo.value.trim();
    const estaticos = filtrarEstaticos(elementosEstaticos(), q);
    const mio = ++turno;
    clearTimeout(temporizador);
    if (!remoto || q.length < 2) {
      items = estaticos;
      pintar(false);
      return;
    }
    items = estaticos;
    pintar(true);
    temporizador = setTimeout(async () => {
      const encontrados = await buscarRemoto(q);
      if (mio !== turno) return;
      items = [...encontrados, ...estaticos];
      pintar(false);
    }, 200);
  };

  const elegir = (i) => {
    const it = items[i];
    if (!it) return;
    dialogo.close();
    it.alElegir();
  };

  const abrir = () => {
    if (dialogo.open) return;
    campo.value = '';
    dialogo.showModal();
    actualizar();
    campo.focus();
  };

  campo.addEventListener('input', actualizar);
  campo.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      marcar(activo + 1);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      marcar(activo - 1);
    } else if (e.key === 'Enter') {
      e.preventDefault();
      elegir(activo);
    }
  });
  lista.addEventListener('click', (e) => {
    const fila = e.target instanceof Element ? e.target.closest('[role="option"]') : null;
    if (fila) elegir(Number(fila.dataset.i));
  });
  lista.addEventListener('pointermove', (e) => {
    const fila = e.target instanceof Element ? e.target.closest('[role="option"]') : null;
    if (fila && Number(fila.dataset.i) !== activo) marcar(Number(fila.dataset.i));
  });
  // clic en el fondo cierra
  dialogo.addEventListener('mousedown', (e) => {
    if (e.target === dialogo) dialogo.close();
  });
  document.addEventListener('keydown', (e) => {
    if ((e.ctrlKey || e.metaKey) && !e.altKey && e.key.toLowerCase() === 'k') {
      e.preventDefault();
      if (dialogo.open) dialogo.close();
      else abrir();
    }
  });
  raiz.addEventListener('click', (e) => {
    if (e.target instanceof Element && e.target.closest('[data-abrir-paleta]')) abrir();
  });
  return { abrir };
}
