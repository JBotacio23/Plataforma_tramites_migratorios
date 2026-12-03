/**
 * F1-T9: sin scroll horizontal en 360/390/412/768/1024/1440 + inputs >= 16 px + objetivos tactiles >= 44 px (movil).
 * Uso: npm run responsive   (requiere `npm run build`)
 */
process.env.PLAYWRIGHT_BROWSERS_PATH ??= 'D:/pw-browsers';
import { PAGINAS, arrancarVite, esperar } from './servidor.mjs';

const { chromium } = await import('playwright');
const ANCHOS = [360, 390, 412, 768, 1024, 1440];
const srv = arrancarVite(['preview'], 4174);
process.on('exit', () => srv.kill());
await esperar('http://localhost:4174/');

const navegador = await chromium.launch();
let fallos = 0;
for (const ancho of ANCHOS) {
  const ctx = await navegador.newContext({
    viewport: { width: ancho, height: ancho < 768 ? 800 : 900 },
    hasTouch: ancho < 768,
    isMobile: ancho < 768,
  });
  const page = await ctx.newPage();
  for (const [nombre, ruta] of PAGINAS) {
    await page.goto(`http://localhost:4174${ruta}`, { waitUntil: 'networkidle' });
    await page.waitForTimeout(500);
    const r = await page.evaluate(() => {
      const el = document.scrollingElement;
      const ancho = window.innerWidth;
      const pequenos = [
        ...document.querySelectorAll(
          'input:not([type=checkbox]):not([type=radio]):not([type=file]), select, textarea',
        ),
      ]
        .filter((i) => i.offsetParent !== null && parseFloat(getComputedStyle(i).fontSize) < 16)
        .map((i) => i.id || i.name || i.tagName);
      const tactiles = [
        ...document.querySelectorAll(
          'button, a.btn, .btn-icon, .bottom-nav a, .bottom-nav button, .chip-filter',
        ),
      ]
        .filter((b) => b.offsetParent !== null)
        .filter((b) => {
          const r = b.getBoundingClientRect();
          return (
            r.width > 0 &&
            (r.height < 43.5 || r.width < 43.5) &&
            !b.closest('.skip-link, .sr-only, .otp')
          );
        })
        .map(
          (b) =>
            `${b.className || b.tagName}:${Math.round(b.getBoundingClientRect().width)}x${Math.round(b.getBoundingClientRect().height)}`,
        );
      return { sw: el.scrollWidth, ancho, pequenos, tactiles };
    });
    const desborde = r.sw > ancho + 1 || r.ancho > ancho + 1;
    const malInputs = r.pequenos.length > 0;
    const malTactil = ancho < 768 && r.tactiles.length > 0;
    if (desborde || malInputs || malTactil) {
      fallos++;
      console.log(
        `FALLA ${ancho}px ${nombre}: scrollWidth=${r.sw} > ${r.ancho}=${desborde} inputs<16px=${r.pequenos.join(',')} tactil<44=${r.tactiles.slice(0, 4).join(' | ')}`,
      );
    }
  }
  await ctx.close();
}
await navegador.close();
srv.kill();
console.log(
  fallos
    ? `\n${fallos} fallo(s) de responsive.`
    : `\nResponsive OK: ${PAGINAS.length} paginas x ${ANCHOS.length} anchos sin desborde horizontal.`,
);
process.exit(fallos ? 1 : 0);
