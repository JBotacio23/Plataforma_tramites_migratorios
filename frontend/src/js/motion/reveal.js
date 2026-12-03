/**
 * A04: reveal en scroll con IntersectionObserver (nada de listeners de scroll).
 * Lo que ya esta a la vista NUNCA se oculta (S6-UI C7): se marca revelado al instante. Solo se arma (data-rv="pre")
 * lo que queda bajo el pliegue, y todo se revela a mas tardar a los 1,2 s aunque el observador no dispare
 * (pestanas ocultas, capturas completas). Con el documento oculto no se arma nada.
 */
const SEGURIDAD_MS = 1200;

function revelar(el) {
  el.classList.add('is-in');
}

/** Separa los elementos visibles (se revelan ya) de los que estan bajo el pliegue (se animan al entrar). */
export function repartir(elementos, alto = globalThis.innerHeight || 800) {
  const visibles = [];
  const abajo = [];
  for (const el of elementos) {
    if (el.getBoundingClientRect().top < alto * 0.94) visibles.push(el);
    else abajo.push(el);
  }
  return { visibles, abajo };
}

export function iniciarReveal(raiz = document) {
  const dibujos = [...raiz.querySelectorAll('[data-draw]:not(.is-in)')];
  const elementos = [...raiz.querySelectorAll('[data-reveal]:not(.is-in):not([data-rv])')];
  if (document.hidden || !('IntersectionObserver' in globalThis)) {
    [...dibujos, ...elementos].forEach(revelar);
    return;
  }
  const { visibles, abajo } = repartir(elementos);
  visibles.forEach(revelar);
  abajo.forEach((el) => {
    el.dataset.rv = 'pre';
  });
  const io = new IntersectionObserver(
    (entradas) => {
      for (const e of entradas) {
        if (!e.isIntersecting) continue;
        revelar(e.target);
        io.unobserve(e.target);
      }
    },
    { threshold: 0.12, rootMargin: '0px 0px -6% 0px' },
  );
  dibujos.forEach((el) => io.observe(el));
  abajo.forEach((el) => io.observe(el));
  const todos = [...abajo, ...dibujos];
  setTimeout(() => {
    todos.forEach(revelar);
    io.disconnect();
  }, SEGURIDAD_MS);
  globalThis.addEventListener('beforeprint', () => todos.forEach(revelar), { once: true });
}
