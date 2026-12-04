// Pagina interna de revision del sistema de diseno (solo desarrollo; no entra al build de produccion).
import {
  confirmarSensible,
  hacerHojaArrastrable,
  cerrarAlPulsarFondo,
} from '../components/dialogos.js';
import { ESTADOS, chipEstado } from '../components/estados.js';
import { iniciarOtp } from '../components/formulario.js';
import { iniciarTabs } from '../components/tabs.js';
import { toast } from '../components/toast.js';
import { h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';
import { aplicarMovimiento, fijarReduccion, movimientoReducido } from '../motion/movimiento.js';
import { iniciarSpeedInsights } from '../core/speed-insights.js';

document.documentElement.classList.add('js');
aplicarMovimiento();
iniciarSpeedInsights();

const TOKENS = [
  ['--c-bg', 'Papel'],
  ['--c-surface-1', 'Hoja'],
  ['--c-surface-2', 'Hundido'],
  ['--c-surface-3', 'Hundido 2'],
  ['--c-border', 'Línea'],
  ['--c-border-strong', 'Línea fuerte'],
  ['--c-primary', 'Marino'],
  ['--c-primary-hover', 'Marino hover'],
  ['--c-text', 'Tinta'],
  ['--c-text-2', 'Texto 2'],
  ['--c-text-3', 'Texto 3'],
  ['--c-gold', 'Dorado viejo (decorativo)'],
  ['--c-gold-ink', 'Dorado tinta'],
  ['--c-success', 'Éxito'],
  ['--c-warning', 'Aviso'],
  ['--c-danger', 'Peligro'],
  ['--c-info', 'Información'],
  ['--c-neutral', 'Neutro'],
];

function pintarSwatches() {
  const el = document.querySelector('[data-swatches]');
  const estilo = getComputedStyle(document.documentElement);
  montar(
    el,
    h`${TOKENS.map(
      ([t, n]) =>
        h`<div class="swatch"><i style="--c: var(${t})"></i><strong>${n}</strong><code>${t} · ${estilo.getPropertyValue(t).trim()}</code></div>`,
    )}`,
  );
}

function pintarChips() {
  montar(
    document.querySelector('[data-chips]'),
    h`${Object.keys(ESTADOS).map((k) => chipEstado(k))}${chipEstado('SIMULADO', { sello: true })}`,
  );
}

function pintarIconos() {
  const nombres = [...document.querySelectorAll('symbol')].map((s) => s.id);
  fetch('/icons.svg')
    .then((r) => r.text())
    .then((txt) => {
      const ids = [...txt.matchAll(/<symbol id="([a-z-]+)"/g)].map((m) => m[1]);
      montar(
        document.querySelector('[data-iconos]'),
        h`${(nombres.length ? nombres : ids).map((n) => h`<span>${icono(n)}${n}</span>`)}`,
      );
    });
}

pintarSwatches();
pintarChips();
pintarIconos();
document.querySelectorAll('[data-tabs]').forEach(iniciarTabs);
document.querySelectorAll('[data-otp]').forEach(iniciarOtp);

const sw = document.querySelector('[data-reduce-toggle]');
if (sw) {
  sw.checked = movimientoReducido();
  sw.addEventListener('change', () => fijarReduccion(sw.checked));
}

const TEXTOS = {
  info: ['Nueva versión del catálogo', 'Los expedientes abiertos conservan su versión.'],
  success: ['Cliente guardado', 'La ficha se actualizó correctamente.'],
  danger: ['No se pudo guardar', 'Revisa los campos marcados e inténtalo de nuevo.'],
};
document.querySelectorAll('[data-ds-toast]').forEach((b) =>
  b.addEventListener('click', () => {
    const tono = b.dataset.dsToast;
    toast({ titulo: TEXTOS[tono][0], texto: TEXTOS[tono][1], tono });
  }),
);

document.querySelector('[data-ds-confirm]')?.addEventListener('click', async () => {
  const ok = await confirmarSensible({
    titulo: 'Revocar delegación',
    mensaje:
      'El asistente dejará de ver al cliente de inmediato. Esta acción queda registrada en la auditoría.',
    hechos: [
      ['Persona afectada', 'Asistente demo'],
      ['Cliente', 'DEMO-0001'],
    ],
    confirmar: 'Revocar delegación',
  });
  toast({ titulo: ok ? 'Delegación revocada' : 'Acción cancelada', tono: ok ? 'success' : 'info' });
});

const hoja = document.getElementById('ds-hoja');
if (hoja) {
  hacerHojaArrastrable(hoja);
  cerrarAlPulsarFondo(hoja);
  document.querySelector('[data-ds-sheet]')?.addEventListener('click', () => hoja.showModal());
  hoja.querySelector('[data-cerrar-hoja]')?.addEventListener('click', () => hoja.close());
}
