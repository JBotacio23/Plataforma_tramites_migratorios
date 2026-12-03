import { defineConfig } from 'vite';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { writeFileSync, mkdirSync } from 'node:fs';

const raiz = dirname(fileURLToPath(import.meta.url));
const salida = resolve(raiz, '../src/main/resources/static');

// emptyOutDir borra .gitkeep; lo recreamos para que la carpeta siga versionada.
const conservarGitkeep = {
  name: 'conservar-gitkeep',
  closeBundle() {
    mkdirSync(salida, { recursive: true });
    writeFileSync(resolve(salida, '.gitkeep'), '');
  },
};

/**
 * Rutas limpias de la SPA multipagina (mismo contrato que implementara el backend en Spring):
 * /login, /recuperar, /invitacion/{token}, /alcance, /design-system y /app/** -> su HTML.
 */
function rutasLimpias(servidor) {
  servidor.middlewares.use((req, _res, next) => {
    const [ruta, consulta = ''] = (req.url ?? '/').split('?');
    const sufijo = consulta ? `?${consulta}` : '';
    if (/^\/(login|recuperar|alcance|design-system)\/?$/.test(ruta)) {
      req.url = `${ruta.replace(/\/$/, '')}.html${sufijo}`;
    } else if (/^\/invitacion(\/.*)?$/.test(ruta)) {
      req.url = `/invitacion.html${sufijo}`;
    } else if (/^\/app(\/(?!assets\/).*)?$/.test(ruta) && !/\.[a-z0-9]+$/i.test(ruta)) {
      req.url = `/app/index.html${sufijo}`;
    }
    next();
  });
}

const rutas = {
  name: 'rutas-limpias',
  configureServer: rutasLimpias,
  configurePreviewServer: rutasLimpias,
};

// design-system.html es solo de desarrollo: se incluye en el build unicamente con INCLUIR_DS=1.
const paginas = {
  index: resolve(raiz, 'index.html'),
  login: resolve(raiz, 'login.html'),
  recuperar: resolve(raiz, 'recuperar.html'),
  invitacion: resolve(raiz, 'invitacion.html'),
  alcance: resolve(raiz, 'alcance.html'),
  notFound: resolve(raiz, '404.html'),
  app: resolve(raiz, 'app/index.html'),
};
if (process.env.INCLUIR_DS === '1') paginas.designSystem = resolve(raiz, 'design-system.html');

export default defineConfig({
  root: raiz,
  base: '/',
  plugins: [conservarGitkeep, rutas],
  build: {
    outDir: salida,
    emptyOutDir: true,
    target: 'es2023',
    // CSP sin 'unsafe-inline' en script-src: no se inyecta polyfill inline.
    modulePreload: { polyfill: false },
    cssCodeSplit: true,
    rollupOptions: { input: paginas },
  },
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
      '/auth': 'http://localhost:8080',
    },
  },
});
