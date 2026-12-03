import { borrar } from '../core/storage.js';

/**
 * Tema unico (DIRECCION-V4 «Despacho»): papel claro. Ya no hay modo oscuro ni selector de tema; solo se
 * descarta la preferencia que una version anterior hubiera guardado para que no quede un atributo huerfano.
 */
export function iniciarTema() {
  borrar('tm-tema');
  document.documentElement.removeAttribute('data-theme');
}
