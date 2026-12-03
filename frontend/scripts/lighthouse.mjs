/**
 * F1-T10: Lighthouse movil (preset por defecto) sobre /, /login y /app con el Chromium de Playwright.
 * Escribe docs/calidad/lighthouse/F1-<pagina>.json (resumen) y muestra los puntajes.
 * Uso: npm run lighthouse   (requiere `npm run build`)
 */
import { mkdirSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
process.env.PLAYWRIGHT_BROWSERS_PATH ??= 'D:/pw-browsers';
import { arrancarVite, esperar, raiz } from './servidor.mjs';

const { chromium } = await import('playwright');
const { default: lighthouse } = await import('lighthouse');
const salida = resolve(raiz, '../docs/calidad/lighthouse');
mkdirSync(salida, { recursive: true });

const srv = arrancarVite(['preview'], 4177);
process.on('exit', () => srv.kill());
await esperar('http://localhost:4177/');

const PUERTO = 9333;
const ctx = await chromium.launchPersistentContext(resolve(raiz, 'node_modules/.lh-perfil'), {
  headless: true,
  args: [`--remote-debugging-port=${PUERTO}`],
});

const paginas = [
  ['landing', '/'],
  ['login', '/login'],
  ['app', '/app'],
];
const filas = [];
for (const [nombre, ruta] of paginas) {
  const r = await lighthouse(`http://localhost:4177${ruta}`, {
    port: PUERTO,
    output: 'json',
    logLevel: 'error',
    onlyCategories: ['performance', 'accessibility', 'best-practices', 'seo'],
  });
  const c = r.lhr.categories;
  const a = r.lhr.audits;
  const resumen = {
    pagina: ruta,
    performance: Math.round(c.performance.score * 100),
    accessibility: Math.round(c.accessibility.score * 100),
    bestPractices: Math.round(c['best-practices'].score * 100),
    seo: Math.round(c.seo.score * 100),
    lcpMs: Math.round(a['largest-contentful-paint'].numericValue),
    cls: Number(a['cumulative-layout-shift'].numericValue.toFixed(3)),
    tbtMs: Math.round(a['total-blocking-time'].numericValue),
    fcpMs: Math.round(a['first-contentful-paint'].numericValue),
  };
  writeFileSync(resolve(salida, `F1-${nombre}.json`), JSON.stringify(resumen, null, 2));
  filas.push(
    `${nombre.padEnd(8)} perf=${resumen.performance} a11y=${resumen.accessibility} bp=${resumen.bestPractices} seo=${resumen.seo} LCP=${resumen.lcpMs}ms CLS=${resumen.cls} TBT=${resumen.tbtMs}ms`,
  );
}
await ctx.close();
srv.kill();
console.log(filas.join('\n'));
process.exit(0);
