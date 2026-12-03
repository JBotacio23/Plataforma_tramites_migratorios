/**
 * Visibilidad de pantallas y menu segun la matriz de permisos de la sesion (docs/seguridad/matriz-permisos.md).
 * Es solo comodidad de navegacion: el servidor siempre decide y responde 403/404.
 * Niveles: P permitido, C condicionado, A acotado, R restringido, N no permitido.
 */
import { esProveedor, nivel, sesion, tieneRol } from '../core/sesion.js';

/**
 * @typedef {object} Regla
 * @property {'MIEMBRO'|'PROVEEDOR'} [tipo] tipo de cuenta exigido
 * @property {Array<[string, string[]]>} [alguno] basta que UNO de [permiso, niveles aceptados] se cumpla
 * @property {boolean} [oAdministrador] tambien la abre el administrador (vistas minimizadas de la cartera del bufete)
 * @property {boolean} [soloMenuAdmin] visible en el menu solo con gestion plena del equipo (la pantalla es de lectura para todos)
 */

/** @type {Record<string, Regla>} */
const REGLAS = {
  P01: { tipo: 'MIEMBRO' },
  P02: { alguno: [['CONSULTAR_CARTERA', ['P', 'C']]], oAdministrador: true },
  P03: { alguno: [['CREAR_CORREGIR_CLIENTE', ['P', 'C']]], oAdministrador: true },
  P04: { alguno: [['CONSULTAR_CARTERA', ['P', 'C']]] },
  P05: { alguno: [['CONSULTAR_CARTERA', ['P', 'C']]], oAdministrador: true },
  P06: { alguno: [['CONSULTAR_CARTERA', ['P', 'C']]] },
  P07: { alguno: [['PREPARAR_BORRADOR', ['P', 'C']]] },
  P08: {
    alguno: [
      ['ADJUNTAR_DOCUMENTOS', ['P', 'C']],
      ['DESCARGAR_ADJUNTO', ['P', 'C']],
    ],
  },
  P10: { alguno: [['REVISAR_APROBAR', ['P', 'C']]] },
  P12: { alguno: [['CONSULTAR_CARTERA', ['P', 'C']]] },
  P13: { tipo: 'MIEMBRO' },
  P25: { tipo: 'MIEMBRO' },
  P15: { alguno: [['REPORTES', ['P', 'A']]] },
  P16: { alguno: [['GESTIONAR_EQUIPO', ['P']]] },
  P17: { tipo: 'MIEMBRO', soloMenuAdmin: true },
  P18: { alguno: [['LICENCIA', ['P']]] },
  P20: { alguno: [['CONSULTAR_AUDITORIA', ['P', 'C']]] },
  P21: { alguno: [['PRIVACIDAD', ['P', 'A']]] },
  P22: { alguno: [['SOPORTE_EXCEPCIONAL', ['P', 'C']]] },
  P24: { tipo: 'PROVEEDOR' },
};

function cumple(regla) {
  const s = sesion();
  if (!s) return false;
  if (regla.tipo && s.tipo !== regla.tipo) return false;
  if (!regla.alguno) return true;
  const porPermiso = regla.alguno.some(([permiso, niveles]) => niveles.includes(nivel(permiso)));
  return porPermiso || Boolean(regla.oAdministrador && tieneRol('ADMINISTRADOR'));
}

/** ¿Puede abrir la pantalla? */
export function puedeAbrir(ruta) {
  return cumple(REGLAS[ruta.id] ?? {});
}

/** ¿Aparece en el menu? (algunas pantallas son de lectura para todos pero solo se anuncian al administrador) */
export function apareceEnMenu(ruta) {
  const regla = REGLAS[ruta.id] ?? {};
  if (!cumple(regla)) return false;
  if (regla.soloMenuAdmin) return nivel('GESTIONAR_EQUIPO') === 'P';
  return true;
}

/** Pantalla de entrada tras el login. */
export const inicioDeSesion = () => (esProveedor() ? '/app/proveedor' : '/app');

/** Prioridad de los 4 accesos de la barra inferior movil. */
export const PRIORIDAD_BARRA = [
  '/app',
  '/app/clientes',
  '/app/expedientes',
  '/app/agenda',
  '/app/equipo',
  '/app/auditoria',
  '/app/revision',
  '/app/bufete',
  '/app/proveedor',
  '/app/cuenta',
];
