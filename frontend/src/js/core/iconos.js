import { estatico } from './html.js';

/**
 * Icono de linea del sprite /icons.svg.
 * @param {string} nombre id del simbolo (solo minusculas y guiones)
 * @param {string} [clase] clases extra (i--sm, i--lg, ...)
 */
export function icono(nombre, clase = '') {
  if (!/^[a-z-]+$/.test(nombre)) throw new Error(`Nombre de icono invalido: ${nombre}`);
  if (!/^[a-z0-9 _-]*$/i.test(clase)) throw new Error('Clase de icono invalida');
  return estatico(
    `<svg class="i ${clase}" aria-hidden="true" focusable="false"><use href="/icons.svg#${nombre}"/></svg>`,
  );
}
