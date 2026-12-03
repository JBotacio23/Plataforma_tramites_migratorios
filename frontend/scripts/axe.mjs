/**
 * F1-T9: axe-core con Playwright sobre landing, acceso y shell. Falla con violaciones serias o criticas.
 * Se ejecuta con reduced-motion para medir contraste sin transiciones a medias.
 * Uso: npm run axe   (requiere `npm run build`)
 */
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
process.env.PLAYWRIGHT_BROWSERS_PATH ??= 'D:/pw-browsers';
import { PAGINAS, arrancarVite, esperar } from './servidor.mjs';

const { chromium } = await import('playwright');
const axeFuente = readFileSync(
  createRequire(import.meta.url).resolve('axe-core/axe.min.js'),
  'utf8',
);
const srv = arrancarVite(['preview'], 4175);
process.on('exit', () => srv.kill());
await esperar('http://localhost:4175/');

const navegador = await chromium.launch();
let graves = 0;
const informe = [];
for (const [ancho, alto] of [
  [1440, 900],
  [390, 844],
]) {
  const ctx = await navegador.newContext({
    viewport: { width: ancho, height: alto },
    reducedMotion: 'reduce',
  });
  const page = await ctx.newPage();
  for (const [nombre, ruta] of PAGINAS) {
    await page.goto(`http://localhost:4175${ruta}`, { waitUntil: 'networkidle' });
    await page.waitForTimeout(700);
    await page.evaluate(axeFuente);
    const res = await page.evaluate(() =>
      // eslint-disable-next-line no-undef
      axe.run(document, {
        runOnly: {
          type: 'tag',
          values: ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa', 'best-practice'],
        },
      }),
    );
    const serias = res.violations.filter((v) => v.impact === 'serious' || v.impact === 'critical');
    const otras = res.violations.filter((v) => !serias.includes(v));
    graves += serias.length;
    informe.push(`${ancho}px ${nombre}: serias/criticas=${serias.length} menores=${otras.length}`);
    for (const v of serias) {
      console.log(
        `  [${v.impact}] ${ancho}px ${nombre}: ${v.id} - ${v.help} (${v.nodes.length} nodos) ${v.nodes[0]?.target?.join(' ')}`,
      );
    }
    for (const v of otras)
      console.log(
        `  (menor ${v.impact}) ${ancho}px ${nombre}: ${v.id} (${v.nodes.length}) ${v.nodes[0]?.target?.join(' ')}`,
      );
  }
  await ctx.close();
}
await navegador.close();
srv.kill();
console.log(informe.join('\n'));
console.log(
  graves
    ? `\n${graves} violacion(es) seria(s)/critica(s).`
    : '\naxe: 0 violaciones serias o criticas.',
);
process.exit(graves ? 1 : 0);
