/**
 * Tabs accesibles (roving tabindex, flechas/Inicio/Fin) con indicador deslizante (A14).
 * Marcado: <div class="tabs" role="tablist" data-tabs><button role="tab" aria-controls="id">..</button>..</div>
 * y paneles <div role="tabpanel" id="id" class="tabpanel">. Emite `tm:tab` con { id }.
 */

function obtenerIndicador(lista) {
  let ind = lista.querySelector('.tabs__ind');
  if (!ind) {
    ind = document.createElement('span');
    ind.className = 'tabs__ind';
    ind.setAttribute('aria-hidden', 'true');
    lista.prepend(ind);
  }
  return ind;
}

const seleccionada = (tabs) =>
  tabs.find((t) => t.getAttribute('aria-selected') === 'true') ?? tabs[0];

function posicionar(tabs, ind) {
  const activo = seleccionada(tabs);
  ind.style.setProperty('--x', `${activo.offsetLeft}px`);
  ind.style.setProperty('--w', `${activo.offsetWidth}px`);
}

/** Refleja la seleccion en el tab y en su panel (o solo en la etiqueta si el panel es compartido). */
function sincronizarTab(lista, tab, sel) {
  tab.setAttribute('aria-selected', String(sel));
  tab.tabIndex = sel ? 0 : -1;
  const panel = document.getElementById(tab.getAttribute('aria-controls') ?? '');
  if (!panel) return;
  if (lista.dataset.panelCompartido === undefined) panel.hidden = !sel;
  else if (sel) panel.setAttribute('aria-labelledby', tab.id);
}

function emitirCambio(lista, tab) {
  lista.dispatchEvent(
    new CustomEvent('tm:tab', { bubbles: true, detail: { id: tab.getAttribute('aria-controls') } }),
  );
  // solo desplazamiento horizontal de la lista (sin mover la pagina)
  lista.scrollTo({
    left: tab.offsetLeft - (lista.clientWidth - tab.offsetWidth) / 2,
    behavior: 'smooth',
  });
}

function activar(ctx, tab, { enfocar = false, emitir = true } = {}) {
  ctx.tabs.forEach((t) => sincronizarTab(ctx.lista, t, t === tab));
  posicionar(ctx.tabs, ctx.ind);
  if (enfocar) tab.focus();
  if (emitir) emitirCambio(ctx.lista, tab);
}

function alTeclear(ctx, e, i) {
  const destino = {
    ArrowRight: i + 1,
    ArrowLeft: i - 1,
    ArrowDown: i + 1,
    ArrowUp: i - 1,
    Home: 0,
    End: ctx.tabs.length - 1,
  }[e.key];
  if (destino === undefined) return;
  e.preventDefault();
  activar(ctx, ctx.tabs[(destino + ctx.tabs.length) % ctx.tabs.length], { enfocar: true });
}

/** @param {HTMLElement} lista */
export function iniciarTabs(lista) {
  const tabs = [...lista.querySelectorAll('[role="tab"]')];
  if (tabs.length === 0) return;
  const ctx = { lista, tabs, ind: obtenerIndicador(lista) };
  tabs.forEach((t, i) => {
    t.addEventListener('click', () => activar(ctx, t));
    t.addEventListener('keydown', (e) => alTeclear(ctx, e, i));
  });
  activar(ctx, seleccionada(tabs), { emitir: false });
  const reposicionar = () => posicionar(tabs, ctx.ind);
  if ('ResizeObserver' in globalThis) new ResizeObserver(reposicionar).observe(lista);
  globalThis.document.fonts?.ready.then(reposicionar);
}
