import { h } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { inicioDeSesion } from '../acceso.js';

/** 403 de navegacion: la matriz de permisos no concede esta pantalla al rol de la sesion. */
export function render({ ruta }) {
  return h`<div class="view__inner">
    <section class="sin-acceso surface-3" data-testid="sin-acceso">
      <span class="sin-acceso__sello" aria-hidden="true">${icono('lock', 'i--xl')}</span>
      <span class="eyebrow">Acceso restringido</span>
      <h1 tabindex="-1">No tienes acceso a ${ruta.titulo.toLowerCase()}</h1>
      <p>Tu rol no incluye esta sección. Si crees que la necesitas, pide al administrador de tu bufete que revise tus roles.</p>
      <a class="btn btn--primary" href="${inicioDeSesion()}" data-link>${icono('home', 'i--sm')}Volver al inicio</a>
    </section>
  </div>`;
}
