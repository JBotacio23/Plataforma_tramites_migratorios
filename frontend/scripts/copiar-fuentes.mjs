/**
 * Copia los woff2 de Open Sauce One y Newsreader (ambas OFL, via @fontsource, subset latin) a public/fonts.
 * Newsreader (variable de peso) es la serif de titulares de la direccion editorial (S6-UI).
 * Uso: npm run fuentes
 */
import { copyFileSync, mkdirSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const raiz = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const origen = resolve(raiz, 'node_modules/@fontsource/open-sauce-one/files');
const destino = resolve(raiz, 'public/fonts');
mkdirSync(destino, { recursive: true });

const mapa = {
  'open-sauce-one-latin-400-normal.woff2': 'OpenSauceOne-Regular.woff2',
  'open-sauce-one-latin-600-normal.woff2': 'OpenSauceOne-SemiBold.woff2',
  'open-sauce-one-latin-700-normal.woff2': 'OpenSauceOne-Bold.woff2',
};
for (const [de, a] of Object.entries(mapa)) {
  copyFileSync(resolve(origen, de), resolve(destino, a));
  console.log(`fuente: ${a}`);
}

// Newsreader: serif de titulares (variable 200-800, subset latin)
copyFileSync(
  resolve(
    raiz,
    'node_modules/@fontsource-variable/newsreader/files/newsreader-latin-wght-normal.woff2',
  ),
  resolve(destino, 'Newsreader-Variable.woff2'),
);
copyFileSync(
  resolve(raiz, 'node_modules/@fontsource-variable/newsreader/LICENSE'),
  resolve(destino, 'LICENSE-OFL-Newsreader.txt'),
);
console.log('fuente: Newsreader-Variable.woff2');
