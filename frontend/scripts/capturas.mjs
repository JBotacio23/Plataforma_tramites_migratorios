/**
 * Capturas de calidad de la Fase 1 con Playwright -> docs/calidad/capturas/F1/
 * Uso: npm run capturas [-- --solo=landing,login,app,ds,flow]
 * Levanta `vite preview` (build existente) en :4173 y `vite` (dev) en :5174 para design-system (solo dev).
 */
import { spawn } from 'node:child_process';
import { mkdirSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

process.env.PLAYWRIGHT_BROWSERS_PATH ??= 'D:/pw-browsers';
const { chromium } = await import('playwright');

const raiz = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const salida = resolve(raiz, '../docs/calidad/capturas/F1');
mkdirSync(salida, { recursive: true });
const solo = (process.argv.find((a) => a.startsWith('--solo=')) ?? '')
  .slice(7)
  .split(',')
  .filter(Boolean);
const quiere = (n) => solo.length === 0 || solo.includes(n);

const procesos = [];
function servidor(args, puerto) {
  const p = spawn(
    process.execPath,
    [
      resolve(raiz, 'node_modules/vite/bin/vite.js'),
      ...args,
      '--port',
      String(puerto),
      '--strictPort',
    ],
    {
      cwd: raiz,
      stdio: 'ignore',
    },
  );
  procesos.push(p);
  return p;
}
async function esperar(url, ms = 20000) {
  const t0 = Date.now();
  while (Date.now() - t0 < ms) {
    try {
      const r = await fetch(url);
      if (r.ok) return;
    } catch {
      /* aun no */
    }
    await new Promise((r) => setTimeout(r, 250));
  }
  throw new Error(`Servidor no disponible: ${url}`);
}
const detener = () => procesos.forEach((p) => p.kill());
process.on('exit', detener);

servidor(['preview'], 4173);
if (quiere('ds')) servidor([], 5174);
await esperar('http://localhost:4173/');
if (quiere('ds')) await esperar('http://localhost:5174/design-system.html');

const navegador = await chromium.launch();
const ruta = (n) => resolve(salida, n);

async function recorrer(page) {
  const alto = await page.evaluate(() => document.documentElement.scrollHeight);
  for (let y = 0; y < alto; y += 500) {
    await page.evaluate((v) => window.scrollTo(0, v), y);
    await page.waitForTimeout(90);
  }
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.waitForTimeout(500);
}

async function nueva(ancho, alto, opciones = {}) {
  const ctx = await navegador.newContext({
    viewport: { width: ancho, height: alto },
    deviceScaleFactor: 1,
    hasTouch: ancho < 768,
    isMobile: ancho < 768,
    ...opciones,
  });
  const page = await ctx.newPage();
  const errores = [];
  page.on('pageerror', (e) => errores.push(String(e)));
  page.on('console', (m) => m.type() === 'error' && errores.push(m.text()));
  return { ctx, page, errores };
}

const resumen = [];

try {
  if (quiere('landing')) {
    for (const [w, h] of [
      [390, 844],
      [1440, 900],
    ]) {
      // movimiento reducido: sin pin, maquetacion completa en una sola captura (fullPage)
      const { ctx, page, errores } = await nueva(w, h, { reducedMotion: 'reduce' });
      await page.goto('http://localhost:4173/', { waitUntil: 'networkidle' });
      await page.waitForTimeout(1500);
      await recorrer(page);
      await page.screenshot({ path: ruta(`landing-${w}-full.png`), fullPage: true });
      resumen.push(`landing-${w}-full.png (reduced-motion) errores=${errores.length}`);
      await ctx.close();
    }
    // 390 con movimiento normal, parte alta
    {
      const { ctx, page } = await nueva(390, 844);
      await page.goto('http://localhost:4173/', { waitUntil: 'networkidle' });
      await page.waitForTimeout(2200);
      await page.screenshot({ path: ruta('landing-390-hero.png') });
      await ctx.close();
    }
    {
      const { ctx, page } = await nueva(1440, 900);
      await page.goto('http://localhost:4173/', { waitUntil: 'networkidle' });
      await page.waitForTimeout(2600);
      await page.mouse.move(980, 420);
      await page.waitForTimeout(700);
      await page.screenshot({ path: ruta('landing-1440-hero.png') });
      await ctx.close();
    }
  }

  if (quiere('flow')) {
    const { ctx, page, errores } = await nueva(1440, 900);
    await page.goto('http://localhost:4173/', { waitUntil: 'networkidle' });
    await page.waitForTimeout(1800);
    const inicio = await page.evaluate(
      () => document.querySelector('[data-flow]').getBoundingClientRect().top + window.scrollY,
    );
    const duracion = 900 * 5.6;
    for (const [n, t] of [
      ['1', 0.02],
      ['3', 0.36],
      ['5', 0.62],
      ['7', 0.97],
    ]) {
      await page.evaluate((y) => window.scrollTo(0, y), inicio + duracion * t);
      await page.waitForTimeout(1100);
      await page.screenshot({ path: ruta(`landing-1440-flow-${n}.png`) });
    }
    resumen.push(`flow errores=${errores.length}`);
    await ctx.close();
  }

  if (quiere('login')) {
    for (const [w, h] of [
      [390, 844],
      [1440, 900],
    ]) {
      const { ctx, page, errores } = await nueva(w, h);
      await page.goto('http://localhost:4173/login', { waitUntil: 'networkidle' });
      await page.waitForTimeout(900);
      await page.screenshot({ path: ruta(`login-${w}.png`), fullPage: w < 768 });
      if (w === 390) {
        await page.click('[data-testid="login-enviar"]');
        await page.waitForTimeout(500);
        await page.screenshot({ path: ruta('login-390-errores.png'), fullPage: true });
      }
      resumen.push(`login-${w} errores=${errores.length}`);
      await ctx.close();
    }
    {
      const { ctx, page } = await nueva(1440, 900);
      await page.goto('http://localhost:4173/login?paso=2fa', { waitUntil: 'networkidle' });
      await page.waitForTimeout(600);
      await page.screenshot({ path: ruta('login-1440-2fa.png') });
      await ctx.close();
    }
  }

  if (quiere('app')) {
    for (const [w, h] of [
      [390, 844],
      [1440, 900],
    ]) {
      const { ctx, page, errores } = await nueva(w, h);
      await page.goto('http://localhost:4173/app', { waitUntil: 'networkidle' });
      await page.waitForTimeout(1300);
      await page.screenshot({ path: ruta(`app-${w}.png`), fullPage: false });
      await page.screenshot({ path: ruta(`app-${w}-full.png`), fullPage: true });
      await page.goto('http://localhost:4173/app/clientes', { waitUntil: 'networkidle' });
      await page.waitForTimeout(900);
      await page.screenshot({ path: ruta(`app-${w}-clientes.png`) });
      if (w === 390) {
        await page.click('[data-abrir-mas]');
        await page.waitForTimeout(800);
        await page.screenshot({ path: ruta('app-390-mas.png') });
        await page.keyboard.press('Escape');
        await page.goto('http://localhost:4173/app/expedientes/abc', { waitUntil: 'networkidle' });
        await page.waitForTimeout(800);
        await page.screenshot({ path: ruta('app-390-expediente.png') });
      } else {
        await page.goto('http://localhost:4173/app/expedientes/abc', { waitUntil: 'networkidle' });
        await page.waitForTimeout(900);
        await page.screenshot({ path: ruta('app-1440-expediente.png') });
        await page.click('[data-testid="menu-usuario"]');
        await page.waitForTimeout(600);
        await page.screenshot({ path: ruta('app-1440-menu-usuario.png') });
      }
      resumen.push(`app-${w} errores=${errores.length}`);
      await ctx.close();
    }
  }

  if (quiere('ds')) {
    const { ctx, page, errores } = await nueva(1440, 900);
    await page.goto('http://localhost:5174/design-system.html', { waitUntil: 'networkidle' });
    await page.waitForTimeout(1200);
    await page.screenshot({ path: ruta('design-system-1440.png'), fullPage: true });
    resumen.push(`design-system errores=${errores.length}`);
    await ctx.close();
    const m = await nueva(390, 844);
    await m.page.goto('http://localhost:5174/design-system.html', { waitUntil: 'networkidle' });
    await m.page.waitForTimeout(1000);
    await m.page.screenshot({ path: ruta('design-system-390.png'), fullPage: true });
    await m.ctx.close();
  }
} finally {
  await navegador.close();
  detener();
}
console.log(resumen.join('\n'));
console.log(`Capturas en ${salida}`);
