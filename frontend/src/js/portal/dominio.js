/**
 * Reglas de presentacion del dominio de cartera y expedientes (docs/api/F3-F4-contrato.md).
 * Sin llamadas a la API: son funciones puras y se prueban en dominio.test.js.
 * Importante: el servidor decide "vencido", permisos y niveles; aqui solo se traduce a texto y orden visual.
 */

/** Fases en el orden del ciclo de preparacion (la subsanacion es una rama de la revision). */
export const FASES = [
  'BORRADOR',
  'EN_REVISION_INTERNA',
  'REQUIERE_SUBSANACION',
  'LISTO_PARA_PRESENTAR',
];

export const SEGUIMIENTOS = [
  'NO_PRESENTADO',
  'PRESENTADO',
  'EN_TRAMITE',
  'RESUELTO_FAVORABLE',
  'RESUELTO_DESFAVORABLE',
  'CERRADO',
];

/** Seguimientos que ya no cuentan como caso abierto. */
export const SEGUIMIENTOS_CERRADOS = ['RESUELTO_FAVORABLE', 'RESUELTO_DESFAVORABLE', 'CERRADO'];

const ZONA = 'America/Panama';

/**
 * Fecha de hoy (AAAA-MM-DD) en la zona del negocio.
 * @param {Date} [ahora]
 */
export function hoyPanama(ahora = new Date()) {
  const partes = new Intl.DateTimeFormat('en-CA', {
    timeZone: ZONA,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(ahora);
  const v = (t) => partes.find((p) => p.type === t)?.value ?? '';
  return `${v('year')}-${v('month')}-${v('day')}`;
}

/** Dias de calendario entre dos fechas AAAA-MM-DD (positivo si `fecha` es posterior a `desde`). */
export function diasEntre(desde, fecha) {
  const a = Date.parse(`${desde}T00:00:00Z`);
  const b = Date.parse(`${fecha}T00:00:00Z`);
  if (Number.isNaN(a) || Number.isNaN(b)) return null;
  return Math.round((b - a) / 86400000);
}

/** Suma `n` dias a una fecha AAAA-MM-DD. */
export function sumarDias(fecha, n) {
  const t = Date.parse(`${fecha}T00:00:00Z`) + n * 86400000;
  return new Date(t).toISOString().slice(0, 10);
}

const plural = (n, uno, varios) => `${n} ${n === 1 ? uno : varios}`;

/**
 * Texto y tono de un vencimiento. `vencido` lo calcula el servidor; la cuenta de dias es solo ilustrativa.
 * @param {string|undefined} venceEn
 * @param {boolean|undefined} vencido
 * @param {string} [hoy]
 * @returns {{ texto: string, tono: 'danger'|'warning'|'info'|'neutral', icono: string } | null}
 */
export function describirVencimiento(venceEn, vencido, hoy = hoyPanama()) {
  if (!venceEn) return null;
  const dias = diasEntre(hoy, venceEn);
  if (vencido) {
    const atraso = dias === null ? null : Math.abs(dias);
    const texto = atraso ? `Vencido hace ${plural(atraso, 'día', 'días')}` : 'Vencido';
    return { texto, tono: 'danger', icono: 'alert' };
  }
  if (dias === null) return { texto: 'Con plazo', tono: 'neutral', icono: 'clock' };
  if (dias === 0) return { texto: 'Vence hoy', tono: 'warning', icono: 'clock' };
  if (dias === 1) return { texto: 'Vence mañana', tono: 'warning', icono: 'clock' };
  if (dias <= 7) return { texto: `Vence en ${dias} días`, tono: 'warning', icono: 'clock' };
  return { texto: `Vence en ${dias} días`, tono: 'info', icono: 'calendar' };
}

/**
 * Posicion del expediente en el ciclo Borrador -> En revision -> Listo -> Seguimiento.
 * @param {string} fase
 * @param {string} seguimiento
 * @returns {{ indice: number, avance: number, subsanacion: boolean, enSeguimiento: boolean }}
 */
export function posicionEnCiclo(fase, seguimiento) {
  const enSeguimiento = Boolean(seguimiento) && seguimiento !== 'NO_PRESENTADO';
  if (enSeguimiento) return { indice: 3, avance: 1, subsanacion: false, enSeguimiento };
  const mapa = {
    BORRADOR: 0,
    EN_REVISION_INTERNA: 1,
    REQUIERE_SUBSANACION: 1,
    LISTO_PARA_PRESENTAR: 2,
  };
  const indice = mapa[fase] ?? 0;
  return {
    indice,
    avance: indice / 3,
    subsanacion: fase === 'REQUIERE_SUBSANACION',
    enSeguimiento,
  };
}

/** El caso sigue abierto mientras no este resuelto o cerrado. */
export const estaAbierto = (seguimiento) => !SEGUIMIENTOS_CERRADOS.includes(seguimiento);

const NIVELES = {
  TITULAR: 'Titular',
  DELEGADO: 'Delegado del cliente',
  DELEGADO_EXPEDIENTE: 'Delegado del caso',
  RESPONSABLE: 'Responsable',
  REVISOR: 'Revisor',
};

export const textoNivel = (nivel) => NIVELES[nivel] ?? nivel ?? '';

/** Mes de una fecha AAAA-MM (para la vista de calendario). */
export function primerDiaDelMes(anio, mes) {
  return `${anio}-${String(mes + 1).padStart(2, '0')}-01`;
}

export function ultimoDiaDelMes(anio, mes) {
  return new Date(Date.UTC(anio, mes + 1, 0)).toISOString().slice(0, 10);
}

/**
 * Celdas de un mes en semanas que empiezan en lunes: null = hueco, numero = dia.
 * @returns {Array<Array<number|null>>}
 */
export function semanasDelMes(anio, mes) {
  const primero = new Date(Date.UTC(anio, mes, 1)).getUTCDay(); // 0 = domingo
  const hueco = (primero + 6) % 7;
  const dias = new Date(Date.UTC(anio, mes + 1, 0)).getUTCDate();
  const celdas = [...Array(hueco).fill(null), ...Array.from({ length: dias }, (_, i) => i + 1)];
  while (celdas.length % 7 !== 0) celdas.push(null);
  const semanas = [];
  for (let i = 0; i < celdas.length; i += 7) semanas.push(celdas.slice(i, i + 7));
  return semanas;
}

/** Agrupa filas por una clave de fecha, conservando el orden de llegada. */
export function agruparPorFecha(items, clave = (x) => x.fecha) {
  const grupos = new Map();
  for (const it of items) {
    const k = clave(it);
    if (!grupos.has(k)) grupos.set(k, []);
    grupos.get(k).push(it);
  }
  return grupos;
}
