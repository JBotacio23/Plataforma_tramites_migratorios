import { hacerHojaArrastrable, cerrarAlPulsarFondo, abrirDialogo } from '../components/dialogos.js';
import { iniciarPopovers } from '../components/popovers.js';
import { toast } from '../components/toast.js';
import { apiGet, configurarApi } from '../core/api.js';
import { iniciales } from '../core/format.js';
import { h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';
import { cerrarSesion, esProveedor, nivel, sesion, textoRoles, veCartera } from '../core/sesion.js';
import { guardar, leer } from '../core/storage.js';
import { PRIORIDAD_BARRA, apareceEnMenu } from './acceso.js';
import { iniciarAvisos } from './avisos.js';
import { iniciarPaleta, plantillaPaleta } from './paleta.js';
import { GRUPOS, RUTAS } from './rutas.js';
import { chipsRoles, esAtajoBuscar } from './ui.js';

const rutaMenu = (r) => r.patron.replace('/*', '');

function menuVisible() {
  return RUTAS.filter((r) => r.grupo && apareceEnMenu(r));
}

/**
 * Sidebar V2 (DIRECCION-V2 4.1): Trabajo, Biblioteca, Bufete (+ Plataforma para el proveedor).
 * Notificaciones, cuenta y alcance salen del menu: viven en la campana y en el menu de usuario.
 */
const SIDEBAR = [
  {
    clave: 'trabajo',
    titulo: 'Trabajo',
    rutas: ['/app', '/app/expedientes', '/app/clientes', '/app/agenda', '/app/revision'],
  },
  { clave: 'biblioteca', titulo: 'Biblioteca', rutas: ['/app/documentos', '/app/catalogo'] },
  {
    clave: 'bufete',
    titulo: 'Bufete',
    rutas: [
      '/app/equipo',
      '/app/bufete',
      '/app/auditoria',
      '/app/reportes',
      '/app/licencia',
      '/app/privacidad',
      '/app/soporte',
    ],
  },
  { clave: 'plataforma', titulo: 'Plataforma', rutas: ['/app/proveedor'] },
];

const contadorNav = (r) => {
  if (rutaMenu(r) === '/app/revision' && nivel('REVISAR_APROBAR') !== 'N') {
    return h`<span class="nav-link__n" data-contador-revision hidden title="Casos en revisión"></span>`;
  }
  return '';
};

function enlaceNav(r, clase = 'nav-link') {
  return h`<a class="${clase}" href="${rutaMenu(r)}" data-link data-nav="${rutaMenu(r)}" title="${r.titulo}">${icono(r.icono)}<span class="nav-link__txt">${r.titulo}</span>${contadorNav(r)}</a>`;
}

function grupoNav(menu, grupo) {
  const items = grupo.rutas.map((p) => menu.find((r) => rutaMenu(r) === p)).filter(Boolean);
  if (items.length === 0) return '';
  return h`<div class="nav-group">
    <p class="nav-group__title">${grupo.titulo}</p>
    ${items.map((r) => enlaceNav(r))}
  </div>`;
}

const ETIQUETA_BARRA = {
  Expedientes: 'Casos',
  'Consola del proveedor': 'Consola',
  'Seguridad de la cuenta': 'Cuenta',
};

function barraInferior(menu) {
  const items = PRIORIDAD_BARRA.map((p) => menu.find((r) => rutaMenu(r) === p))
    .filter(Boolean)
    .slice(0, 4);
  return h`<nav class="bottom-nav" aria-label="Navegación móvil" data-testid="bottom-nav">
    ${items.map(
      (r) =>
        h`<a class="bottom-nav__item" href="${rutaMenu(r)}" data-link data-nav="${rutaMenu(r)}">${icono(r.icono)}<span>${ETIQUETA_BARRA[r.titulo] ?? r.titulo}</span></a>`,
    )}
    <button class="bottom-nav__item" type="button" data-abrir-mas aria-haspopup="dialog">${icono('grid')}<span>Más</span></button>
  </nav>`;
}

function hojaMas(menu) {
  const s = sesion();
  return h`<dialog class="sheet" id="hoja-mas" aria-label="Más secciones">
    <span class="sheet__grab" aria-hidden="true"></span>
    <div class="sheet__body">
      <div class="sheet__user">
        <span class="avatar">${iniciales(s.nombre)}</span>
        <div><strong>${s.nombre}</strong><span>${textoRoles()}${s.bufete ? h` · ${s.bufete.razonSocial}` : ''}</span></div>
      </div>
      ${Object.keys(GRUPOS)
        .filter((g) => menu.some((r) => r.grupo === g))
        .map(
          (g) => h`<h2 class="sheet__title">${GRUPOS[g]}</h2>
          <div class="sheet__links">${menu
            .filter((r) => r.grupo === g)
            .map(
              (r) =>
                h`<a href="${rutaMenu(r)}" data-link data-nav="${rutaMenu(r)}">${icono(r.icono)}<span>${r.titulo}</span></a>`,
            )}</div>`,
        )}
      <button class="btn btn--ghost btn--block" type="button" data-salir style="margin-top: 0.5rem">${icono('log-out')}Cerrar sesión</button>
    </div>
  </dialog>`;
}

const esMac = () => /mac|iphone|ipad/i.test(globalThis.navigator?.platform ?? '');

function buscadorGlobal() {
  const teclas = esMac()
    ? h`<span class="kbd">⌘</span><span class="kbd">K</span>`
    : h`<span class="kbd">Ctrl</span><span class="kbd">K</span>`;
  const etiqueta = veCartera()
    ? 'Buscar clientes, expedientes o acciones'
    : 'Buscar pantallas y acciones';
  return h`<button class="cmdk" type="button" data-abrir-paleta data-testid="buscador" aria-haspopup="dialog" aria-label="${etiqueta}">
    ${icono('search')}<span>${etiqueta}</span><span class="kbd-group" aria-hidden="true">${teclas}</span>
  </button>`;
}

function barraLateral(s, menu) {
  const inicio = esProveedor() ? '/app/proveedor' : '/app';
  const ini = iniciales(s.nombre);
  let tipoOrg = { ico: 'building', rotulo: 'Bufete' };
  if (s.bufete?.tipoOrganizacion === 'INDIVIDUAL')
    tipoOrg = { ico: 'user', rotulo: 'Práctica individual' };
  const org = s.bufete
    ? h`<div class="org-card" title="${s.bufete.razonSocial}"><span class="org-card__ico">${icono(tipoOrg.ico, 'i--sm')}</span><span class="org-card__txt"><small>${tipoOrg.rotulo}</small><strong>${s.bufete.razonSocial}</strong></span></div>`
    : h`<div class="org-card"><span class="org-card__ico">${icono('plug', 'i--sm')}</span><span class="org-card__txt"><small>Plataforma</small><strong>Proveedor</strong></span></div>`;
  return h`<aside class="sidebar" aria-label="Navegación principal">
    <div class="sidebar__head">
      <a class="brand" href="${inicio}" data-link aria-label="Trámites Migratorios, inicio del portal">
        <img src="/brand/logo-icono-oscuro-512.webp" width="34" height="34" alt="" />
        <span class="brand__stack sidebar__brand-txt"><b>Trámites</b><span>Migratorios</span></span>
      </a>
      <button class="btn-icon btn-icon--outline sidebar__collapse" type="button" data-colapsar aria-label="Contraer menú lateral" aria-pressed="false">${icono('chevron-left')}</button>
    </div>
    <nav class="sidebar__nav" aria-label="Secciones">
      ${SIDEBAR.map((g) => grupoNav(menu, g))}
    </nav>
    <div class="sidebar__foot">
      ${org}
      <button class="user-chip" type="button" popovertarget="pop-usuario" aria-label="${ini} ${s.nombre}, menú de usuario" data-testid="menu-usuario">
        <span class="avatar">${ini}</span>
        <span class="user-chip__txt"><strong>${s.nombre}</strong><small>${textoRoles()}</small></span>
        ${icono('chevron-up', 'i--sm')}
      </button>
    </div>
  </aside>`;
}

function drawerAvisos() {
  const cuerpo = esProveedor()
    ? h`<p class="note" style="padding: 1rem">${icono('info', 'i--sm')}<span>La consola del proveedor no tiene bandeja de avisos.</span></p>`
    : h`<div data-notif-lista aria-live="polite"></div>`;
  return h`<dialog class="drawer" id="drawer-avisos" aria-label="Notificaciones">
    <div class="drawer__box">
      <div class="drawer__head">
        <div><h2>Notificaciones</h2><p>Plazos, revisiones y asignaciones</p></div>
        <button class="btn-sq" type="button" data-cerrar-drawer aria-label="Cerrar notificaciones">${icono('x')}</button>
      </div>
      <div class="drawer__body">${cuerpo}</div>
      <div class="drawer__foot">
        ${esProveedor() ? h`<span></span>` : h`<button class="btn btn--ghost btn--sm" type="button" data-marcar-todos>${icono('check', 'i--sm')}Marcar todas</button><a class="btn btn--secondary btn--sm" href="/app/notificaciones" data-link data-cerrar-drawer>Ver todas</a>`}
      </div>
    </div>
  </dialog>`;
}

function popoverUsuario(s, ini) {
  return h`<div popover id="pop-usuario" class="popover popover--usuario" aria-label="Menú de usuario" data-anclado data-alinear="start">
    <div class="popover__user">
      <span class="avatar">${ini}</span>
      <div>
        <strong data-testid="usuario-nombre">${s.nombre}</strong>
        <span class="popover__mail">${s.email}</span>
        <span class="popover__roles">${chipsRoles(s.roles ?? [])}</span>
        ${s.bufete ? h`<span class="popover__org">${icono('building', 'i--sm')}${s.bufete.razonSocial}</span>` : ''}
      </div>
    </div>
    <nav class="menu" aria-label="Cuenta">
      <a href="/app/cuenta" data-link data-cerrar-pop>${icono('user')}Cuenta, seguridad y sesiones</a>
      <a href="/app/alcance" data-link data-cerrar-pop>${icono('layers')}Alcance y estado</a>
      <hr />
      <button type="button" data-salir data-testid="salir">${icono('log-out')}Cerrar sesión</button>
    </nav>
  </div>`;
}

function pastillaDemo() {
  return h`<button class="demo-pill" type="button" popovertarget="pop-demo" data-testid="banner-demo" aria-label="Modo demostración: datos simulados"><span>Demo</span><span>datos simulados</span></button>`;
}

function popoverDemo() {
  return h`<div popover id="pop-demo" class="popover popover--demo" aria-label="Qué significa el modo demostración" data-anclado data-alinear="end">
    <strong>${icono('stamp', 'i--sm')}Demostración</strong>
    <p>Los datos de este bufete son ficticios y las entidades (TE, CSS y RP) están <b>simuladas</b>.</p>
    <ul>
      <li>Registrar un trámite no lo envía al SNM.</li>
      <li>Los resultados de comprobación llevan el sello SIMULADO.</li>
    </ul>
  </div>`;
}

function cabeceraSuperior(s, ini, demo) {
  const inicio = esProveedor() ? '/app/proveedor' : '/app';
  return h`<header class="topbar">
    <a class="brand topbar__brand" href="${inicio}" data-link aria-label="Trámites Migratorios, inicio del portal">
      <img src="/brand/logo-icono-512.webp" width="36" height="36" alt="" />
    </a>
    ${buscadorGlobal()}
    <div class="topbar__actions">
      ${demo ? pastillaDemo() : ''}
      ${esProveedor() ? '' : h`<button class="btn-icon btn-icon--campana" type="button" data-abrir-avisos aria-label="Notificaciones" data-testid="campana">${icono('bell')}<span class="contador" data-contador-campana hidden></span></button>`}
      <button class="avatar-btn avatar-btn--movil" type="button" popovertarget="pop-usuario" aria-label="${ini} ${s.nombre}, menú de usuario"><span class="avatar">${ini}</span></button>
    </div>
  </header>`;
}

function plantilla() {
  const s = sesion();
  const menu = menuVisible();
  const demo = s.bufete?.modo === 'DEMOSTRACION';
  const ini = iniciales(s.nombre);
  return h`<a class="skip-link" href="#vista">Saltar al contenido</a>
  <div class="shell" data-shell data-collapsed="false">
    ${barraLateral(s, menu)}
    <div class="shell__main">
      ${cabeceraSuperior(s, ini, demo)}
      <main id="vista" class="view" tabindex="-1" data-testid="vista"></main>
    </div>
    ${barraInferior(menu)}
    ${hojaMas(menu)}
    ${popoverUsuario(s, ini)}
    ${demo ? popoverDemo() : ''}
    ${drawerAvisos()}
    ${plantillaPaleta()}
  </div>`;
}

/** Cierre de sesion y vuelta a /login. */
async function salir(motivo = 'cerrada') {
  try {
    await cerrarSesion();
  } catch {
    /* si el servidor ya no reconoce la sesion, igual se vuelve al login */
  }
  globalThis.location.assign(`/login?sesion=${motivo}`);
}

/** Dialogo de aviso de caducidad con cuenta atras; devuelve lo que decidio el usuario. */
async function avisarCaducidad(estado) {
  estado.avisoAbierto = true;
  let restante = Math.max(5, Math.round((estado.ultima + estado.inactividad - Date.now()) / 1000));
  let reloj = null;
  const resultado = abrirDialogo({
    titulo: 'Tu sesión está por caducar',
    descripcion: 'Por seguridad, cerramos la sesión tras un rato sin actividad.',
    cuerpo: h`<p class="session-count" role="timer" aria-live="off"><span data-restante>${restante}</span> s</p><button class="btn btn--ghost" type="button" data-salir-ya>Cerrar sesión ahora</button>`,
    confirmar: 'Seguir conectado',
    cancelar: null,
    alAbrir: (form) => {
      form.querySelector('[data-salir-ya]')?.addEventListener('click', () => salir('cerrada'));
      const salida = form.querySelector('[data-restante]');
      reloj = setInterval(() => {
        restante -= 1;
        if (salida) salida.textContent = String(Math.max(0, restante));
        if (restante <= 0) {
          clearInterval(reloj);
          salir('caducada');
        }
      }, 1000);
    },
    alEnviar: async () => {
      await apiGet('/auth/sesion');
      return true;
    },
  });
  const r = await resultado;
  clearInterval(reloj);
  estado.avisoAbierto = false;
  if (r === null) await apiGet('/auth/sesion').catch(() => {});
}

function revisarTiempos(estado) {
  const ahora = Date.now();
  if (ahora >= estado.absoluta) {
    salir('caducada');
    return;
  }
  if (!estado.avisoAbsoluto && estado.absoluta - ahora < 120000) {
    estado.avisoAbsoluto = true;
    toast({
      titulo: 'Tu sesión termina pronto',
      texto: 'Se alcanzó el límite de 8 horas. Guarda lo que estés haciendo e ingresa de nuevo.',
      tono: 'warning',
      duracion: 12000,
    });
  }
  if (!estado.avisoAbierto && ahora - estado.ultima > estado.inactividad - 60000) {
    avisarCaducidad(estado);
  }
}

/**
 * Aviso de caducidad (HU-121): a 60 s de la inactividad ofrece seguir conectado; al llegar a 0 vuelve al login.
 * La actividad se mide con las llamadas a la API (cualquier respuesta reinicia el reloj del servidor).
 */
function vigilarSesion() {
  const s = sesion();
  const estado = {
    inactividad: (s.inactividadSegundos ?? 900) * 1000,
    absoluta: s.absolutaEn ? Date.parse(s.absolutaEn) : Number.POSITIVE_INFINITY,
    ultima: Date.now(),
    avisoAbierto: false,
    avisoAbsoluto: false,
  };
  configurarApi({
    alActividad: () => {
      estado.ultima = Date.now();
    },
    alNoAutenticado: () => {
      const volver = `${globalThis.location.pathname}${globalThis.location.search}`;
      globalThis.location.assign(`/login?sesion=caducada&volver=${encodeURIComponent(volver)}`);
    },
  });
  setInterval(() => revisarTiempos(estado), 5000);
}

function enlazarColapso(raiz, shell) {
  const colapsar = raiz.querySelector('[data-colapsar]');
  const aplicar = (v) => {
    shell.dataset.collapsed = String(v);
    colapsar.setAttribute('aria-pressed', String(v));
    colapsar.setAttribute('aria-label', v ? 'Expandir menú lateral' : 'Contraer menú lateral');
  };
  aplicar(leer('tm-sidebar') === '1');
  colapsar.addEventListener('click', () => {
    const nuevo = shell.dataset.collapsed !== 'true';
    aplicar(nuevo);
    guardar('tm-sidebar', nuevo ? '1' : '0');
  });
}

/** Menus del shell: cierre con data-cerrar-pop y cierre de sesion. */
function enlazarMenus(raiz) {
  raiz.addEventListener('click', (e) => {
    if (!(e.target instanceof Element)) return;
    if (e.target.closest('[data-cerrar-pop]')) {
      raiz.querySelectorAll('[popover]:popover-open').forEach((p) => p.hidePopover());
    }
    if (e.target.closest('[data-cerrar-drawer]')) raiz.querySelector('#drawer-avisos')?.close();
    const boton = e.target.closest('[data-salir]');
    if (boton) {
      boton.setAttribute('aria-busy', 'true');
      salir('cerrada');
    }
  });
}

function enlazarHojaMas(raiz) {
  const hoja = raiz.querySelector('#hoja-mas');
  hacerHojaArrastrable(hoja);
  cerrarAlPulsarFondo(hoja);
  raiz.querySelector('[data-abrir-mas]').addEventListener('click', () => hoja.showModal());
  hoja.addEventListener('click', (e) => {
    if (e.target instanceof Element && e.target.closest('a[data-link]')) hoja.close();
  });
}

/** "/" enfoca el buscador de la vista si lo hay; si no, abre la paleta de comandos. */
function enlazarAtajoBuscar(paleta) {
  document.addEventListener('keydown', (e) => {
    if (!esAtajoBuscar(e)) return;
    e.preventDefault();
    const campo = document.querySelector('[data-buscar-vista]');
    if (campo) campo.focus();
    else paleta.abrir();
  });
}

/**
 * Monta el shell (sidebar, topbar con paleta, panel de avisos, bottom nav) y enlaza sus comportamientos.
 * Requiere la sesion cargada (core/sesion.js).
 * @param {HTMLElement} raiz
 * @returns {{ vista: HTMLElement, marcarActivo: (ruta: string) => void }}
 */
export function montarShell(raiz) {
  montar(raiz, plantilla());
  iniciarPopovers();
  enlazarColapso(raiz, raiz.querySelector('[data-shell]'));
  enlazarMenus(raiz);
  enlazarHojaMas(raiz);
  enlazarAtajoBuscar(iniciarPaleta(raiz));
  iniciarAvisos(raiz);
  vigilarSesion();

  return {
    vista: raiz.querySelector('#vista'),
    marcarActivo(ruta) {
      raiz.querySelectorAll('[data-nav]').forEach((a) => {
        if (a.dataset.nav === ruta) a.setAttribute('aria-current', 'page');
        else a.removeAttribute('aria-current');
      });
    },
  };
}
