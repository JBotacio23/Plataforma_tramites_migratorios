// Entrada de la landing: comportamiento no critico. El contenido es legible sin JS (la clase .js activa los estados iniciales).
import { chipEstado } from '../components/estados.js';
import { iniciarTabs } from '../components/tabs.js';
import { nodos } from '../core/html.js';
import { aplicarMovimiento, fijarReduccion, movimientoReducido } from '../motion/movimiento.js';
import { iniciarReveal } from '../motion/reveal.js';
import { iniciarFlujo } from './flow.js';
import { iniciarSpeedInsights } from '../core/speed-insights.js';

document.documentElement.classList.add('js');
document.documentElement.dataset.js = 'listo';
aplicarMovimiento();
iniciarSpeedInsights();

/* ---------- Cabecera: se oculta al bajar, aparece al subir (A19) + progreso de scroll ---------- */
function actualizarCabecera(cab, barra, estado) {
  estado.pendiente = false;
  const y = globalThis.scrollY;
  const max = document.documentElement.scrollHeight - globalThis.innerHeight;
  barra?.style.setProperty('--prog', max > 0 ? (y / max).toFixed(4) : '0');
  const baja = y > estado.ultimo + 6;
  const sube = y < estado.ultimo - 6;
  const menuAbierto = document.getElementById('menu-movil')?.open;
  if (y < 120 || sube || menuAbierto) cab.dataset.hidden = 'false';
  else if (baja) cab.dataset.hidden = 'true';
  if (baja || sube) estado.ultimo = y;
}

/** Marca como actual el enlace de la seccion visible. */
function resaltarSeccionActiva() {
  if (!('IntersectionObserver' in globalThis)) return;
  const enlaces = [...document.querySelectorAll('.site-nav a')];
  const io = new IntersectionObserver(
    (entradas) => {
      for (const e of entradas.filter((x) => x.isIntersecting)) {
        enlaces.forEach((a) =>
          a.setAttribute('aria-current', String(a.getAttribute('href') === `#${e.target.id}`)),
        );
      }
    },
    { rootMargin: '-45% 0px -50% 0px' },
  );
  enlaces
    .map((a) => document.querySelector(a.getAttribute('href') ?? ''))
    .filter(Boolean)
    .forEach((s) => io.observe(s));
}

function iniciarCabecera() {
  const cab = document.querySelector('[data-header]');
  const barra = document.querySelector('[data-progress]');
  if (!cab) return;
  const estado = { ultimo: globalThis.scrollY, pendiente: false };
  globalThis.addEventListener(
    'scroll',
    () => {
      if (estado.pendiente) return;
      estado.pendiente = true;
      requestAnimationFrame(() => actualizarCabecera(cab, barra, estado));
    },
    { passive: true },
  );
  cab.addEventListener('focusin', () => {
    cab.dataset.hidden = 'false';
  });
  actualizarCabecera(cab, barra, estado);
  resaltarSeccionActiva();
}

/* ---------- Menu movil (A18): hoja completa con enlaces en cascada ---------- */
function iniciarMenuMovil() {
  const boton = document.querySelector('[data-menu-btn]');
  const hoja = document.getElementById('menu-movil');
  if (!boton || !hoja) return;
  const cerrar = () => {
    if (hoja.open) hoja.close();
  };
  boton.addEventListener('click', () => {
    if (hoja.open) {
      cerrar();
    } else {
      hoja.showModal();
      boton.setAttribute('aria-expanded', 'true');
      boton.setAttribute('aria-label', 'Cerrar menú');
    }
  });
  hoja.addEventListener('close', () => {
    boton.setAttribute('aria-expanded', 'false');
    boton.setAttribute('aria-label', 'Abrir menú');
    boton.focus({ preventScroll: true });
  });
  hoja.addEventListener('click', (e) => {
    if (e.target instanceof Element && e.target.closest('a')) cerrar();
  });
  globalThis.matchMedia('(min-width: 1024px)').addEventListener('change', (e) => {
    if (e.matches) cerrar();
  });
}

/* ---------- Anclas con desplazamiento nativo (sin librerias de scroll) ---------- */
function iniciarAnclas() {
  document.addEventListener('click', (e) => {
    const a = e.target instanceof Element ? e.target.closest('a[href^="#"]') : null;
    if (!a || e.defaultPrevented) return;
    const destino = document.querySelector(a.getAttribute('href') ?? '');
    if (!destino) return;
    e.preventDefault();
    destino.scrollIntoView({ behavior: movimientoReducido() ? 'auto' : 'smooth', block: 'start' });
    history.replaceState(null, '', a.getAttribute('href'));
  });
}

/* ---------- L06: demo de comprobaciones honestas (A12) ---------- */
const VEREDICTOS = {
  COINCIDE:
    'La entidad confirmó los datos enviados. Se guarda la respuesta, la fecha y la autorización de consulta usada.',
  NO_COINCIDE:
    'La entidad respondió y los datos no coinciden. Es un resultado real y se registra como tal, con su origen.',
  DESCONOCIDO:
    'La entidad no devolvió un dato concluyente. Se muestra como Desconocido: no se interpreta como No coincide.',
  SIN_CONEXION:
    'No hay acceso autorizado o la entidad no respondió. El caso no se bloquea ni se marca como negativo.',
  SIMULADO:
    'Resultado generado por un adaptador de demostración. Se rotula SIMULADO y se separa de los reales en reportes.',
};

function mostrarVeredicto(vista, clave) {
  vista.indice = vista.claves.indexOf(clave);
  vista.botones.forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.v === clave)));
  const nuevo = nodos(chipEstado(clave)).firstElementChild;
  if (nuevo) {
    vista.zonaChip.replaceWith(nuevo);
    nuevo.setAttribute('data-verdict-chip', '');
    vista.zonaChip = nuevo;
  }
  vista.txt.style.opacity = '0';
  setTimeout(() => {
    vista.txt.textContent = VEREDICTOS[clave];
    vista.txt.style.opacity = '1';
  }, 140);
}

function ciclarVeredicto(vista) {
  clearInterval(vista.temporizador);
  if (vista.manual || movimientoReducido()) return;
  vista.temporizador = setInterval(
    () => mostrarVeredicto(vista, vista.claves[(vista.indice + 1) % vista.claves.length]),
    3800,
  );
}

function iniciarVeredicto() {
  const raiz = document.querySelector('[data-verdict]');
  if (!raiz) return;
  const botones = [...raiz.querySelectorAll('[data-v]')];
  const vista = {
    zonaChip: raiz.querySelector('[data-verdict-chip]'),
    txt: raiz.querySelector('[data-verdict-txt]'),
    botones,
    claves: botones.map((b) => b.dataset.v),
    indice: 0,
    manual: false,
    temporizador: undefined,
  };
  botones.forEach((b) =>
    b.addEventListener('click', () => {
      vista.manual = true;
      clearInterval(vista.temporizador);
      vista.txt.setAttribute('aria-live', 'polite');
      mostrarVeredicto(vista, b.dataset.v);
    }),
  );
  if ('IntersectionObserver' in globalThis) {
    new IntersectionObserver((es) => {
      if (es[0].isIntersecting) ciclarVeredicto(vista);
      else clearInterval(vista.temporizador);
    }).observe(raiz);
  }
}

/* ---------- L08: carrusel con puntos y botones (A13) ---------- */
function iniciarCarrusel() {
  const pista = document.querySelector('[data-carousel]');
  const puntos = document.querySelector('[data-dots]');
  if (!pista || !puntos) return;
  const tarjetas = [...pista.children];
  const botones = tarjetas.map((t, i) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.setAttribute('aria-label', `Ir a la modalidad ${i + 1} de ${tarjetas.length}`);
    b.addEventListener('click', () =>
      t.scrollIntoView({
        behavior: movimientoReducido() ? 'auto' : 'smooth',
        inline: 'start',
        block: 'nearest',
      }),
    );
    puntos.append(b);
    return b;
  });
  const marcar = (i) => botones.forEach((b, k) => b.setAttribute('aria-current', String(k === i)));
  marcar(0);
  if ('IntersectionObserver' in globalThis) {
    const io = new IntersectionObserver(
      (es) => {
        for (const e of es) if (e.isIntersecting) marcar(tarjetas.indexOf(e.target));
      },
      { root: pista, threshold: 0.6 },
    );
    tarjetas.forEach((t) => io.observe(t));
  }
  const paso = () => (tarjetas[0]?.getBoundingClientRect().width ?? 320) + 16;
  document
    .querySelector('[data-prev]')
    ?.addEventListener('click', () => pista.scrollBy({ left: -paso(), behavior: 'smooth' }));
  document
    .querySelector('[data-next]')
    ?.addEventListener('click', () => pista.scrollBy({ left: paso(), behavior: 'smooth' }));
}

/* ---------- Conmutador "Reducir animaciones" ---------- */
function iniciarConmutadorMovimiento() {
  const sw = document.querySelector('[data-reduce-toggle]');
  if (!sw) return;
  sw.checked = movimientoReducido();
  sw.addEventListener('change', () => fijarReduccion(sw.checked));
}

/* ---------- Arranque ----------
 * Diseño Despacho: sin GSAP, Lenis ni parallax. Solo se conservan el reveal discreto (IntersectionObserver + CSS)
 * y las transiciones de CSS; todo respeta «Reducir animaciones» y prefers-reduced-motion.
 */
iniciarCabecera();
iniciarMenuMovil();
iniciarAnclas();
iniciarReveal();
iniciarConmutadorMovimiento();
iniciarCarrusel();
iniciarVeredicto();
iniciarFlujo();
document.querySelectorAll('[data-tabs]').forEach(iniciarTabs);
