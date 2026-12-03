const FASES = [0, 0, 0, 0, 0, 1, 3];
const ETIQUETAS = [
  'Cartera',
  'Ficha sin cuenta',
  'Expediente por modalidad',
  'Documentos con huella',
  'Comprobaciones',
  'Revisión independiente',
  'Seguimiento SNM',
];

/** Elementos de la escena (se consultan una sola vez). */
function leerEscena(seccion) {
  return {
    seccion,
    pasos: [...seccion.querySelectorAll('.flow-step')],
    paneles: [...seccion.querySelectorAll('.flow-panel')],
    fases: [...seccion.querySelectorAll('.phase-track__item')],
    anillo: seccion.querySelector('[data-ring]'),
    anilloTxt: seccion.querySelector('[data-ring-txt]'),
    etiqueta: seccion.querySelector('[data-flow-label]'),
    numero: seccion.querySelector('[data-flow-n]'),
    fantasma: seccion.querySelector('[data-flow-ghost]'),
    pin: seccion.querySelector('.flow__pin'),
    actual: -1,
    disparador: null,
    observador: null,
  };
}

/** Cambia el paso activo (paneles, etiqueta, numero y contador del anillo). */
function activarPaso(e, i) {
  e.actual = i;
  e.pasos.forEach((p, k) => p.setAttribute('data-active', String(k === i)));
  e.paneles.forEach((p, k) => p.setAttribute('data-active', String(k === i)));
  if (e.etiqueta) e.etiqueta.textContent = ETIQUETAS[i];
  if (e.numero) e.numero.textContent = String(i + 1);
  if (e.fantasma) {
    e.fantasma.textContent = String(i + 1).padStart(2, '0');
    e.fantasma.dataset.tick = String(i);
  }
  if (e.anilloTxt) e.anilloTxt.textContent = `${i + 1}/7`;
}

/** Pinta la pista de fases: las anteriores a la actual quedan hechas. */
function pintarFases(e, i, local) {
  // el paso 06 recorre Revision -> Listo; el 07 llega a Seguimiento
  const fase = i === 5 && local > 0.55 ? 2 : FASES[i];
  e.fases.forEach((f, k) => {
    let estado = '';
    if (k < fase) estado = 'done';
    else if (k === fase) estado = 'now';
    f.setAttribute('data-state', estado);
  });
}

function marcar(e, i, avance = (i + 1) / 7, local = 0) {
  if (i !== e.actual) activarPaso(e, i);
  pintarFases(e, i, local);
  e.anillo?.style.setProperty('--p', avance.toFixed(3));
}

function observarPasos(e) {
  e.observador = new IntersectionObserver(
    (entradas) => {
      const visibles = entradas.filter((x) => x.isIntersecting);
      if (visibles.length === 0) return;
      const i = e.pasos.indexOf(visibles[visibles.length - 1].target);
      if (i >= 0) marcar(e, i, (i + 1) / 7, 1);
    },
    { rootMargin: '-35% 0px -45% 0px', threshold: 0 },
  );
  e.pasos.forEach((p) => e.observador.observe(p));
  e.pasos.forEach((p) => p.removeAttribute('data-active'));
  e.actual = -1;
  marcar(e, 0, 1 / 7);
}

/**
 * L04 (A06), diseño Despacho: sin escena fijada ni GSAP. La pista de fases queda fija arriba y el paso activo se
 * actualiza con IntersectionObserver, igual en escritorio, tableta y movil.
 */
export function iniciarFlujo() {
  const seccion = document.querySelector('[data-flow]');
  if (!seccion || !('IntersectionObserver' in globalThis)) return;
  const escena = leerEscena(seccion);
  seccion.dataset.pinned = 'false';
  observarPasos(escena);
}
