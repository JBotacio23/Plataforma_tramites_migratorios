import { nodos } from '../core/html.js';
import { iniciarReveal } from '../motion/reveal.js';
import { conTransicion } from '../motion/view-transitions.js';
import { inicioDeSesion, puedeAbrir } from './acceso.js';
import { puedeSalir } from './guardia.js';
import { resolverRuta, rutaDeMenu } from './rutas.js';

const VISTAS = {
  inicio: () => import('./views/inicio.js'),
  cuenta: () => import('./views/cuenta.js'),
  alcance: () => import('./views/alcance.js'),
  equipo: () => import('./views/equipo.js'),
  bufete: () => import('./views/bufete.js'),
  auditoria: () => import('./views/auditoria.js'),
  clientes: () => import('./views/clientes.js'),
  clienteFicha: () => import('./views/cliente-ficha.js'),
  clienteForm: () => import('./views/cliente-form.js'),
  expedientes: () => import('./views/expedientes.js'),
  expedienteDetalle: () => import('./views/expediente-detalle.js'),
  expedienteNuevo: () => import('./views/expediente-nuevo.js'),
  agenda: () => import('./views/agenda.js'),
  documentos: () => import('./views/documentos.js'),
  revision: () => import('./views/revision.js'),
  notificaciones: () => import('./views/notificaciones.js'),
  catalogo: () => import('./views/catalogo.js'),
  reportes: () => import('./views/reportes.js'),
  privacidad: () => import('./views/privacidad.js'),
  proveedor: () => import('./views/proveedor.js'),
  sinAcceso: () => import('./views/sin-acceso.js'),
  placeholder: () => import('./views/placeholder.js'),
};

const NO_ENCONTRADA = {
  id: '404',
  titulo: 'Página no encontrada',
  icono: 'alert',
  grupo: null,
  rol: '—',
  hu: '—',
  fase: '—',
  desc: 'Esta sección no existe en el portal.',
  vacio: {
    titulo: 'No encontramos esta sección',
    texto: 'Vuelve al inicio del portal y elige otra opción del menú.',
    cta: undefined,
  },
};

/** Separa "/app/x?a=1" en ruta y consulta. */
function partirDestino(destino) {
  const corte = destino.indexOf('?');
  if (corte < 0) return { camino: destino, consulta: new URLSearchParams() };
  return { camino: destino.slice(0, corte), consulta: new URLSearchParams(destino.slice(corte)) };
}

/** Contexto que reciben render() e iniciar() de cada vista. */
function crearContexto(camino, consulta) {
  const coincidencia = resolverRuta(camino);
  const base = coincidencia ?? {
    ruta: { ...NO_ENCONTRADA, patron: camino },
    parametros: [],
  };
  const ctx = { ...base, camino, consulta };
  if (coincidencia && !puedeAbrir(coincidencia.ruta)) {
    ctx.ruta = { ...ctx.ruta, vista: 'sinAcceso', grupo: null };
  }
  return ctx;
}

/**
 * Transicion de elemento compartido entre lista y detalle: la tarjeta pulsada (o la que se acaba de ver)
 * y la cabecera del detalle comparten `view-transition-name`.
 */
function nombrarCompartido(vista, id) {
  if (!id) return;
  const destino = vista.querySelector(`[data-vt-id="${CSS.escape(id)}"]`);
  if (destino && !destino.style.viewTransitionName) destino.style.viewTransitionName = 'compartido';
}

/**
 * Router propio del portal (History API + View Transitions A21). Las vistas se cargan por import() dinamico.
 * @param {{ vista: HTMLElement, marcarActivo: (r: string) => void, alNavegar?: () => void }} opciones
 */
export function crearRouter({ vista, marcarActivo, alNavegar }) {
  let token = 0;
  let ultimoId = '';
  let mostrado = `${globalThis.location.pathname}${globalThis.location.search}`;

  async function pintar(destino, { empujar = false, foco = true } = {}) {
    const yo = ++token;
    if (!(await puedeSalir())) {
      // popstate ya cambió la URL: se restaura la de la vista que sigue en pantalla
      if (!empujar) history.pushState({}, '', mostrado);
      return;
    }
    const { camino: pedido, consulta } = partirDestino(destino);
    let camino = pedido;
    if (camino === '/app' && inicioDeSesion() !== '/app') {
      camino = inicioDeSesion();
      history.replaceState({}, '', camino);
    }
    const ctx = crearContexto(camino, consulta);
    const modulo = await (VISTAS[ctx.ruta.vista] ?? VISTAS.placeholder)();
    if (yo !== token) return; // otra navegacion mas reciente gano

    await conTransicion(() => {
      if (empujar) history.pushState({}, '', destino);
      vista.style.viewTransitionName = 'vista';
      vista.replaceChildren(nodos(modulo.render(ctx)));
      nombrarCompartido(vista, ultimoId);
      iniciarReveal(vista);
      modulo.iniciar?.(vista, ctx);
      document.title = `${ctx.ruta.titulo} · Trámites Migratorios`;
      mostrado = destino;
      marcarActivo(rutaDeMenu(ctx.ruta, camino));
      globalThis.scrollTo({ top: 0, behavior: 'instant' });
    });
    if (foco) vista.querySelector('h1')?.focus({ preventScroll: true });
    alNavegar?.();
  }

  function recordarOrigen(a) {
    const origen = a.closest('[data-vt-id]');
    if (!origen) return;
    ultimoId = origen.dataset.vtId ?? '';
    origen.style.viewTransitionName = 'compartido';
  }

  function alPulsar(e) {
    if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey)
      return;
    const a = e.target instanceof Element ? e.target.closest('a[data-link]') : null;
    if (!a) return;
    const url = new URL(a.href, globalThis.location.href);
    if (url.origin !== globalThis.location.origin || !url.pathname.startsWith('/app')) return;
    e.preventDefault();
    const destino = `${url.pathname}${url.search}`;
    if (destino === `${globalThis.location.pathname}${globalThis.location.search}`) {
      vista.querySelector('h1')?.focus({ preventScroll: true });
      return;
    }
    recordarOrigen(a);
    pintar(destino, { empujar: true });
  }

  const actual = () => `${globalThis.location.pathname}${globalThis.location.search}`;
  document.addEventListener('click', alPulsar);
  globalThis.addEventListener('popstate', () => pintar(actual()));
  // navegacion pedida por otras piezas (buscador global, notificaciones)
  document.addEventListener('tm:ir', (e) => pintar(e.detail, { empujar: true }));

  return {
    iniciar: () => pintar(actual(), { foco: false }),
    ir: (c) => pintar(c, { empujar: true }),
  };
}
