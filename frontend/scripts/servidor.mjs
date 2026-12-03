/** Utilidades compartidas por los scripts de verificacion: levantar/detener `vite preview` y esperar a que responda. */
import { spawn } from 'node:child_process';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

export const raiz = resolve(dirname(fileURLToPath(import.meta.url)), '..');

/** @param {string[]} args @param {number} puerto */
export function arrancarVite(args, puerto) {
  return spawn(
    process.execPath,
    [
      resolve(raiz, 'node_modules/vite/bin/vite.js'),
      ...args,
      '--port',
      String(puerto),
      '--strictPort',
    ],
    { cwd: raiz, stdio: 'ignore' },
  );
}

export async function esperar(url, ms = 20000) {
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

export const PAGINAS = [
  ['landing', '/'],
  ['login', '/login'],
  ['recuperar', '/recuperar'],
  ['invitacion', '/invitacion/token-demo'],
  ['alcance', '/alcance'],
  ['404', '/404.html'],
  ['app-inicio', '/app'],
  ['app-clientes', '/app/clientes'],
  ['app-expediente', '/app/expedientes/abc'],
  ['app-cuenta', '/app/cuenta'],
  ['app-alcance', '/app/alcance'],
];
