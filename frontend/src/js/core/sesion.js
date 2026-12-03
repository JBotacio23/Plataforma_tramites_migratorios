/** Sesion actual (AUT-04) y consultas de rol/permiso para mostrar u ocultar navegacion. El servidor siempre decide. */
import { apiGet, apiPost } from './api.js';

export const ROLES = Object.freeze({
  ADMINISTRADOR: { texto: 'Administrador', icono: 'key', tono: 'violet' },
  ABOGADO: { texto: 'Abogado', icono: 'scale', tono: 'violet' },
  ASISTENTE: { texto: 'Asistente', icono: 'user', tono: 'info' },
  REVISOR: { texto: 'Revisor', icono: 'file-check', tono: 'warning' },
  AUDITOR: { texto: 'Auditor', icono: 'history', tono: 'info' },
  PROVEEDOR: { texto: 'Proveedor', icono: 'plug', tono: 'neutral' },
});

const NIVELES = ['N', 'R', 'A', 'C', 'P'];

let actual = null;

/** @returns {Promise<any>} sesion vigente (lanza ApiError 401 si caduco) */
export async function cargarSesion() {
  actual = await apiGet('/auth/sesion');
  return actual;
}

export const sesion = () => actual;

/** Registra la sesion devuelta por el login (misma forma que AUT-04). */
export function fijarSesion(datos) {
  actual = datos;
}

export async function cerrarSesion() {
  try {
    await apiPost('/auth/logout');
  } finally {
    actual = null;
  }
}

export const esProveedor = () => actual?.tipo === 'PROVEEDOR';
export const tieneRol = (...roles) => roles.some((r) => actual?.roles?.includes(r));

/**
 * Nivel del permiso en la matriz (P, C, A, R o N si no figura).
 * @param {string} permiso nombre de PermisoMatriz (CONSULTAR_CARTERA, GESTIONAR_EQUIPO, ...)
 */
export function nivel(permiso) {
  return actual?.permisos?.[permiso] ?? 'N';
}

/**
 * ¿Concede la matriz esta capacidad? P, C y A conceden; R y N no (misma regla que `@perm.puede`).
 * Con `minimo = 'P'` exige nivel pleno (administracion del equipo).
 */
export function puede(permiso, minimo = 'A') {
  const n = nivel(permiso);
  if (minimo === 'P') return n === 'P';
  return NIVELES.indexOf(n) >= NIVELES.indexOf('A');
}

/** Etiqueta corta de los roles de la sesion ("Abogado · Revisor"). */
export function textoRoles(roles = actual?.roles ?? []) {
  return roles.map((r) => ROLES[r]?.texto ?? r).join(' · ');
}

/** ¿Consulta la cartera ordinaria (abogado, asistente, revisor)? El administrador y el auditor no (CLI-14 / EXP-02). */
export const veCartera = () => ['P', 'C'].includes(nivel('CONSULTAR_CARTERA'));

/** Administrador sin cartera propia: usa las vistas minimizadas del bufete (CLI-14, EXP extension). */
export const esAdministracion = () => !veCartera() && tieneRol('ADMINISTRADOR');

export const esAbogado = () => tieneRol('ABOGADO');
