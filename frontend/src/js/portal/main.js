// Entrada del portal /app: sesion real (AUT-04), shell por rol, router propio y vistas (P01-P24).
import { toast } from '../components/toast.js';
import { ApiError } from '../core/api.js';
import { cargarSesion } from '../core/sesion.js';
import { aplicarMovimiento } from '../motion/movimiento.js';
import { crearRouter } from './router.js';
import { montarShell } from './shell.js';
import { iniciarTema } from './tema.js';
import { iniciarSpeedInsights } from '../core/speed-insights.js';

document.documentElement.classList.add('js');
document.documentElement.dataset.js = 'listo';
aplicarMovimiento();
iniciarTema();
iniciarSpeedInsights();

function quitarCargador() {
  const cargador = document.getElementById('cargando');
  if (cargador) {
    cargador.dataset.listo = 'true';
    setTimeout(() => cargador.remove(), 320);
  }
}

const raiz = document.getElementById('app');
if (raiz) {
  try {
    // si la sesion caduco, el cliente HTTP redirige a /login?volver=... (401 NO_AUTENTICADO)
    await cargarSesion();
    const shell = montarShell(raiz);
    const router = crearRouter(shell);

    await router.iniciar();
    quitarCargador();
  } catch (e) {
    if (!(e instanceof ApiError && e.status === 401)) {
      quitarCargador();
      toast({
        titulo: 'No pudimos abrir el portal',
        texto:
          e instanceof ApiError && e.status === 0
            ? e.detail
            : 'Ocurrió un error inesperado. Recarga la página.',
        tono: 'danger',
        duracion: 0,
      });
    }
  }
}
