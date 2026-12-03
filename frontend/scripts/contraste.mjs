/**
 * F1-T3 (diseño Despacho): valida los pares de color leyendo los tokens reales de frontend/src/styles/01-tokens.css.
 * Despacho tiene un solo tema claro (papel, marino y dorado) definido en :root. Calcula ratios WCAG 2.x y falla si
 * algun par baja del minimo.
 * Uso: node scripts/contraste.mjs
 */
import { readFileSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const raiz = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const css = readFileSync(resolve(raiz, 'src/styles/01-tokens.css'), 'utf8');

function bloque(selector) {
  const i = css.indexOf(selector);
  if (i < 0) throw new Error(`No se encontro ${selector}`);
  const ini = css.indexOf('{', i);
  let nivel = 0;
  for (let j = ini; j < css.length; j++) {
    if (css[j] === '{') nivel++;
    if (css[j] === '}' && --nivel === 0) return css.slice(ini, j);
  }
  return '';
}
function tokens(texto) {
  const t = {};
  for (const m of texto.matchAll(/--([a-z0-9-]+):\s*(#[0-9a-fA-F]{3,8})\s*;/g)) t[m[1]] ??= m[2];
  return t;
}

const t = tokens(bloque(':root {'));

const hex = (h) => {
  if (!h) throw new Error('Token de color ausente');
  const s = h.replace('#', '');
  const n = s.length === 3 ? [...s].map((c) => c + c).join('') : s;
  return [0, 2, 4].map((i) => parseInt(n.slice(i, i + 2), 16));
};
const lin = (c) => {
  const v = c / 255;
  return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4;
};
const lum = ([r, g, b]) => 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b);
const ratio = (a, b) => {
  const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p);
  return (x + 0.05) / (y + 0.05);
};
const c = (k) => hex(t[`c-${k}`]);

const resultados = [];
const par = (f, b, min, nota) =>
  resultados.push({ par: `${f} sobre ${b}`, ratio: ratio(c(f), c(b)), min, nota });

// Texto sobre papel y superficies
for (const fondo of ['bg', 'surface-1', 'surface-2']) {
  for (const texto of ['text', 'text-2', 'text-3', 'primary', 'gold-ink']) par(texto, fondo, 4.5);
  for (const estado of ['success', 'warning', 'danger', 'info', 'neutral']) par(estado, fondo, 4.5);
}
par('text', 'surface-3', 4.5);
par('text-2', 'surface-3', 4.5);
// Barra lateral y boton primario: marfil sobre marino
par('on-primary', 'primary', 4.5);
par('on-primary-2', 'primary', 4.5);
par('on-primary', 'primary-hover', 4.5);
// Componentes no textuales (WCAG 1.4.11, >= 3:1): borde de campos y foco
par('border-input', 'surface-1', 3);
par('primary', 'bg', 3, 'anillo de foco');
// Dorado decorativo (filetes y sello): no lleva texto propio
par('gold', 'bg', 2.5, 'solo decorativo; el texto dorado usa gold-ink');

let fallos = 0;
for (const r of resultados) {
  const ok = r.ratio >= r.min;
  if (!ok) fallos++;
  console.log(
    `${ok ? '  OK ' : 'FALLA'} ${r.par}: ${r.ratio.toFixed(2)} : 1 (min ${r.min})${r.nota ? ` - ${r.nota}` : ''}`,
  );
}
if (fallos) {
  console.error(`\n${fallos} par(es) de color por debajo del minimo.`);
  process.exit(1);
}
console.log(`\nContraste OK: ${resultados.length} pares validados.`);
